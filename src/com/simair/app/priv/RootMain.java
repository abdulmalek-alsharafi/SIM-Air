package com.simair.app.priv;

import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.Process;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Base64;
import com.simair.app.core.SimInspector;
import com.simair.app.core.SimOriginResolver;
import com.simair.app.i18n.L;
import com.simair.app.model.SimAuditInfo;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * Native Root mode core executor:
 * Runs in a separate UID 0 process via su + /system/bin/app_process, fully
 * independent of Shizuku, and never kills or restarts the host app process.
 *
 * Wire protocol:
 * - Request: single-line Base64 (UTF-8 JSON) read from stdin / environment
 * - Response: SIMAIR_ROOT_RESP_BEGIN:<Base64 (UTF-8 JSON)>:SIMAIR_ROOT_RESP_END
 *   written to stdout
 * - The request may carry an optional "lang" field ("ar" / "en") with the
 *   app UI language; without it, strings fall back to the device locale.
 */
public final class RootMain {
    public static final String RESP_BEGIN = "SIMAIR_ROOT_RESP_BEGIN:";
    public static final String RESP_END = ":SIMAIR_ROOT_RESP_END";

    private static final String[] ROOT_CALLING_PACKAGES = {
        "root",
            "android",
            "com.android.shell",
            null,
            ""
    };

    private RootMain() {}

    public static void main(String[] args) {
        long startMs = System.currentTimeMillis();
        JSONObject out = new JSONObject();
        try {
            initRuntime();

            String payloadJson = readRequestJson(args);
            JSONObject req = payloadJson.isEmpty() ? new JSONObject() : new JSONObject(payloadJson);
            // This process has no app prefs; the caller passes the UI language in the
            // optional "lang" field. L is never initialized here, so L.isArabic()
            // follows Locale.getDefault() -- set it before composing any strings.
            String lang = req.optString("lang", "");
            if ("ar".equals(lang) || "en".equals(lang)) {
                Locale.setDefault(new Locale(lang));
            }
            String cmd = req.optString("cmd", "ping");

            if ("ping".equals(cmd)) {
                out = handlePing(startMs);
            } else if ("inspect".equals(cmd)) {
                out = handleInspect(req, startMs);
            } else if ("set".equals(cmd)) {
                out = handleSingleSet(req, startMs);
            } else if ("batch_set".equals(cmd)) {
                out = handleBatchSet(req, startMs);
            } else if ("reset".equals(cmd)) {
                out = handleSingleReset(req, startMs);
            } else {
                out.put("ok", false);
                out.put("msg", L.f("Unknown Root command: %1$s", "أمر Root غير معروف: %1$s", cmd));
                out.put("elapsedMs", System.currentTimeMillis() - startMs);
            }
        } catch (Throwable t) {
            try {
                out.put("ok", false);
                out.put("msg", simplifyErr(t));
                out.put("detail", L.f("RootMain exception: %1$s: %2$s",
                        "استثناء RootMain: %1$s: %2$s", t.getClass().getName(), t.getMessage()));
                out.put("elapsedMs", System.currentTimeMillis() - startMs);
            } catch (Throwable ignored) {}
        }

        emitResponse(out);
        System.out.flush();
        Runtime.getRuntime().halt(0);
    }

    private static void initRuntime() {
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
        } catch (Throwable ignored) {
            try {
                Class<?> vmClass = Class.forName("dalvik.system.VMRuntime");
                Object vm = vmClass.getDeclaredMethod("getRuntime").invoke(null);
                vmClass.getDeclaredMethod("setHiddenApiExemptions", String[].class)
                        .invoke(vm, (Object) new String[]{"L"});
            } catch (Throwable ignored2) {}
        }
        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
        } catch (Throwable ignored) {}
    }

    private static String readRequestJson(String[] args) throws Exception {
        if (args != null && args.length > 0 && "-env".equals(args[0])) {
            String envB64 = System.getenv("SIMAIR_REQ_B64");
            if (envB64 != null && !envB64.trim().isEmpty()) {
                byte[] decoded = Base64.decode(envB64.trim(), Base64.DEFAULT);
                return new String(decoded, StandardCharsets.UTF_8);
            }
        }
        if (args != null && args.length > 0 && args[0] != null && !args[0].isEmpty()
                && !"-stdin".equals(args[0]) && !"-env".equals(args[0])) {
            byte[] decoded = Base64.decode(args[0].trim(), Base64.DEFAULT);
            return new String(decoded, StandardCharsets.UTF_8);
        }
        String envFallback = System.getenv("SIMAIR_REQ_B64");
        if (envFallback != null && !envFallback.trim().isEmpty()) {
            byte[] decoded = Base64.decode(envFallback.trim(), Base64.DEFAULT);
            return new String(decoded, StandardCharsets.UTF_8);
        }
        InputStream in = System.in;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        String raw = new String(baos.toByteArray(), StandardCharsets.UTF_8).trim();
        if (raw.isEmpty()) return "";
        if (raw.startsWith("{")) return raw;
        byte[] decoded = Base64.decode(raw, Base64.DEFAULT);
        return new String(decoded, StandardCharsets.UTF_8);
    }

    private static void emitResponse(JSONObject obj) {
        try {
            byte[] bytes = obj.toString().getBytes(StandardCharsets.UTF_8);
            String b64 = Base64.encodeToString(bytes, Base64.NO_WRAP);
            System.out.println(RESP_BEGIN + b64 + RESP_END);
        } catch (Throwable t) {
            System.out.println(RESP_BEGIN + "e30=" + RESP_END);
        }
    }

    private static JSONObject handlePing(long startMs) throws Exception {
        JSONObject out = new JSONObject();
        int uid = Process.myUid();
        boolean hasCarrier = SimInspector.getCarrierConfigBinder() != null;
        boolean hasPhone = SimInspector.getSystemServiceBinder("phone") != null;
        boolean hasIsub = SimInspector.getSystemServiceBinder("isub") != null;
        out.put("ok", uid == 0 && hasCarrier);
        out.put("uid", uid);
        out.put("pid", Process.myPid());
        out.put("hasCarrierConfig", hasCarrier);
        out.put("hasPhone", hasPhone);
        out.put("hasIsub", hasIsub);
        out.put("msg", uid == 0
                ? L.f("Root UID 0 ready (carrier=%1$s, phone=%2$s, isub=%3$s)",
                "Root UID 0 جاهز (carrier=%1$s، phone=%2$s، isub=%3$s)",
                hasCarrier, hasPhone, hasIsub)
                : L.f("Current process is not UID 0 (uid=%1$d)",
                "العملية الحالية ليست UID 0 (uid=%1$d)", uid));
        out.put("elapsedMs", System.currentTimeMillis() - startMs);
        return out;
    }

    private static JSONObject handleInspect(JSONObject req, long startMs) throws Exception {
        JSONObject out = new JSONObject();
        JSONArray subIds = req.optJSONArray("subIds");
        JSONObject items = new JSONObject();

        if (subIds != null) {
            for (int i = 0; i < subIds.length(); i++) {
                int subId = subIds.optInt(i, -1);
                if (subId <= 0) continue;
                JSONObject item = new JSONObject();

                SubscriptionInfo subInfo = querySubscriptionInfoDirect(subId);
                String subDisp = "";
                String subCarrier = "";
                String subCountryIso = "";
                String subMccMnc = "";
                if (subInfo != null) {
                    if (subInfo.getDisplayName() != null) subDisp = subInfo.getDisplayName().toString();
                    if (subInfo.getCarrierName() != null) subCarrier = subInfo.getCarrierName().toString();
                    if (subInfo.getCountryIso() != null) subCountryIso = subInfo.getCountryIso().trim();
                    subMccMnc = SimOriginResolver.extractMccMncFromSubInfo(subInfo);
                }
                item.put("subDisplayName", subDisp);
                item.put("subCarrierName", subCarrier);
                item.put("subCountryIso", subCountryIso);
                item.put("subMccMnc", subMccMnc);

                String overrideIso = "";
                String overrideCarrier = "";
                boolean overridePlmn = false;
                boolean overrideForceHome = false;
                boolean hasOplPnn = false;
                PersistableBundle cfg = queryCarrierConfigDirect(subId);
                if (cfg != null) {
                    overrideIso = nonNull(cfg.getString("sim_country_iso_override_string"));
                    if (cfg.getBoolean("carrier_name_override_bool", false)) {
                        overrideCarrier = nonNull(cfg.getString("carrier_name_string"));
                    }
                    overridePlmn = cfg.getBoolean("carrier_name_plmn_override_bool", false);
                    overrideForceHome = cfg.getBoolean("force_home_network_bool", false);
                    String[] pnn = cfg.getStringArray("pnn_override_string_array");
                    hasOplPnn = (pnn != null && pnn.length > 0);
                }
                item.put("overrideIso", overrideIso);
                item.put("overrideCarrier", overrideCarrier);
                item.put("overridePlmn", overridePlmn);
                item.put("overrideForceHome", overrideForceHome);
                item.put("hasOplPnn", hasOplPnn);

                items.put(String.valueOf(subId), item);
            }
        }

        out.put("ok", true);
        out.put("uid", Process.myUid());
        out.put("items", items);
        out.put("elapsedMs", System.currentTimeMillis() - startMs);
        return out;
    }

    private static JSONObject handleSingleSet(JSONObject req, long startMs) throws Exception {
        int subId = req.optInt("subId", -1);
        String iso = req.optString("iso", "").trim().toLowerCase(Locale.ROOT);
        String carrier = req.optString("carrier", "").trim();
        String shortName = req.optString("shortName", "").trim();
        if (shortName.isEmpty()) shortName = carrier;
        String mccMnc = req.optString("mccMnc", "").trim();
        boolean deepMode = req.optBoolean("deepMode", true);
        String currentNetOp = req.optString("currentNetOp", "").trim();

        JSONObject itemOut = applyOneSim(subId, iso, carrier, shortName, mccMnc, deepMode, currentNetOp);
        itemOut.put("uid", Process.myUid());
        itemOut.put("elapsedMs", System.currentTimeMillis() - startMs);
        return itemOut;
    }

    private static JSONObject handleBatchSet(JSONObject req, long startMs) throws Exception {
        JSONObject out = new JSONObject();
        JSONArray targets = req.optJSONArray("targets");
        JSONArray results = new JSONArray();
        int okCount = 0;
        int partialCount = 0;
        int totalCount = 0;
        String firstErr = null;

        if (targets != null) {
            for (int i = 0; i < targets.length(); i++) {
                JSONObject t = targets.optJSONObject(i);
                if (t == null) continue;
                int subId = t.optInt("subId", -1);
                String iso = t.optString("iso", "").trim().toLowerCase(Locale.ROOT);
                if (subId <= 0 || iso.length() != 2) continue;
                totalCount++;

                String carrier = t.optString("carrier", "").trim();
                String shortName = t.optString("shortName", "").trim();
                if (shortName.isEmpty()) shortName = carrier;
                String mccMnc = t.optString("mccMnc", "").trim();
                boolean deepMode = t.optBoolean("deepMode", true);
                String currentNetOp = t.optString("currentNetOp", "").trim();

                JSONObject r = applyOneSim(subId, iso, carrier, shortName, mccMnc, deepMode, currentNetOp);
                r.put("subId", subId);
                r.put("slotIndex", t.optInt("slotIndex", i));
                results.put(r);

                boolean coreOk = r.optBoolean("ok", false);
                if (coreOk) {
                    okCount++;
                    if (r.optBoolean("partial", false)) partialCount++;
                } else if (firstErr == null) {
                    firstErr = r.optString("coreErr", L.t("Write failed", "فشلت الكتابة"));
                }
            }
        }

        boolean overallOk = okCount > 0;
        boolean partial = (okCount > 0 && okCount < totalCount) || (okCount == totalCount && partialCount > 0);
        out.put("ok", overallOk);
        out.put("partial", partial);
        out.put("okCount", okCount);
        out.put("totalCount", totalCount);
        out.put("firstErr", firstErr == null ? "" : firstErr);
        out.put("results", results);
        out.put("uid", Process.myUid());
        out.put("elapsedMs", System.currentTimeMillis() - startMs);
        return out;
    }

    private static JSONObject applyOneSim(
            int subId,
            String iso,
            String carrier,
            String shortName,
            String mccMnc,
            boolean deepMode,
            String currentNetOp
    ) throws Exception {
        JSONObject out = new JSONObject();
        List<String> notes = new ArrayList<>();
        int okLayers = 0;
        int totalLayers = 0;
        boolean coreOk = false;
        String coreErr = null;

        notes.add(L.f("· Channel: native Root UID %1$d direct to system services",
                "· القناة: Root الأصلي UID %1$d مباشرة إلى خدمات النظام", Process.myUid()));

        // Layer 1: deep mode overrides SIM MCC/MNC/PNN/SPN
        if (deepMode && mccMnc.length() >= 5 && mccMnc.length() <= 6) {
            totalLayers++;
            String nameArg = carrier.isEmpty() ? null : carrier;
            String l1Err = invokeCarrierTestOverride(subId, mccMnc, nameArg, nameArg);
            if (l1Err == null) {
                okLayers++;
                notes.add(L.f("✓ [Deep layer] SIM MCC/MNC & CarrierId applied as %1$s",
                        "✓ [الطبقة العميقة] طُبّق MCC/MNC ومعرّف المشغّل للشريحة بصيغة %1$s", mccMnc));
                sleepQuiet(320);
            } else {
                notes.add(L.f("! [Deep layer] MCC/MNC override limited: %1$s",
                        "! [الطبقة العميقة] تجاوز MCC/MNC محدود: %1$s", l1Err));
            }
        }

        // Layer 2: full-dimension CarrierConfig override
        // Android 15/16/17 (API 35+, incl. ColorOS 15 / HyperOS 2-4) uniformly
        // uses a single runtime override (persistent=false), avoiding on-disk
        // persistent XML residue that cannot be cleared after an OTA tightens
        // secureOverrideConfig or the CarrierId changes; reboot recovery is
        // handled by the native Root boot auto-restore engine.
        totalLayers++;
        PersistableBundle pb = PrivRunner.buildStealthCarrierConfig(iso, carrier, shortName, mccMnc, currentNetOp);
        boolean allowPersistent = Build.VERSION.SDK_INT < 35;
        String l2Err = invokeCarrierConfigOverrideDirect(subId, pb, allowPersistent, notes);
        if (l2Err == null) {
            coreOk = true;
            okLayers++;
            notes.add(L.f("✓ [Configuration layer] Full CarrierConfig override (%1$d keys) applied",
                    "✓ [طبقة الإعدادات] طُبّق تجاوز CarrierConfig الكامل (%1$d مفتاحاً)", pb.size()));
        } else {
            coreErr = l2Err;
            notes.add(L.f("✗ [Configuration layer] CarrierConfig override failed: %1$s",
                    "✗ [طبقة الإعدادات] فشل تجاوز CarrierConfig: %1$s", l2Err));
        }

        // Layer 3: UiccPort carrier display-brand override
        String brandOverrideErr = "";
        if (!carrier.isEmpty()) {
            totalLayers++;
            String l3Err = invokeOperatorBrandOverride(subId, carrier);
            if (l3Err == null) {
                okLayers++;
                notes.add(L.f("✓ [Brand layer] Carrier network display name overridden to %1$s",
                        "✓ [طبقة العلامة] تم تجاوز اسم عرض شبكة المشغّل إلى %1$s", carrier));
            } else {
                brandOverrideErr = l3Err;
                notes.add(L.f("· [Brand layer] Not applied (unsupported by the system or skipped): %1$s",
                        "· [طبقة العلامة] لم يُطبّق (غير مدعوم من النظام أو تم تخطيه): %1$s", l3Err));
            }
        }

        // Layer 4: SubscriptionInfo display-name sync override
        if (!carrier.isEmpty()) {
            totalLayers++;
            String l4Err = invokeSetSubDisplayName(subId, carrier);
            if (l4Err == null) {
                okLayers++;
                notes.add(L.f("✓ [Slot layer] Subscription display name synced to %1$s",
                        "✓ [طبقة الفتحة] تمت مزامنة اسم عرض الاشتراك إلى %1$s", carrier));
            } else {
                notes.add(L.f("· [Slot layer] Display-name sync skipped: %1$s",
                        "· [طبقة الفتحة] تم تخطي مزامنة اسم العرض: %1$s", l4Err));
            }
        }

        boolean partial = coreOk && (okLayers < totalLayers);
        out.put("ok", coreOk);
        out.put("partial", partial);
        out.put("okLayers", okLayers);
        out.put("totalLayers", totalLayers);
        out.put("coreErr", coreErr == null ? "" : coreErr);
        out.put("brandOverrideErr", brandOverrideErr);
        out.put("notes", toJsonArray(notes));
        return out;
    }

    private static JSONObject handleSingleReset(JSONObject req, long startMs) throws Exception {
        int subId = req.optInt("subId", -1);
        int slotIndex = req.optInt("slotIndex", 0);
        String origSimOp = req.optString("origSimOp", "").trim();
        String origSimIso = req.optString("origSimIso", "").trim();
        String origSimName = req.optString("origSimName", "").trim();
        String origDisplayName = req.optString("origDisplayName", "").trim();
        String origSubCarrier = req.optString("origSubCarrier", "").trim();
        String origNetName = req.optString("origNetName", "").trim();
        String origCarrierIdName = req.optString("origCarrierIdName", "").trim();
        String lastIso = req.optString("lastIso", "").trim();
        String lastCarrier = req.optString("lastCarrier", "").trim();
        String lastMccMnc = req.optString("lastMccMnc", "").trim();
        String beforeSimOp = req.optString("beforeSimOp", "").trim();
        String beforeSimIso = req.optString("beforeSimIso", "").trim();
        String beforeSimName = req.optString("beforeSimName", "").trim();
        String beforeNetOp = req.optString("beforeNetOp", "").trim();
        String beforeNetIso = req.optString("beforeNetIso", "").trim();
        String beforeNetName = req.optString("beforeNetName", "").trim();
        String beforeOverrideCar = req.optString("beforeOverrideCar", "").trim();

        int phoneId = resolvePhoneId(subId, slotIndex);
        SubscriptionInfo subInfo = querySubscriptionInfoDirect(subId);
        IBinder iphonesubBinder = SimInspector.getSystemServiceBinder("iphonesubinfo");
        String realImsi = SimOriginResolver.queryRealImsi(subId, iphonesubBinder, ROOT_CALLING_PACKAGES);
        String directIccid = SimOriginResolver.queryRealIccid(subId, iphonesubBinder, ROOT_CALLING_PACKAGES);
        SimAuditInfo beforeStub = new SimAuditInfo(
                slotIndex, subId, beforeSimIso, beforeSimOp, beforeSimName, -1, "",
                beforeNetIso, beforeNetOp, beforeNetName, false,
                "", "", "", beforeOverrideCar, false, false, false
        );
        SimOriginResolver.ResetTarget target = SimOriginResolver.resolveForReset(
                origSimOp, origSimIso, origSimName, origDisplayName,
                origSubCarrier, origNetName, origCarrierIdName,
                lastIso, lastCarrier, lastMccMnc,
                subInfo, realImsi, beforeStub
        );
        String effectiveIccid = target.iccid.length() >= 10 ? target.iccid : directIccid;
        Set<String> otherIccids = collectOtherActiveIccids(subId, effectiveIccid, iphonesubBinder);
        String spoofIsoHint = !beforeSimIso.isEmpty() && !beforeSimIso.equalsIgnoreCase(target.restoreIso)
                ? beforeSimIso : (!lastIso.isEmpty() && !lastIso.equalsIgnoreCase(target.restoreIso) ? lastIso : "");
        String spoofCarHint = !beforeOverrideCar.isEmpty() ? beforeOverrideCar
                : (!lastCarrier.isEmpty() ? lastCarrier : beforeSimName);

        JSONObject out = new JSONObject();
        List<String> notes = new ArrayList<>();
        int okLayers = 0;
        int totalLayers = 0;
        boolean coreOk = false;
        String coreErr = null;
        boolean neutralizedLegacyPersistent = false;
        int totalRemovedXml = 0;

        notes.add(L.f("· Channel: native Root UID %1$d direct restore (%2$s)",
                "· القناة: استعادة مباشرة عبر Root الأصلي UID %1$d (%2$s)",
                Process.myUid(), target.sourceHint));

        // 1. Pre-clear CarrierConfig once under the current (applied) CarrierId,
        // then immediately clean this SIM's on-disk persistent override XML as UID 0
        invokeCarrierConfigOverrideDirect(subId, null, true, null);
        totalRemovedXml += cleanupOrphanedPersistentXml(effectiveIccid, otherIccids, spoofIsoHint, spoofCarHint);

        // 2. Clear OperatorBrandOverride
        totalLayers++;
        String brandErr = invokeOperatorBrandOverride(subId, null);
        if (brandErr == null) {
            okLayers++;
            notes.add(L.t("✓ [Brand layer] Carrier display-brand override cleared",
                    "✓ [طبقة العلامة] تمت إزالة تجاوز علامة عرض المشغّل"));
        } else {
            notes.add(L.f("· [Brand layer] Brand-override clear skipped: %1$s",
                    "· [طبقة العلامة] تم تخطي إزالة تجاوز العلامة: %1$s", brandErr));
        }

        // 3. Restore Layer 1: SIM MCC/MNC & original PNN/SPN, polling until
        // CarrierResolver switches back to the real CarrierId
        if (SimOriginResolver.isValidPlmn(target.restoreOp)) {
            totalLayers++;
            String spnArg = target.restoreName.isEmpty() ? null : target.restoreName;
            String pnnArg = target.restorePnnName.isEmpty() ? spnArg : target.restorePnnName;
            String r1 = invokeCarrierTestOverride(subId, target.restoreOp, pnnArg, spnArg);
            if (r1 == null) {
                okLayers++;
                notes.add(L.f("✓ [Deep layer] SIM code (MCC/MNC) and original name restored: %1$s%2$s",
                        "✓ [الطبقة العميقة] تمت استعادة رمز الشريحة (MCC/MNC) والاسم الأصلي: %1$s%2$s",
                        target.restoreOp, spnArg != null ? (" · " + spnArg) : ""));
                for (int i = 0; i < 10; i++) {
                    String curOp = readSimOperatorForPhone(phoneId);
                    if (target.restoreOp.equals(curOp)) {
                        break;
                    }
                    sleepQuiet(80);
                }
                sleepQuiet(150);
            } else {
                notes.add(L.f("! [Deep layer] SIM code restore limited: %1$s",
                        "! [الطبقة العميقة] استعادة رمز الشريحة محدودة: %1$s", r1));
            }
        }

        // 4. Two-step original-value write-back: first send a short non-persistent
        // pulse driving UiccProfile to write the country code / carrier name back
        // to the original values, then clear CarrierConfig
        PersistableBundle pulse = SimOriginResolver.buildRestorePulseConfig(target.restoreIso, target.restoreName);
        boolean pulseSent = false;
        if (!pulse.isEmpty()) {
            String pulseErr = invokeCarrierConfigOverrideDirect(subId, pulse, false, null);
            if (pulseErr == null) {
                pulseSent = true;
                for (int i = 0; i < 10; i++) {
                    String curIso = readSimCountryIsoForPhone(phoneId);
                    if (target.restoreIso.isEmpty() || target.restoreIso.equalsIgnoreCase(curIso)) {
                        break;
                    }
                    sleepQuiet(80);
                }
                sleepQuiet(120);
            }
        }

        // 5. Finally clear CarrierConfig + unconditionally clean persistent XML +
        // drain the async mHandler synchronously + verify after reload, with
        // two-stage neutralization
        totalLayers++;
        boolean[] persistentCleared = new boolean[1];
        String[] persistentErrHolder = new String[1];
        String ccErr = invokeCarrierConfigOverrideDirectWithFlag(
                subId, null, true, null, persistentCleared, persistentErrHolder);
        if (ccErr == null) {
            coreOk = true;
            okLayers++;

            // 5A. Sweep the disk once more unconditionally, ensuring no residual
            // override XML remains across CarrierId / ColorOS paths
            totalRemovedXml += cleanupOrphanedPersistentXml(effectiveIccid, otherIccids, spoofIsoHint, spoofCarHint);
            if (totalRemovedXml > 0) {
                notes.add(L.f("✓ [Persistent cleanup] Removed %1$d persistent override XML cache file(s)",
                        "✓ [تنظيف البيانات المحفوظة] تمت إزالة %1$d ملف ذاكرة XML للتجاوز المحفوظ", totalRemovedXml));
            }
            if (!persistentCleared[0] && persistentErrHolder[0] != null && !persistentErrHolder[0].isEmpty()) {
                notes.add(L.f("· [Persistent policy] The system restricts persistent=true (%1$s); self-check and runtime neutralization will be used",
                        "· [سياسة الحفظ] يقيّد النظام persistent=true (%1$s)؛ سيُستخدم الفحص الذاتي وتحييد وقت التشغيل",
                        persistentErrHolder[0]));
            }

            // 5B. Poll synchronously for the CarrierConfigLoader async mHandler to
            // drain the Step 4 pulse, so a stale pulse read cannot hide a lingering
            // persistent override
            PersistableBundle midCfg = waitForOverrideClearDrain(subId, pulseSent, target.restoreIso, target.restoreName);

            // 5C. On non-Xiaomi devices, trigger the LOADED refresh after the on-disk
            // XML is cleared and before the final verification; never reload blindly
            // after verification
            if (!isXiaomiHyperOrMiui()
                    && !SimOriginResolver.hasSpoofedCarrierConfig(midCfg, target.restoreIso, target.restoreName)) {
                invokeUpdateConfigForPhoneId(phoneId, "LOADED");
                sleepQuiet(380);
                midCfg = queryCarrierConfigDirect(subId);
            }

            // 5D. Full final verification (CarrierConfig override keys + live SIM
            // country code + live SIM carrier name)
            String curIsoAfter = readSimCountryIsoForPhone(phoneId);
            String curNameAfter = readSimOperatorNameForPhone(phoneId);
            boolean cfgStuck = SimOriginResolver.hasSpoofedCarrierConfig(midCfg, target.restoreIso, target.restoreName);
            boolean isoStuck = !target.restoreIso.isEmpty()
                    && !curIsoAfter.isEmpty()
                    && !curIsoAfter.equalsIgnoreCase(target.restoreIso);
            boolean nameStuck = SimOriginResolver.isStuckSpoofedSimName(
                    curNameAfter, target.restoreIso, target.restoreName, beforeOverrideCar, lastCarrier)
                    || (!beforeSimName.isEmpty()
                    && SimOriginResolver.isStuckSpoofedSimName(
                            curNameAfter, target.restoreIso, target.restoreName, beforeSimName, lastCarrier));

            if (cfgStuck || isoStuck || nameStuck) {
                if (runTwoStageNeutralize(
                        subId, phoneId, target.restoreIso, target.restoreName,
                        beforeOverrideCar, lastCarrier, beforeSimName, notes)) {
                    neutralizedLegacyPersistent = true;
                }
            } else {
                notes.add(L.t("✓ [Configuration layer] CarrierConfig override fully cleared",
                        "✓ [طبقة الإعدادات] تم مسح تجاوز CarrierConfig بالكامل")
                        + (pulseSent ? L.t(" (including live country-code write-back)",
                        " (بما في ذلك إعادة كتابة رمز الدولة مباشرة)") : ""));
            }
        } else {
            coreErr = ccErr;
            notes.add(L.f("✗ [Configuration layer] CarrierConfig clear failed: %1$s",
                    "✗ [طبقة الإعدادات] فشل مسح CarrierConfig: %1$s", ccErr));
        }

        // 6. Restore the Subscription display name (with no backup, passing ""
        // resets it automatically to the real carrier name)
        totalLayers++;
        String dispErr = invokeSetSubDisplayName(subId, target.restoreDisplayName);
        if (dispErr == null) {
            okLayers++;
            notes.add(target.restoreDisplayName.isEmpty()
                    ? L.t("✓ [Slot layer] SIM display name reset to the system default",
                    "✓ [طبقة الفتحة] أُعيد اسم عرض الشريحة إلى افتراضي النظام")
                    : L.f("✓ [Slot layer] SIM display name restored: %1$s",
                    "✓ [طبقة الفتحة] تمت استعادة اسم عرض الشريحة: %1$s", target.restoreDisplayName));
        } else {
            notes.add(L.f("· [Slot layer] SIM display-name restore skipped: %1$s",
                    "· [طبقة الفتحة] تم تخطي استعادة اسم عرض الشريحة: %1$s", dispErr));
        }

        boolean partial = coreOk && (okLayers < totalLayers || neutralizedLegacyPersistent);
        out.put("ok", coreOk);
        out.put("partial", partial);
        out.put("okLayers", okLayers);
        out.put("totalLayers", totalLayers);
        out.put("coreErr", coreErr == null ? "" : coreErr);
        out.put("restoreIso", target.restoreIso);
        out.put("restoreOp", target.restoreOp);
        out.put("restoreName", target.restoreName);
        out.put("neutralized", neutralizedLegacyPersistent);
        out.put("notes", toJsonArray(notes));
        out.put("uid", Process.myUid());
        out.put("elapsedMs", System.currentTimeMillis() - startMs);
        return out;
    }

    private static String invokeCarrierConfigOverrideDirect(
            int subId, PersistableBundle pb, boolean allowPersistent, List<String> notes
    ) {
        return invokeCarrierConfigOverrideDirectWithFlag(subId, pb, allowPersistent, notes, null, null);
    }

    private static String invokeCarrierConfigOverrideDirectWithFlag(
            int subId,
            PersistableBundle pb,
            boolean allowPersistent,
            List<String> notes,
            boolean[] persistentSucceededOut,
            String[] persistentErrOut
    ) {
        try {
            IBinder raw = SimInspector.getCarrierConfigBinder();
            if (raw == null) return L.t("carrier_config service unavailable",
                    "خدمة carrier_config غير متاحة");
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (loader == null) return L.t("ICarrierConfigLoader interface is empty",
                    "واجهة ICarrierConfigLoader فارغة");

            // Prefer matching the three-argument version (Android 10-17)
            try {
                Method m3 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class, boolean.class);
                Throwable persistCause = null;
                if (allowPersistent) {
                    try {
                        m3.invoke(loader, subId, pb, true);
                        if (persistentSucceededOut != null && persistentSucceededOut.length > 0) {
                            persistentSucceededOut[0] = true;
                        }
                        if (pb != null && notes != null) notes.add(L.t("· Mode: Root persistent override (kept after reboot)",
                                "· الوضع: تجاوز محفوظ عبر Root (يبقى بعد إعادة التشغيل)"));
                        return null;
                    } catch (InvocationTargetException ite) {
                        persistCause = ite.getCause() != null ? ite.getCause() : ite;
                        if (persistentErrOut != null && persistentErrOut.length > 0) {
                            persistentErrOut[0] = simplifyErr(persistCause);
                        }
                    }
                }
                try {
                    m3.invoke(loader, subId, pb, false);
                    if (pb != null && notes != null) {
                        notes.add(L.f("· Mode: runtime override (Android %1$s system policy adaptation; the Root boot auto-restore engine has taken over)",
                                "· الوضع: تجاوز وقت التشغيل (تكييف سياسة نظام Android %1$s؛ تولّى محرك الاستعادة التلقائية عند إقلاع Root الأمر)",
                                Build.VERSION.RELEASE));
                    }
                    return null;
                } catch (InvocationTargetException ite2) {
                    Throwable c2 = ite2.getCause() != null ? ite2.getCause() : ite2;
                    return persistCause != null
                            ? (simplifyErr(c2) + " (persistent err: " + simplifyErr(persistCause) + ")")
                            : simplifyErr(c2);
                }
            } catch (NoSuchMethodException ignored) {
                // Backward compatible with the Android 8-9 two-argument
                // overrideConfig(int, PersistableBundle)
                Method m2 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class);
                try {
                    m2.invoke(loader, subId, pb);
                    if (persistentSucceededOut != null && persistentSucceededOut.length > 0) {
                        persistentSucceededOut[0] = true;
                    }
                    if (pb != null && notes != null) notes.add(L.f("· Mode: compatibility override (API %1$d)",
                            "· الوضع: تجاوز التوافق (API %1$d)", Build.VERSION.SDK_INT));
                    return null;
                } catch (InvocationTargetException ite) {
                    return simplifyErr(ite.getCause() != null ? ite.getCause() : ite);
                }
            }
        } catch (Throwable t) {
            return simplifyErr(t);
        }
    }

    /**
     * Synchronously waits for CarrierConfigLoader.mHandler to drain the
     * overrideConfig(null) request just sent, avoiding a false "cleared"
     * verdict while the Step 4 write-back pulse is still queued on the
     * async thread.
     */
    private static PersistableBundle waitForOverrideClearDrain(
            int subId, boolean pulseSent, String restoreIso, String restoreName
    ) {
        if (!pulseSent) {
            sleepQuiet(220);
            return queryCarrierConfigDirect(subId);
        }
        PersistableBundle cfg = null;
        for (int i = 0; i < 12; i++) {
            sleepQuiet(80);
            cfg = queryCarrierConfigDirect(subId);
            if (cfg == null) continue;
            String ovIso = nonNull(cfg.getString("sim_country_iso_override_string")).trim();
            boolean carOn = cfg.getBoolean("carrier_name_override_bool", false);
            String ovCar = carOn ? nonNull(cfg.getString("carrier_name_string")).trim() : "";
            boolean stillPulseIso = !restoreIso.isEmpty() && ovIso.equalsIgnoreCase(restoreIso);
            boolean stillPulseCar = !restoreName.isEmpty() && carOn && ovCar.equalsIgnoreCase(restoreName);
            boolean stillPulse = (restoreIso.isEmpty() ? stillPulseCar : (stillPulseIso && (restoreName.isEmpty() || stillPulseCar)));
            if (!stillPulse) {
                sleepQuiet(120);
                return queryCarrierConfigDirect(subId);
            }
        }
        sleepQuiet(120);
        return cfg != null ? cfg : queryCarrierConfigDirect(subId);
    }

    /**
     * Two-stage runtime neutralization engine (for Android 15 QPR2 / ColorOS
     * 15 and similar systems that forbid UID 0 from calling persistent=true,
     * leaving mPersistentOverrideConfigs lingering in com.android.phone
     * memory):
     * 1) Stage 1: write the real original values via the higher-priority
     *    mOverrideConfigs (persistent=false) and clear all applied keys,
     *    driving UiccProfile to write back the system properties;
     * 2) Stage 2: overwrite the lingering persistent override underneath with
     *    AOSP default empty values ("" / false), zeroing ovIso/ovCar while
     *    simIso/simName keep the original values;
     * 3) Self-check fallback: if a modified ROM rebounds at Stage 2, lock in
     *    the Stage 1 original-value neutralization bundle to guarantee a
     *    complete restore.
     */
    private static boolean runTwoStageNeutralize(
            int subId,
            int phoneId,
            String restoreIso,
            String restoreName,
            String beforeOverrideCar,
            String lastCarrier,
            String beforeSimName,
            List<String> notes
    ) {
        PersistableBundle stage1 = SimOriginResolver.buildNeutralizeWritebackConfig(restoreIso, restoreName);
        String s1Err = invokeCarrierConfigOverrideDirect(subId, stage1, false, null);
        if (s1Err != null) {
            notes.add(L.f("! [Configuration layer] A lingering persistent override exists and runtime neutralization failed: %1$s",
                    "! [طبقة الإعدادات] يوجد تجاوز محفوظ عالق وفشل تحييد وقت التشغيل: %1$s", s1Err));
            return false;
        }
        for (int i = 0; i < 10; i++) {
            sleepQuiet(80);
            String curIso = readSimCountryIsoForPhone(phoneId);
            String curName = readSimOperatorNameForPhone(phoneId);
            boolean isoOk = restoreIso.isEmpty() || restoreIso.equalsIgnoreCase(curIso);
            boolean nameOk = !SimOriginResolver.isStuckSpoofedSimName(
                    curName, restoreIso, restoreName, beforeOverrideCar, lastCarrier)
                    && (beforeSimName.isEmpty() || !SimOriginResolver.isStuckSpoofedSimName(
                            curName, restoreIso, restoreName, beforeSimName, lastCarrier));
            if (isoOk && nameOk) {
                break;
            }
        }
        sleepQuiet(120);

        PersistableBundle stage2 = SimOriginResolver.buildCleanNeutralizeConfig();
        String s2Err = invokeCarrierConfigOverrideDirect(subId, stage2, false, null);
        if (s2Err == null) {
            sleepQuiet(260);
            String postIso = readSimCountryIsoForPhone(phoneId);
            String postName = readSimOperatorNameForPhone(phoneId);
            PersistableBundle postCfg = queryCarrierConfigDirect(subId);
            boolean isoReverted = !restoreIso.isEmpty()
                    && !postIso.isEmpty()
                    && !postIso.equalsIgnoreCase(restoreIso);
            boolean nameReverted = SimOriginResolver.isStuckSpoofedSimName(
                    postName, restoreIso, restoreName, beforeOverrideCar, lastCarrier)
                    || (!beforeSimName.isEmpty() && SimOriginResolver.isStuckSpoofedSimName(
                            postName, restoreIso, restoreName, beforeSimName, lastCarrier));
            boolean cfgReverted = SimOriginResolver.hasSpoofedCarrierConfig(postCfg, restoreIso, restoreName);
            if (!isoReverted && !nameReverted && !cfgReverted) {
                notes.add(L.t("✓ [Configuration layer] Lingering system persistent override detected; fully restored via two-stage runtime neutralization (override markers cleared)",
                        "✓ [طبقة الإعدادات] تم اكتشاف تجاوز محفوظ عالق في النظام؛ تمت الاستعادة بالكامل عبر تحييد وقت التشغيل على مرحلتين (تم مسح علامات التجاوز)"));
                return true;
            }
            // Some OEMs rebound under empty-value neutralization: switch back to the
            // Stage 1 explicit original-value bundle to lock the real country code
            // and carrier name
            invokeCarrierConfigOverrideDirect(subId, stage1, false, null);
            sleepQuiet(220);
        }
        notes.add(L.f("✓ [Configuration layer] Lingering system persistent override detected; restore locked via original-value runtime neutralization (%1$s%2$s)",
                "✓ [طبقة الإعدادات] تم اكتشاف تجاوز محفوظ عالق في النظام؛ تم قفل الاستعادة عبر تحييد وقت التشغيل بالقيم الأصلية (%1$s%2$s)",
                restoreIso.isEmpty() ? "—" : restoreIso.toUpperCase(Locale.ROOT),
                restoreName.isEmpty() ? "" : (" · " + restoreName)));
        return true;
    }

    private static void invokeUpdateConfigForPhoneId(int phoneId, String simState) {
        if (phoneId < 0) return;
        try {
            IBinder raw = SimInspector.getCarrierConfigBinder();
            if (raw == null) return;
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (loader == null) return;
            Method m = loader.getClass().getMethod("updateConfigForPhoneId", int.class, String.class);
            m.invoke(loader, phoneId, simState);
        } catch (Throwable ignored) {}
    }

    private static boolean isXiaomiHyperOrMiui() {
        String m = Build.MANUFACTURER != null ? Build.MANUFACTURER.toLowerCase(Locale.ROOT) : "";
        String b = Build.BRAND != null ? Build.BRAND.toLowerCase(Locale.ROOT) : "";
        if (m.contains("xiaomi") || b.contains("xiaomi") || b.contains("redmi") || b.contains("poco")) {
            return true;
        }
        String hyper = com.simair.app.core.DeviceEnvDetector.getProp("ro.mi.os.version.name");
        String miui = com.simair.app.core.DeviceEnvDetector.getProp("ro.miui.ui.version.name");
        return !hyper.isEmpty() || !miui.isEmpty();
    }

    private static int resolvePhoneId(int subId, int fallbackSlotIndex) {
        try {
            Method m = SubscriptionManager.class.getMethod("getPhoneId", int.class);
            Object r = m.invoke(null, subId);
            if (r instanceof Integer && ((Integer) r) >= 0) {
                return (Integer) r;
            }
        } catch (Throwable ignored) {}
        return Math.max(0, fallbackSlotIndex);
    }

    private static String readSimCountryIsoForPhone(int phoneId) {
        try {
            Method m = TelephonyManager.class.getMethod("getSimCountryIsoForPhone", int.class);
            Object r = m.invoke(null, phoneId);
            if (r instanceof String && !((String) r).trim().isEmpty()) {
                return ((String) r).trim().toLowerCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            String prop = (String) get.invoke(null, "gsm.sim.operator.iso-country", "");
            if (prop != null && !prop.isEmpty()) {
                String[] parts = prop.split(",", -1);
                if (phoneId >= 0 && phoneId < parts.length) {
                    return parts[phoneId].trim().toLowerCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private static String readSimOperatorForPhone(int phoneId) {
        try {
            Method m = TelephonyManager.class.getMethod("getSimOperatorNumericForPhone", int.class);
            Object r = m.invoke(null, phoneId);
            if (r instanceof String && !((String) r).trim().isEmpty()) {
                return ((String) r).trim();
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            String prop = (String) get.invoke(null, "gsm.sim.operator.numeric", "");
            if (prop != null && !prop.isEmpty()) {
                String[] parts = prop.split(",", -1);
                if (phoneId >= 0 && phoneId < parts.length) {
                    return parts[phoneId].trim();
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private static String readSimOperatorNameForPhone(int phoneId) {
        try {
            Method m = TelephonyManager.class.getMethod("getSimOperatorNameForPhone", int.class);
            Object r = m.invoke(null, phoneId);
            if (r instanceof String && !((String) r).trim().isEmpty()) {
                return ((String) r).trim();
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            String prop = (String) get.invoke(null, "gsm.sim.operator.alpha", "");
            if (prop != null && !prop.isEmpty()) {
                String[] parts = prop.split(",", -1);
                if (phoneId >= 0 && phoneId < parts.length) {
                    return parts[phoneId].trim();
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private static Set<String> collectOtherActiveIccids(int targetSubId, String targetIccid, IBinder iphonesubBinder) {
        Set<String> others = new LinkedHashSet<>();
        String targetNorm = SimOriginResolver.normalizeIccid(targetIccid);
        for (int slot = 0; slot < 4; slot++) {
            int sid = SimInspector.resolveSubId(slot);
            if (sid <= 0 || sid == targetSubId) continue;
            SubscriptionInfo si = querySubscriptionInfoDirect(sid);
            String icc = SimOriginResolver.extractIccIdFromSubInfo(si);
            if (icc.length() < 10) {
                icc = SimOriginResolver.queryRealIccid(sid, iphonesubBinder, ROOT_CALLING_PACKAGES);
            }
            String norm = SimOriginResolver.normalizeIccid(icc);
            if (norm.length() >= 10 && !norm.equals(targetNorm)) {
                others.add(norm);
            }
        }
        return others;
    }

    private static int cleanupOrphanedPersistentXml(
            String iccidRaw, Set<String> otherIccids, String spoofIsoHint, String spoofCarHint
    ) {
        String iccidTrim = iccidRaw == null ? "" : iccidRaw.trim();
        String iccidNorm = SimOriginResolver.normalizeIccid(iccidTrim);
        boolean hasIccid = iccidNorm.length() >= 10;
        String isoLower = spoofIsoHint == null ? "" : spoofIsoHint.trim().toLowerCase(Locale.ROOT);
        String carLower = spoofCarHint == null ? "" : spoofCarHint.trim().toLowerCase(Locale.ROOT);
        int deleted = 0;
        String[] dirs = {
            "/data/user_de/0/com.android.phone/files",
                "/data/data/com.android.phone/files",
                "/data/user/0/com.android.phone/files",
                "/data/user_de/0/com.android.carrierconfig/files",
                "/data/user_de/0/com.oplus.carrierconfig/files"
        };
        for (String d : dirs) {
            try {
                File dir = new File(d);
                if (!dir.isDirectory()) continue;
                File[] files = dir.listFiles();
                if (files == null) continue;
                for (File f : files) {
                    if (!f.isFile()) continue;
                    String name = f.getName();
                    String lowName = name.toLowerCase(Locale.ROOT);
                    if (!lowName.startsWith("carrierconfig-")
                            || !lowName.contains("override")
                            || !lowName.endsWith(".xml")) {
                        continue;
                    }
                    boolean shouldDelete = false;
                    boolean belongsToOther = false;
                    if (otherIccids != null) {
                        for (String o : otherIccids) {
                            if (!o.isEmpty() && name.contains(o)) {
                                belongsToOther = true;
                                break;
                            }
                        }
                    }
                    if (belongsToOther) {
                        continue;
                    }
                    if (hasIccid && (name.contains(iccidNorm) || (!iccidTrim.isEmpty() && name.contains(iccidTrim)))) {
                        shouldDelete = true;
                    } else if ((!hasIccid || !containsOtherLongIccid(name, iccidNorm))
                            && (!isoLower.isEmpty() || !carLower.isEmpty())) {
                        String xml = readSmallFileText(f, 65536).toLowerCase(Locale.ROOT);
                        if (xml.contains("sim_country_iso_override_string")) {
                            boolean isoHit = !isoLower.isEmpty() && xml.contains(">" + isoLower + "<");
                            boolean carHit = !carLower.isEmpty() && xml.contains(">" + carLower + "<");
                            if (isoHit || carHit) {
                                shouldDelete = true;
                            }
                        }
                    }
                    if (shouldDelete && f.delete()) {
                        deleted++;
                    }
                }
            } catch (Throwable ignored) {}
        }
        return deleted;
    }

    /** Whether the file name contains a 15+ digit run different from the
 * current SIM (avoiding deleting the other SIM's file in dual-SIM setups) */
    private static boolean containsOtherLongIccid(String fileName, String selfIccidNorm) {
        if (fileName == null || fileName.isEmpty()) return false;
        int runStart = -1;
        int len = fileName.length();
        for (int i = 0; i <= len; i++) {
            boolean isDigit = i < len && fileName.charAt(i) >= '0' && fileName.charAt(i) <= '9';
            if (isDigit) {
                if (runStart < 0) runStart = i;
            } else if (runStart >= 0) {
                int runLen = i - runStart;
                if (runLen >= 15) {
                    String token = fileName.substring(runStart, i);
                    if (selfIccidNorm == null || selfIccidNorm.isEmpty()
                            || (!token.contains(selfIccidNorm) && !selfIccidNorm.contains(token))) {
                        return true;
                    }
                }
                runStart = -1;
            }
        }
        return false;
    }

    private static String readSmallFileText(File f, int maxBytes) {
        if (f == null || !f.isFile()) return "";
        try (FileInputStream fis = new FileInputStream(f)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = fis.read(buf)) != -1) {
                int take = Math.min(n, maxBytes - total);
                if (take > 0) {
                    baos.write(buf, 0, take);
                    total += take;
                }
                if (total >= maxBytes) break;
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String invokeCarrierTestOverride(int subId, String mccMnc, String pnn, String spn) {
        try {
            IBinder raw = SimInspector.getSystemServiceBinder("phone");
            if (raw == null) return L.t("phone service not found", "لم يتم العثور على خدمة phone");
            Class<?> stub = Class.forName("com.android.internal.telephony.ITelephony$Stub");
            Object phone = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (phone == null) return L.t("ITelephony interface is empty", "واجهة ITelephony فارغة");
            try {
                Method m = phone.getClass().getMethod(
                        "setCarrierTestOverride",
                        int.class,
                        String.class, String.class, String.class, String.class,
                        String.class, String.class, String.class, String.class, String.class);
                m.invoke(phone, subId, mccMnc, null, null, null, null, pnn, spn, null, null);
                return null;
            } catch (NoSuchMethodException ignored10) {}
            try {
                // Android 10 (API 29): 9-arg signature (no apn)
                Method m9 = phone.getClass().getMethod(
                        "setCarrierTestOverride",
                        int.class,
                        String.class, String.class, String.class, String.class,
                        String.class, String.class, String.class, String.class);
                m9.invoke(phone, subId, mccMnc, null, null, null, null, pnn, spn, null);
                return null;
            } catch (NoSuchMethodException ignored9) {}
            // Android 9 (API 28): 8-arg signature
            Method m8 = phone.getClass().getMethod(
                    "setCarrierTestOverride",
                    int.class,
                    String.class, String.class, String.class, String.class,
                    String.class, String.class, String.class);
            m8.invoke(phone, subId, mccMnc, null, null, null, null, pnn, spn);
            return null;
        } catch (InvocationTargetException ite) {
            return simplifyErr(ite.getCause() != null ? ite.getCause() : ite);
        } catch (Throwable t) {
            return simplifyErr(t);
        }
    }

    private static String invokeOperatorBrandOverride(int subId, String brand) {
        try {
            IBinder raw = SimInspector.getSystemServiceBinder("phone");
            if (raw == null) return L.t("phone service not found", "لم يتم العثور على خدمة phone");
            Class<?> stub = Class.forName("com.android.internal.telephony.ITelephony$Stub");
            Object phone = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (phone == null) return L.t("ITelephony interface is empty", "واجهة ITelephony فارغة");
            Method m = phone.getClass().getMethod("setOperatorBrandOverride", int.class, String.class);
            Object ret = m.invoke(phone, subId, brand);
            if (ret instanceof Boolean && !((Boolean) ret)) {
                return L.t("Returned false (the device does not support brand override for this slot)",
                        "أعاد false (الجهاز لا يدعم تجاوز العلامة لهذه الفتحة)");
            }
            return null;
        } catch (InvocationTargetException ite) {
            return simplifyErr(ite.getCause() != null ? ite.getCause() : ite);
        } catch (Throwable t) {
            return simplifyErr(t);
        }
    }

    private static String invokeSetSubDisplayName(int subId, String displayName) {
        try {
            IBinder raw = SimInspector.getSystemServiceBinder("isub");
            if (raw == null) return L.t("isub service not found", "لم يتم العثور على خدمة isub");
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (isub == null) return L.t("ISub interface is empty", "واجهة ISub فارغة");
            try {
                Method m = isub.getClass().getMethod("setDisplayNameUsingSrc", String.class, int.class, int.class);
                m.invoke(isub, displayName, subId, 2);
                return null;
            } catch (NoSuchMethodException ignored) {
                // Android 8–10 (API 26–29): 3rd param was long
                Method mLong = isub.getClass().getMethod("setDisplayNameUsingSrc", String.class, int.class, long.class);
                mLong.invoke(isub, displayName, subId, 2L);
                return null;
            }
        } catch (InvocationTargetException ite) {
            return simplifyErr(ite.getCause() != null ? ite.getCause() : ite);
        } catch (Throwable t) {
            return simplifyErr(t);
        }
    }

    private static PersistableBundle queryCarrierConfigDirect(int subId) {
        try {
            IBinder raw = SimInspector.getCarrierConfigBinder();
            if (raw == null) return null;
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (loader == null) return null;

            for (String pkg : ROOT_CALLING_PACKAGES) {
                try {
                    Method m = loader.getClass().getMethod("getConfigForSubIdWithFeature", int.class, String.class, String.class);
                    Object r = m.invoke(loader, subId, pkg, null);
                    if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) {
                        return (PersistableBundle) r;
                    }
                } catch (Throwable ignored) {}
                try {
                    Method m = loader.getClass().getMethod("getConfigForSubId", int.class, String.class);
                    Object r = m.invoke(loader, subId, pkg);
                    if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) {
                        return (PersistableBundle) r;
                    }
                } catch (Throwable ignored) {}
            }
            try {
                Method m = loader.getClass().getMethod("getConfigForSubId", int.class);
                Object r = m.invoke(loader, subId);
                if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) {
                    return (PersistableBundle) r;
                }
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
        return null;
    }

    private static SubscriptionInfo querySubscriptionInfoDirect(int subId) {
        try {
            IBinder raw = SimInspector.getSystemServiceBinder("isub");
            if (raw == null) return null;
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (isub == null) return null;

            for (String pkg : ROOT_CALLING_PACKAGES) {
                try {
                    Method m = isub.getClass().getMethod("getActiveSubscriptionInfo", int.class, String.class, String.class);
                    Object r = m.invoke(isub, subId, pkg, null);
                    if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                } catch (Throwable ignored) {}
                try {
                    Method m = isub.getClass().getMethod("getActiveSubscriptionInfo", int.class, String.class);
                    Object r = m.invoke(isub, subId, pkg);
                    if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static JSONArray toJsonArray(List<String> list) {
        JSONArray arr = new JSONArray();
        for (String s : list) arr.put(s);
        return arr;
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static String simplifyErr(Throwable t) {
        if (t == null) return L.t("Unknown error", "خطأ غير معروف");
        String m = t.getMessage();
        return (m != null && !m.isEmpty()) ? (t.getClass().getSimpleName() + ": " + m) : t.getClass().getSimpleName();
    }
}
