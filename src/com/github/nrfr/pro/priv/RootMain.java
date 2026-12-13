package com.github.nrfr.pro.priv;

import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.Process;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Base64;
import com.github.nrfr.pro.core.SimInspector;
import com.github.nrfr.pro.core.SimOriginResolver;
import com.github.nrfr.pro.model.SimAuditInfo;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * 原生 Root 模式核心执行器：
 * 通过 su + /system/bin/app_process 在独立 UID 0 进程中运行，完全不依赖 Shizuku，
 * 也不会杀死或重启宿主 App 进程。
 *
 * 通信协议：
 * - 请求：从 stdin 读取单行 Base64(UTF-8 JSON)
 * - 响应：向 stdout 输出 NRFR_ROOT_RESP_BEGIN:<Base64(UTF-8 JSON)>:NRFR_ROOT_RESP_END
 */
public final class RootMain {
    public static final String RESP_BEGIN = "NRFR_ROOT_RESP_BEGIN:";
    public static final String RESP_END = ":NRFR_ROOT_RESP_END";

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
                out.put("msg", "未知 Root 指令: " + cmd);
                out.put("elapsedMs", System.currentTimeMillis() - startMs);
            }
        } catch (Throwable t) {
            try {
                out.put("ok", false);
                out.put("msg", simplifyErr(t));
                out.put("detail", "RootMain 异常: " + t.getClass().getName() + ": " + t.getMessage());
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
        } catch (Throwable ignored) {}
        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
        } catch (Throwable ignored) {}
    }

    private static String readRequestJson(String[] args) throws Exception {
        if (args != null && args.length > 0 && args[0] != null && !args[0].isEmpty() && !"-stdin".equals(args[0])) {
            byte[] decoded = Base64.decode(args[0].trim(), Base64.DEFAULT);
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
                ? ("Root UID 0 就绪 (carrier=" + hasCarrier + ", phone=" + hasPhone + ", isub=" + hasIsub + ")")
                : ("当前进程非 UID 0 (uid=" + uid + ")"));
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
                if (subInfo != null) {
                    if (subInfo.getDisplayName() != null) subDisp = subInfo.getDisplayName().toString();
                    if (subInfo.getCarrierName() != null) subCarrier = subInfo.getCarrierName().toString();
                }
                item.put("subDisplayName", subDisp);
                item.put("subCarrierName", subCarrier);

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
                    firstErr = r.optString("coreErr", "写入失败");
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

        notes.add("· 通道：原生 Root UID " + Process.myUid() + " 直连系统服务");

        // Layer 1: 深度模式覆写 SIM MCC/MNC/PNN/SPN
        if (deepMode && mccMnc.length() >= 5 && mccMnc.length() <= 6) {
            totalLayers++;
            String nameArg = carrier.isEmpty() ? null : carrier;
            String l1Err = invokeCarrierTestOverride(subId, mccMnc, nameArg, nameArg);
            if (l1Err == null) {
                okLayers++;
                notes.add("✓ [深度层] SIM MCC/MNC & CarrierId 已掩埋为 " + mccMnc);
                sleepQuiet(320);
            } else {
                notes.add("! [深度层] MCC/MNC 覆写受限: " + l1Err);
            }
        }

        // Layer 2: 全维度 CarrierConfig 覆写
        totalLayers++;
        PersistableBundle pb = PrivRunner.buildStealthCarrierConfig(iso, carrier, shortName, mccMnc, currentNetOp);
        String l2Err = invokeCarrierConfigOverrideDirect(subId, pb, true, notes);
        if (l2Err == null) {
            coreOk = true;
            okLayers++;
            notes.add("✓ [配置层] CarrierConfig 全维度覆写 (" + pb.size() + " 项键) 已生效");
        } else {
            coreErr = l2Err;
            notes.add("✗ [配置层] CarrierConfig 覆写失败: " + l2Err);
        }

        // Layer 3: UiccPort 运营商显示品牌覆写
        if (!carrier.isEmpty()) {
            totalLayers++;
            String l3Err = invokeOperatorBrandOverride(subId, carrier);
            if (l3Err == null) {
                okLayers++;
                notes.add("✓ [品牌层] 运营商网络显示名已覆写为 " + carrier);
            } else {
                notes.add("· [品牌层] 未生效（系统不支持或跳过）: " + l3Err);
            }
        }

        // Layer 4: SubscriptionInfo DisplayName 同步覆写
        if (!carrier.isEmpty()) {
            totalLayers++;
            String l4Err = invokeSetSubDisplayName(subId, carrier);
            if (l4Err == null) {
                okLayers++;
                notes.add("✓ [卡槽层] Subscription 显示名已同步为 " + carrier);
            } else {
                notes.add("· [卡槽层] 显示名同步跳过: " + l4Err);
            }
        }

        boolean partial = coreOk && (okLayers < totalLayers);
        out.put("ok", coreOk);
        out.put("partial", partial);
        out.put("okLayers", okLayers);
        out.put("totalLayers", totalLayers);
        out.put("coreErr", coreErr == null ? "" : coreErr);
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
        String lastIso = req.optString("lastIso", "").trim();
        String lastCarrier = req.optString("lastCarrier", "").trim();
        String lastMccMnc = req.optString("lastMccMnc", "").trim();
        String beforeSimOp = req.optString("beforeSimOp", "").trim();
        String beforeSimIso = req.optString("beforeSimIso", "").trim();
        String beforeNetOp = req.optString("beforeNetOp", "").trim();
        String beforeNetIso = req.optString("beforeNetIso", "").trim();
        String beforeNetName = req.optString("beforeNetName", "").trim();
        String beforeOverrideCar = req.optString("beforeOverrideCar", "").trim();

        int phoneId = resolvePhoneId(subId, slotIndex);
        SubscriptionInfo subInfo = querySubscriptionInfoDirect(subId);
        String realImsi = SimOriginResolver.queryRealImsi(
                subId, SimInspector.getSystemServiceBinder("iphonesubinfo"), ROOT_CALLING_PACKAGES);
        SimAuditInfo beforeStub = new SimAuditInfo(
                slotIndex, subId, beforeSimIso, beforeSimOp, "", -1, "",
                beforeNetIso, beforeNetOp, beforeNetName, false,
                "", "", "", beforeOverrideCar, false, false, false
        );
        SimOriginResolver.ResetTarget target = SimOriginResolver.resolveForReset(
                origSimOp, origSimIso, origSimName, origDisplayName,
                lastIso, lastCarrier, lastMccMnc,
                subInfo, realImsi, beforeStub
        );

        JSONObject out = new JSONObject();
        List<String> notes = new ArrayList<>();
        int okLayers = 0;
        int totalLayers = 0;
        boolean coreOk = false;
        String coreErr = null;
        boolean neutralizedLegacyPersistent = false;

        notes.add("· 通道：原生 Root UID " + Process.myUid() + " 直连还原（" + target.sourceHint + "）");

        // 1. 先在当前（伪装态）CarrierId 下预清一次 CarrierConfig，防止伪装 CID 持久化 XML 残留
        invokeCarrierConfigOverrideDirect(subId, null, true, null);

        // 2. 清除 OperatorBrandOverride
        totalLayers++;
        String brandErr = invokeOperatorBrandOverride(subId, null);
        if (brandErr == null) {
            okLayers++;
            notes.add("✓ [品牌层] 运营商显示品牌覆盖已清除");
        } else {
            notes.add("· [品牌层] 品牌覆盖清除跳过: " + brandErr);
        }

        // 3. 恢复 Layer 1: SIM MCC/MNC & SPN 并轮询等待 CarrierResolver 切回真实 CarrierId
        if (SimOriginResolver.isValidPlmn(target.restoreOp)) {
            totalLayers++;
            String spnArg = target.restoreName.isEmpty() ? null : target.restoreName;
            String r1 = invokeCarrierTestOverride(subId, target.restoreOp, null, spnArg);
            if (r1 == null) {
                okLayers++;
                notes.add("✓ [深度层] SIM 底层编码 (MCC/MNC) 已恢复: " + target.restoreOp);
                for (int i = 0; i < 10; i++) {
                    String curOp = readSimOperatorForPhone(phoneId);
                    if (target.restoreOp.equals(curOp)) {
                        break;
                    }
                    sleepQuiet(80);
                }
                sleepQuiet(150);
            } else {
                notes.add("! [深度层] SIM 底层编码恢复受限: " + r1);
            }
        }

        // 4. 双步原值回写：先下发短时非持久化脉冲驱动 UiccProfile 将国家码/运营商名写回原值，再清空 CarrierConfig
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

        // 5. 最终清空 CarrierConfig（若 persistent=true 被拒则在 UID 0 清理该卡孤立 override XML）
        totalLayers++;
        boolean[] persistentCleared = new boolean[1];
        String ccErr = invokeCarrierConfigOverrideDirectWithFlag(subId, null, true, null, persistentCleared);
        if (ccErr == null) {
            coreOk = true;
            okLayers++;
            if (!persistentCleared[0] && target.iccid.length() >= 10) {
                int removedXml = cleanupOrphanedPersistentXml(target.iccid);
                if (removedXml > 0) {
                    notes.add("✓ [持久化清理] 已清理 " + removedXml + " 份孤立覆盖缓存文件");
                }
            }
            sleepQuiet(180);

            PersistableBundle midCfg = queryCarrierConfigDirect(subId);
            String midIso = midCfg != null ? nonNull(midCfg.getString("sim_country_iso_override_string")) : "";
            String midCar = (midCfg != null && midCfg.getBoolean("carrier_name_override_bool", false))
                    ? nonNull(midCfg.getString("carrier_name_string")) : "";
            boolean legacyPersistentStuck =
                    (!midIso.isEmpty() && !midIso.equalsIgnoreCase(target.restoreIso))
                            || (!midCar.isEmpty()
                            && !target.restoreName.isEmpty()
                            && !midCar.equalsIgnoreCase(target.restoreName));
            if (legacyPersistentStuck) {
                PersistableBundle neutralize = SimOriginResolver.buildNeutralizePersistentConfig(
                        target.restoreIso, target.restoreName);
                String nErr = invokeCarrierConfigOverrideDirect(subId, neutralize, false, null);
                if (nErr == null) {
                    neutralizedLegacyPersistent = true;
                    notes.add("✓ [配置层] 检测到系统残留旧版持久化覆写，已通过运行时对冲还原");
                } else {
                    notes.add("! [配置层] 存在旧版持久化覆写无法清除: " + nErr);
                }
            } else {
                notes.add("✓ [配置层] CarrierConfig 覆盖已彻底清空" + (pulseSent ? "（含国家码实时回写）" : ""));
                if (!isXiaomiHyperOrMiui()) {
                    invokeUpdateConfigForPhoneId(phoneId, "LOADED");
                }
            }
        } else {
            coreErr = ccErr;
            notes.add("✗ [配置层] CarrierConfig 清空失败: " + ccErr);
        }

        // 6. 恢复 Subscription DisplayName（无备份时传 "" 自动重置为真实运营商名）
        totalLayers++;
        String dispErr = invokeSetSubDisplayName(subId, target.restoreDisplayName);
        if (dispErr == null) {
            okLayers++;
            notes.add(target.restoreDisplayName.isEmpty()
                    ? "✓ [卡槽层] SIM 卡显示名已重置为系统默认"
                    : ("✓ [卡槽层] SIM 卡显示名已恢复: " + target.restoreDisplayName));
        } else {
            notes.add("· [卡槽层] SIM 卡显示名恢复跳过: " + dispErr);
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
        return invokeCarrierConfigOverrideDirectWithFlag(subId, pb, allowPersistent, notes, null);
    }

    private static String invokeCarrierConfigOverrideDirectWithFlag(
            int subId, PersistableBundle pb, boolean allowPersistent, List<String> notes, boolean[] persistentSucceededOut
    ) {
        try {
            IBinder raw = SimInspector.getCarrierConfigBinder();
            if (raw == null) return "carrier_config 服务不可用";
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (loader == null) return "ICarrierConfigLoader 接口为空";

            // 优先匹配 3 参数版本 (Android 10 - 17)
            try {
                Method m3 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class, boolean.class);
                Throwable persistCause = null;
                if (allowPersistent) {
                    try {
                        m3.invoke(loader, subId, pb, true);
                        if (persistentSucceededOut != null && persistentSucceededOut.length > 0) {
                            persistentSucceededOut[0] = true;
                        }
                        if (pb != null && notes != null) notes.add("· 模式：Root 持久化覆写 (重启保留)");
                        return null;
                    } catch (InvocationTargetException ite) {
                        persistCause = ite.getCause() != null ? ite.getCause() : ite;
                    }
                }
                try {
                    m3.invoke(loader, subId, pb, false);
                    if (pb != null && notes != null) {
                        notes.add("· 模式：运行时覆写（Android " + Build.VERSION.RELEASE + " 系统策略限制，已由 Root 开机自动恢复引擎接管）");
                    }
                    return null;
                } catch (InvocationTargetException ite2) {
                    Throwable c2 = ite2.getCause() != null ? ite2.getCause() : ite2;
                    return persistCause != null
                            ? (simplifyErr(c2) + " (persistent err: " + simplifyErr(persistCause) + ")")
                            : simplifyErr(c2);
                }
            } catch (NoSuchMethodException ignored) {
                // 向下兼容 Android 8 - 9 的 2 参数 overrideConfig(int, PersistableBundle)
                Method m2 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class);
                try {
                    m2.invoke(loader, subId, pb);
                    if (persistentSucceededOut != null && persistentSucceededOut.length > 0) {
                        persistentSucceededOut[0] = true;
                    }
                    if (pb != null && notes != null) notes.add("· 模式：兼容覆写 (API " + Build.VERSION.SDK_INT + ")");
                    return null;
                } catch (InvocationTargetException ite) {
                    return simplifyErr(ite.getCause() != null ? ite.getCause() : ite);
                }
            }
        } catch (Throwable t) {
            return simplifyErr(t);
        }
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
        String hyper = com.github.nrfr.pro.core.DeviceEnvDetector.getProp("ro.mi.os.version.name");
        String miui = com.github.nrfr.pro.core.DeviceEnvDetector.getProp("ro.miui.ui.version.name");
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

    private static int cleanupOrphanedPersistentXml(String iccid) {
        if (iccid == null || iccid.length() < 10) return 0;
        int deleted = 0;
        String[] dirs = {
                "/data/user_de/0/com.android.phone/files",
                "/data/data/com.android.phone/files"
        };
        for (String d : dirs) {
            try {
                File dir = new File(d);
                File[] files = dir.listFiles();
                if (files == null) continue;
                for (File f : files) {
                    String name = f.getName();
                    if (name.startsWith("carrierconfig-")
                            && name.contains("-override-")
                            && name.contains(iccid)
                            && name.endsWith(".xml")) {
                        if (f.delete()) deleted++;
                    }
                }
            } catch (Throwable ignored) {}
        }
        return deleted;
    }

    private static String invokeCarrierTestOverride(int subId, String mccMnc, String pnn, String spn) {
        try {
            IBinder raw = SimInspector.getSystemServiceBinder("phone");
            if (raw == null) return "phone 服务未找到";
            Class<?> stub = Class.forName("com.android.internal.telephony.ITelephony$Stub");
            Object phone = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (phone == null) return "ITelephony 接口为空";
            Method m = phone.getClass().getMethod(
                    "setCarrierTestOverride",
                    int.class,
                    String.class, String.class, String.class, String.class,
                    String.class, String.class, String.class, String.class, String.class);
            m.invoke(phone, subId, mccMnc, null, null, null, null, pnn, spn, null, null);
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
            if (raw == null) return "phone 服务未找到";
            Class<?> stub = Class.forName("com.android.internal.telephony.ITelephony$Stub");
            Object phone = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (phone == null) return "ITelephony 接口为空";
            Method m = phone.getClass().getMethod("setOperatorBrandOverride", int.class, String.class);
            Object ret = m.invoke(phone, subId, brand);
            if (ret instanceof Boolean && !((Boolean) ret)) {
                return "返回 false（设备未支持该卡槽品牌覆写）";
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
            if (raw == null) return "isub 服务未找到";
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (isub == null) return "ISub 接口为空";
            Method m = isub.getClass().getMethod("setDisplayNameUsingSrc", String.class, int.class, int.class);
            m.invoke(isub, displayName, subId, 2);
            return null;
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
        if (t == null) return "未知错误";
        String m = t.getMessage();
        return (m != null && !m.isEmpty()) ? (t.getClass().getSimpleName() + ": " + m) : t.getClass().getSimpleName();
    }
}
