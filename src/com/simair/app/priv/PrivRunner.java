package com.simair.app.priv;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.Process;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import com.simair.app.core.LogStore;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.core.SimInspector;
import com.simair.app.core.SimOriginResolver;
import com.simair.app.i18n.L;
import com.simair.app.model.SimAuditInfo;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * Four-layer coordinated SIM deep-apply, dual-SIM batch auto-restore and
 * precise restore engine (runs in the delegated shell-permission context).
 */
public final class PrivRunner {
    public static final int ACTION_SET = 0;
    public static final int ACTION_RESET = 1;
    public static final int ACTION_BATCH_SET = 2;

    private static final String[] CN_PLMNS = {
        "46000", "46001", "46002", "46003", "46004",
            "46005", "46006", "46007", "46008", "46009",
            "46011", "46015", "46020"
    };

    private static final class SingleApplyOutcome {
        boolean coreOk;
        int okLayers;
        int totalLayers;
        String coreErr;
        String brandOverrideErr = "";
        SimAuditInfo before;
        SimAuditInfo after;
        final List<String> notes = new ArrayList<>();
    }

    private PrivRunner() {}

    public static Bundle run(Context context, Bundle args) {
        long startMs = System.currentTimeMillis();
        L.init(context);
        LogStore.init(context);
        bypassHiddenApi();
        waitForShizuku();

        Bundle out = new Bundle();
        int action = intArg(args, "action", ACTION_SET);

        Object am = null;
        boolean delegated = false;
        try {
            am = PrivClient.activityManager();
            Method startDelegate = am.getClass().getMethod("startDelegateShellPermissionIdentity", int.class, String[].class);
            startDelegate.invoke(am, Process.myUid(), null);
            delegated = true;

            if (action == ACTION_BATCH_SET) {
                return runBatchSet(context, args, startMs);
            }

            int subId = intArg(args, "subId", -1);
            int slotIndex = intArg(args, "slotIndex", 0);
            String iso = strArg(args, "iso").toLowerCase(Locale.ROOT);
            String carrier = strArg(args, "carrier");
            String shortName = strArg(args, "shortName");
            if (shortName.isEmpty()) shortName = carrier;
            String mccMnc = strArg(args, "mccMnc");
            boolean deepMode = boolArg(args, "deepMode", true);
            String origSimOp = strArg(args, "origSimOp");
            String origSimIso = strArg(args, "origSimIso");
            String origSimName = strArg(args, "origSimName");
            String origDisplayName = strArg(args, "origDisplayName");
            String origSubCarrier = strArg(args, "origSubCarrier");
            String origNetName = strArg(args, "origNetName");
            String origCarrierIdName = strArg(args, "origCarrierIdName");
            String lastIso = strArg(args, "lastIso");
            String lastCarrier = strArg(args, "lastCarrier");
            String lastMccMnc = strArg(args, "lastMccMnc");

            LogStore.info(L.f("==== SIM Air run started action=%1$s sub=%2$d slot=%3$d iso=%4$s carrier=%5$s mccMnc=%6$s deep=%7$s ====",
                    "==== SIM Air بدء التنفيذ action=%1$s sub=%2$d slot=%3$d iso=%4$s carrier=%5$s mccMnc=%6$s deep=%7$s ====",
                    action == ACTION_RESET ? "RESET" : "SET", subId, slotIndex, iso, carrier, mccMnc, deepMode));

            if (action == ACTION_RESET) {
                return runSingleReset(context, subId, slotIndex,
                        origSimOp, origSimIso, origSimName, origDisplayName,
                        origSubCarrier, origNetName, origCarrierIdName,
                        lastIso, lastCarrier, lastMccMnc, startMs);
            } else {
                SingleApplyOutcome outcome = applyOneSim(context, subId, slotIndex, iso, carrier, shortName, mccMnc, deepMode);
                boolean overallOk = outcome.coreOk;
                boolean partial = overallOk && (outcome.okLayers < outcome.totalLayers);
                long elapsed = System.currentTimeMillis() - startMs;
                boolean netUnchanged = com.simair.app.model.StealthResult.isNetworkNameUnchanged(
                        carrier, shortName, outcome.before.networkOperatorName, outcome.after.networkOperatorName);

                String report = buildSingleReport(subId, outcome.notes, outcome.before, outcome.after);
                out.putBoolean("ok", overallOk);
                out.putBoolean("partial", partial);
                out.putInt("okLayers", outcome.okLayers);
                out.putInt("totalLayers", outcome.totalLayers);
                out.putInt("afterScore", outcome.after.getSimStealthScore());
                out.putLong("elapsedMs", elapsed);
                out.putBoolean("networkNameUnchanged", netUnchanged);
                out.putString("beforeNetName", outcome.before.networkOperatorName);
                out.putString("afterNetName", outcome.after.networkOperatorName);
                out.putString("brandOverrideErr", outcome.brandOverrideErr);
                out.putString("msg", overallOk
                        ? L.f("Completed %1$d/%2$d layers · SIM stealth score %3$d/6",
                        "اكتملت %1$d/%2$d طبقة · درجة إخفاء الشريحة %3$d/6",
                        outcome.okLayers, outcome.totalLayers, outcome.after.getSimStealthScore())
                        : (outcome.coreErr != null ? outcome.coreErr : L.t("Unknown error", "خطأ غير معروف")));
                out.putString("detail", report);

                if (overallOk) {
                    LogStore.ok(L.f("==== SIM Air run succeeded (%1$d/%2$d layers, %3$dms, score=%4$d/6) ====",
                            "==== SIM Air نجح التنفيذ (%1$d/%2$d طبقة، %3$dms، الدرجة=%4$d/6) ====",
                            outcome.okLayers, outcome.totalLayers, elapsed, outcome.after.getSimStealthScore()));
                } else {
                    LogStore.err(L.f("==== SIM Air run failed (%1$dms): %2$s ====",
                            "==== SIM Air فشل التنفيذ (%1$dms): %2$s ====", elapsed, outcome.coreErr), null);
                }
                return out;
            }

        } catch (Throwable t) {
            LogStore.err(L.t("Privileged run error", "حدث خطأ في التنفيذ ذي الصلاحيات"), t);
            out.putBoolean("ok", false);
            out.putString("msg", simplifyErr(t));
            out.putString("detail", L.f("Exception type: %1$s\nCause: %2$s",
                    "نوع الاستثناء: %1$s\nالسبب: %2$s", t.getClass().getName(), t.getMessage()));
            out.putLong("elapsedMs", System.currentTimeMillis() - startMs);
            return out;
        } finally {
            if (delegated && am != null) {
                try {
                    am.getClass().getMethod("stopDelegateShellPermissionIdentity").invoke(am);
                } catch (Throwable ignored) {}
            }
        }
    }

    private static Bundle runBatchSet(Context context, Bundle args, long startMs) {
        Bundle out = new Bundle();
        int count = intArg(args, "count", 0);
        String trigger = strArg(args, "trigger");
        LogStore.info(L.f("==== SIM Air auto-restore batch started trigger=%1$s count=%2$d ====",
                "==== SIM Air بدء دفعة الاستعادة التلقائية trigger=%1$s count=%2$d ====", trigger, count));

        int okSims = 0;
        int partialSims = 0;
        int minScore = 6;
        StringBuilder summarySb = new StringBuilder();
        StringBuilder detailSb = new StringBuilder();
        String firstErr = null;

        for (int i = 0; i < count; i++) {
            int subId = intArg(args, "subId_" + i, -1);
            int slotIndex = intArg(args, "slotIndex_" + i, i);
            String iso = strArg(args, "iso_" + i).toLowerCase(Locale.ROOT);
            String carrier = strArg(args, "carrier_" + i);
            String shortName = strArg(args, "shortName_" + i);
            if (shortName.isEmpty()) shortName = carrier;
            String mccMnc = strArg(args, "mccMnc_" + i);
            boolean deepMode = boolArg(args, "deepMode_" + i, true);
            if (subId <= 0 || iso.length() != 2) continue;

            SingleApplyOutcome outcome = applyOneSim(context, subId, slotIndex, iso, carrier, shortName, mccMnc, deepMode);
            int score = outcome.after.getSimStealthScore();
            if (score < minScore) minScore = score;

            String simTag = "SIM" + (slotIndex + 1) + " " + iso.toUpperCase(Locale.ROOT)
                    + (carrier.isEmpty() ? "" : ("·" + carrier)) + "(" + score + "/6)";
            if (summarySb.length() > 0) summarySb.append(" / ");
            summarySb.append(simTag);

            if (detailSb.length() > 0) detailSb.append("\n\n");
            detailSb.append(L.f("[SIM %1$d · sub=%2$d]\n", "[الشريحة %1$d · sub=%2$d]\n",
                            slotIndex + 1, subId))
                    .append(buildSingleReport(subId, outcome.notes, outcome.before, outcome.after));

            if (outcome.coreOk) {
                okSims++;
                if (outcome.okLayers < outcome.totalLayers) partialSims++;
            } else if (firstErr == null) {
                firstErr = outcome.coreErr;
            }
        }

        long elapsed = System.currentTimeMillis() - startMs;
        boolean overallOk = count > 0 && okSims == count;
        boolean partial = (okSims > 0 && okSims < count) || (overallOk && partialSims > 0);
        out.putBoolean("ok", okSims > 0);
        out.putBoolean("partial", partial);
        out.putInt("okCount", okSims);
        out.putInt("totalCount", count);
        out.putInt("afterScore", count > 0 ? minScore : 0);
        out.putLong("elapsedMs", elapsed);
        out.putString("msg", okSims > 0
                ? summarySb.toString()
                : (firstErr != null ? firstErr : L.t("No SIM was restored", "لم تتم استعادة أي شريحة")));
        out.putString("detail", detailSb.toString().trim());

        if (okSims > 0) {
            LogStore.ok(L.f("==== SIM Air auto-restore complete (%1$d/%2$d SIMs, %3$dms): %4$s ====",
                    "==== SIM Air اكتملت الاستعادة التلقائية (%1$d/%2$d شريحة، %3$dms): %4$s ====",
                    okSims, count, elapsed, summarySb.toString()));
        } else {
            LogStore.err(L.f("==== SIM Air auto-restore failed (%1$dms): %2$s ====",
                    "==== SIM Air فشلت الاستعادة التلقائية (%1$dms): %2$s ====", elapsed, firstErr), null);
        }
        return out;
    }

    private static SingleApplyOutcome applyOneSim(
            Context context, int subId, int slotIndex,
            String iso, String carrier, String shortName, String mccMnc, boolean deepMode
    ) {
        SingleApplyOutcome r = new SingleApplyOutcome();
        int phoneId = resolvePhoneId(subId, slotIndex);
        r.before = SimInspector.inspectSim(context, slotIndex, subId);
        LogStore.audit("BEFORE " + r.before.toAuditLine());
        if (r.before.simCountryIso.isEmpty() && r.before.simOperator.isEmpty()) {
            String simSt = SimInspector.getSimStateLabel(context, slotIndex);
            String pIso = SimInspector.readTelephonyProp(phoneId, slotIndex, "gsm.sim.operator.iso-country");
            String pOp = SimInspector.readTelephonyProp(phoneId, slotIndex, "gsm.sim.operator.numeric");
            LogStore.warn(L.f("SIM diagnostics slot=%1$d phoneId=%2$d sub=%3$d state=%4$s propIso=%5$s propOp=%6$s",
                    "تشخيص الشريحة slot=%1$d phoneId=%2$d sub=%3$d state=%4$s propIso=%5$s propOp=%6$s",
                    slotIndex, phoneId, subId, simSt, fmtVal(pIso), fmtVal(pOp)));
        }

        // Layer 1: deep mode overrides SIM MCC/MNC/PNN/SPN -> rewrites getSimOperator() & CarrierId
        if (deepMode && mccMnc.length() >= 5 && mccMnc.length() <= 6) {
            r.totalLayers++;
            String nameArg = carrier.isEmpty() ? null : carrier;
            String l1Err = invokeCarrierTestOverride(subId, mccMnc, nameArg, nameArg);
            if (l1Err == null) {
                r.okLayers++;
                r.notes.add(L.f("✓ [Deep layer] SIM MCC/MNC & CarrierId applied as %1$s",
                        "✓ [الطبقة العميقة] طُبّق MCC/MNC ومعرّف المشغّل للشريحة بصيغة %1$s", mccMnc));
                LogStore.ok("Layer1(CarrierTestOverride) -> mccmnc=" + mccMnc + " spn=" + carrier);
                // Wait for CarrierResolver to finish its matching broadcast so it does not
                // wipe the CarrierConfig written next
                sleepQuiet(320);
            } else {
                r.notes.add(L.f("! [Deep layer] MCC/MNC override limited: %1$s",
                        "! [الطبقة العميقة] تجاوز MCC/MNC محدود: %1$s", l1Err));
                LogStore.warn("Layer1(CarrierTestOverride) rejected: " + l1Err);
            }
        }

        // Layer 2: full-dimension CarrierConfig override (ISO + SPN + PNN + OPL + SPDI + EHPLMN + anti-roaming)
        // Android 15/16/17 (API 35+, incl. HyperOS 2/3/4) uses a single runtime
        // override (persistent=false) directly. Never stack overrideConfig repeatedly
        // within one apply or force updateConfigForPhoneId("LOADED"), to avoid
        // triggering Telephony/baseband reload faults and watchdog shutdowns on
        // HyperOS 3 / newer ROMs.
        r.totalLayers++;
        PersistableBundle pb = buildStealthCarrierConfig(iso, carrier, shortName, mccMnc, r.before.networkOperator);
        boolean allowPersistent = Build.VERSION.SDK_INT < 35;
        String l2Err = invokeCarrierConfigOverride(context, subId, pb, allowPersistent, r.notes);
        if (l2Err == null) {
            r.coreOk = true;
            r.okLayers++;
            r.notes.add(L.f("✓ [Configuration layer] Full CarrierConfig override (%1$d keys) sent",
                    "✓ [طبقة الإعدادات] أُرسل تجاوز CarrierConfig الكامل (%1$d مفتاحاً)", pb.size()));
            LogStore.ok("Layer2(CarrierConfig) OK keys=" + pb.size() + " persistentAllowed=" + allowPersistent);
        } else {
            r.coreErr = l2Err;
            r.notes.add(L.f("✗ [Configuration layer] CarrierConfig override failed: %1$s",
                    "✗ [طبقة الإعدادات] فشل تجاوز CarrierConfig: %1$s", l2Err));
            LogStore.err("Layer2(CarrierConfig) failed: " + l2Err, null);
        }

        // Layer 3: UiccPort carrier display-brand override (removes home-network
        // brand residue broadcast by local base stations)
        if (!carrier.isEmpty()) {
            r.totalLayers++;
            String l3Err = invokeOperatorBrandOverride(subId, carrier);
            if (l3Err == null) {
                r.okLayers++;
                r.notes.add(L.f("✓ [Brand layer] Carrier network display name overridden to %1$s",
                        "✓ [طبقة العلامة] تم تجاوز اسم عرض شبكة المشغّل إلى %1$s", carrier));
                LogStore.ok("Layer3(BrandOverride) -> " + carrier);
            } else {
                r.brandOverrideErr = l3Err;
                r.notes.add(L.f("· [Brand layer] Not applied (unsupported by the system or skipped): %1$s",
                        "· [طبقة العلامة] لم يُطبّق (غير مدعوم من النظام أو تم تخطيه): %1$s", l3Err));
                LogStore.warn("Layer3(BrandOverride): " + l3Err);
            }
        }

        // Layer 4: SubscriptionInfo display-name sync override (removes the
        // original carrier slot name)
        if (!carrier.isEmpty()) {
            r.totalLayers++;
            String l4Err = invokeSetSubDisplayName(subId, carrier);
            if (l4Err == null) {
                r.okLayers++;
                r.notes.add(L.f("✓ [Slot layer] Subscription display name synced to %1$s",
                        "✓ [طبقة الفتحة] تمت مزامنة اسم عرض الاشتراك إلى %1$s", carrier));
                LogStore.ok("Layer4(SubDisplayName) -> " + carrier);
            } else {
                r.notes.add(L.f("· [Slot layer] Display-name sync skipped: %1$s",
                        "· [طبقة الفتحة] تم تخطي مزامنة اسم العرض: %1$s", l4Err));
                LogStore.warn("Layer4(SubDisplayName): " + l4Err);
            }
        }

        r.after = waitForRefresh(context, slotIndex, subId, ACTION_SET, iso, mccMnc, deepMode);
        if (r.coreOk && iso.length() == 2 && !iso.equalsIgnoreCase(r.after.simCountryIso)) {
            String simSt = SimInspector.getSimStateLabel(context, slotIndex);
            if (!"READY".equalsIgnoreCase(simSt) && !"LOADED".equalsIgnoreCase(simSt)) {
                r.notes.add(L.f("! [Status] SIM state is %1$s (not fully loaded yet); it will complete automatically once the SIM is ready or after toggling airplane mode",
                        "! [الحالة] حالة الشريحة هي %1$s (لم تُحمّل بالكامل بعد)؛ ستكتمل تلقائياً عند جاهزية الشريحة أو بعد تبديل وضع الطيران", simSt));
            } else if (!iso.equalsIgnoreCase(r.after.overrideIso)) {
                r.notes.add(L.t("! [System block] The system did not read back the target country code (HyperOS 3 / some Android 16+ ROMs may block shell-layer overrides; make sure USB debugging (Security settings) is on, or switch to Native Root mode)",
                        "! [حظر النظام] لم يقرأ النظام رمز الدولة المستهدف (قد يحظر HyperOS 3 / بعض أنظمة Android 16+ تجاوزات طبقة Shell؛ تأكد من تفعيل تصحيح USB (إعدادات الأمان) أو بدّل إلى وضع Root الأصلي)"));
            } else {
                r.notes.add(L.f("· [Applied] CarrierConfig written (%1$s); if it does not refresh immediately, toggle airplane mode for 3 seconds",
                        "· [تم التطبيق] كُتب CarrierConfig ‏(%1$s)؛ إذا لم يتحدّث فوراً، فعّل وضع الطيران 3 ثوانٍ ثم عطّله", r.after.overrideIso));
            }
        }
        LogStore.audit("AFTER  " + r.after.toAuditLine());
        return r;
    }

    private static Bundle runSingleReset(
            Context context, int subId, int slotIndex,
            String origSimOp, String origSimIso, String origSimName, String origDisplayName,
            String origSubCarrier, String origNetName, String origCarrierIdName,
            String lastIso, String lastCarrier, String lastMccMnc, long startMs
    ) {
        Bundle out = new Bundle();
        SimAuditInfo before = SimInspector.inspectSim(context, slotIndex, subId);
        LogStore.audit("BEFORE " + before.toAuditLine());

        int phoneId = resolvePhoneId(subId, slotIndex);
        SubscriptionInfo subInfo = querySubscriptionInfoDelegated(context, subId);
        String realImsi = queryRealImsiDelegated(context, subId);
        SimOriginResolver.ResetTarget target = SimOriginResolver.resolveForReset(
                origSimOp, origSimIso, origSimName, origDisplayName,
                origSubCarrier, origNetName, origCarrierIdName,
                lastIso, lastCarrier, lastMccMnc,
                subInfo, realImsi, before
        );
        LogStore.info(L.f("Resolved original restore target sub=%1$d phoneId=%2$d -> %3$s name=%4$s pnn=%5$s disp=%6$s",
                "تم تحديد هدف الاستعادة الأصلي sub=%1$d phoneId=%2$d -> %3$s name=%4$s pnn=%5$s disp=%6$s",
                subId, phoneId, target.sourceHint, fmtVal(target.restoreName),
                fmtVal(target.restorePnnName), fmtVal(target.restoreDisplayName)));

        List<String> stepNotes = new ArrayList<>();
        int okLayers = 0;
        int totalLayers = 0;
        boolean coreCarrierConfigOk = false;
        String coreErr = null;
        boolean neutralizedLegacyPersistent = false;

        // 1. Pre-clear CarrierConfig once under the current (applied) CarrierId, so
        // no persistent XML named after the applied CID is left behind
        boolean allowPersistentClear = Build.VERSION.SDK_INT < 35 || !isXiaomiHyperOrMiui();
        String preClearErr = invokeCarrierConfigOverride(context, subId, null, allowPersistentClear, null);
        if (preClearErr == null) {
            LogStore.info("Phase1(Pre-clear spoofed-CID CarrierConfig) OK");
        } else {
            LogStore.warn("Phase1(Pre-clear CarrierConfig): " + preClearErr);
        }

        // 2. Clear OperatorBrandOverride (clearing the com.android.phone persistent
        // brand key first)
        totalLayers++;
        String brandErr = invokeOperatorBrandOverride(subId, null);
        if (brandErr == null) {
            okLayers++;
            stepNotes.add(L.t("✓ [Brand layer] Carrier display-brand override cleared",
                    "✓ [طبقة العلامة] تمت إزالة تجاوز علامة عرض المشغّل"));
            LogStore.ok("Layer3(Reset BrandOverride) OK");
        } else {
            stepNotes.add(L.f("· [Brand layer] Brand-override clear skipped: %1$s",
                    "· [طبقة العلامة] تم تخطي إزالة تجاوز العلامة: %1$s", brandErr));
            LogStore.warn("Layer3(Reset BrandOverride): " + brandErr);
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
                stepNotes.add(L.f("✓ [Deep layer] SIM code (MCC/MNC) and original name restored: %1$s%2$s",
                        "✓ [الطبقة العميقة] تمت استعادة رمز الشريحة (MCC/MNC) والاسم الأصلي: %1$s%2$s",
                        target.restoreOp, spnArg != null ? (" · " + spnArg) : ""));
                LogStore.ok("Layer1(Reset CarrierTestOverride) -> " + target.restoreOp
                        + " pnn=" + fmtVal(pnnArg) + " spn=" + fmtVal(spnArg));
                for (int i = 0; i < 10; i++) {
                    SimAuditInfo opProbe = SimInspector.inspectSimBasic(context, slotIndex, subId);
                    if (target.restoreOp.equals(opProbe.simOperator)) {
                        break;
                    }
                    sleepQuiet(80);
                }
                sleepQuiet(150);
            } else {
                stepNotes.add(L.f("! [Deep layer] SIM code restore limited: %1$s",
                        "! [الطبقة العميقة] استعادة رمز الشريحة محدودة: %1$s", r1));
                LogStore.warn("Layer1(Reset CarrierTestOverride) skipped: " + r1);
            }
        }

        // 4. Two-step original-value write-back: first send a short non-persistent
        // pulse so UiccProfile writes back gsm.sim.operator.iso-country / alpha,
        // then clear CarrierConfig (null). This fully fixes the AOSP 10-17 (incl.
        // HyperOS Android 15/16/17) defect where clearing does not restore the
        // country code
        PersistableBundle pulse = SimOriginResolver.buildRestorePulseConfig(target.restoreIso, target.restoreName);
        boolean pulseSent = false;
        if (!pulse.isEmpty()) {
            String pulseErr = invokeCarrierConfigOverride(context, subId, pulse, false, null);
            if (pulseErr == null) {
                pulseSent = true;
                LogStore.info("Phase3A(ISO/Name write-back pulse) -> iso=" + target.restoreIso
                        + " name=" + fmtVal(target.restoreName));
                for (int i = 0; i < 10; i++) {
                    SimAuditInfo probe = SimInspector.inspectSimBasic(context, slotIndex, subId);
                    boolean isoHit = target.restoreIso.isEmpty()
                            || target.restoreIso.equalsIgnoreCase(probe.simCountryIso);
                    boolean nameHit = target.restoreName.isEmpty()
                            || target.restoreName.equalsIgnoreCase(probe.simOperatorName);
                    if (isoHit && nameHit) {
                        break;
                    }
                    sleepQuiet(80);
                }
                sleepQuiet(120);
            } else {
                LogStore.warn("Phase3A(ISO/Name write-back pulse) failed: " + pulseErr);
            }
        }

        // 5. Finally clear CarrierConfig completely + drain the async mHandler
        // synchronously + verify after reload, with two-stage neutralization
        totalLayers++;
        String ccErr = invokeCarrierConfigOverride(context, subId, null, allowPersistentClear, null);
        if (ccErr == null) {
            coreCarrierConfigOk = true;
            okLayers++;

            // 5A. Synchronously wait for CarrierConfigLoader.mHandler to drain the
            // Step 4 pulse, so a stale pulse read cannot hide a lingering persistent
            // override
            SimAuditInfo mid = waitForOverrideClearDrainDelegated(
                    context, slotIndex, subId, pulseSent, target.restoreIso, target.restoreName);

            // 5B. On non-Xiaomi devices, run the LOADED refresh before the final
            // verification; never reload blindly after verification, which could pull
            // back the old persistent configuration
            boolean preStuck = isAuditStuckOnReset(mid, target, before.overrideCarrier, lastCarrier, before.simOperatorName);
            if (!isXiaomiHyperOrMiui() && !preStuck) {
                invokeUpdateConfigForPhoneId(phoneId, "LOADED");
                sleepQuiet(380);
                mid = SimInspector.inspectSim(context, slotIndex, subId);
            }

            // 5C. Final verification: check for policy-protected mPersistentOverrideConfigs
            // that cannot be deleted (ISO / carrier name / PNN / PLMN)
            boolean legacyPersistentStuck = isAuditStuckOnReset(
                    mid, target, before.overrideCarrier, lastCarrier, before.simOperatorName);
            if (legacyPersistentStuck) {
                if (runTwoStageNeutralizeDelegated(
                        context, slotIndex, subId, target.restoreIso, target.restoreName,
                        before.overrideCarrier, lastCarrier, before.simOperatorName, stepNotes)) {
                    neutralizedLegacyPersistent = true;
                }
            } else {
                stepNotes.add(L.t("✓ [Configuration layer] CarrierConfig override fully cleared",
                        "✓ [طبقة الإعدادات] تم مسح تجاوز CarrierConfig بالكامل")
                        + (pulseSent ? L.t(" (including live country-code write-back)",
                        " (بما في ذلك إعادة كتابة رمز الدولة مباشرة)") : ""));
                LogStore.ok("Layer2(Reset CarrierConfig) OK");
            }
        } else {
            coreErr = ccErr;
            stepNotes.add(L.f("✗ [Configuration layer] CarrierConfig clear failed: %1$s",
                    "✗ [طبقة الإعدادات] فشل مسح CarrierConfig: %1$s", ccErr));
            LogStore.err("Layer2(Reset CarrierConfig) failed: " + ccErr, null);
        }

        // 6. Restore Layer 4: Subscription display name (with no backup, passing
        // an empty string makes the system fall back to the real carrier name)
        totalLayers++;
        String dispErr = invokeSetSubDisplayName(subId, target.restoreDisplayName);
        if (dispErr == null) {
            okLayers++;
            stepNotes.add(target.restoreDisplayName.isEmpty()
                    ? L.t("✓ [Slot layer] SIM display name reset to the system default",
                    "✓ [طبقة الفتحة] أُعيد اسم عرض الشريحة إلى افتراضي النظام")
                    : L.f("✓ [Slot layer] SIM display name restored: %1$s",
                    "✓ [طبقة الفتحة] تمت استعادة اسم عرض الشريحة: %1$s", target.restoreDisplayName));
            LogStore.ok("Layer4(Reset DisplayName) -> " + fmtVal(target.restoreDisplayName));
        } else {
            stepNotes.add(L.f("· [Slot layer] SIM display-name restore skipped: %1$s",
                    "· [طبقة الفتحة] تم تخطي استعادة اسم عرض الشريحة: %1$s", dispErr));
            LogStore.warn("Layer4(Reset DisplayName): " + dispErr);
        }

        SimAuditInfo after = waitForRefresh(
                context, slotIndex, subId, ACTION_RESET,
                target.restoreIso, target.restoreOp,
                SimOriginResolver.isValidPlmn(target.restoreOp)
        );
        LogStore.audit("AFTER  " + after.toAuditLine());

        boolean isoVerified = target.restoreIso.isEmpty()
                || target.restoreIso.equalsIgnoreCase(after.simCountryIso);
        boolean opVerified = target.restoreOp.isEmpty()
                || target.restoreOp.equals(after.simOperator);

        if (isoVerified && !target.restoreIso.isEmpty()) {
            stepNotes.add(L.f("✓ [Country code check] SIM country code confirmed restored to %1$s",
                    "✓ [التحقق من رمز الدولة] تم التأكد من استعادة رمز دولة الشريحة إلى %1$s",
                    after.simCountryIso.toUpperCase(Locale.ROOT)));
        } else if (!isoVerified) {
            stepNotes.add(L.f("! [Country code check] Current country code is still %1$s (expected %2$s). "
                    + "Toggle airplane mode for 3 seconds or restart the phone to force a baseband cache refresh",
                    "! [التحقق من رمز الدولة] رمز الدولة الحالي ما يزال %1$s (المتوقع %2$s). "
                    + "فعّل وضع الطيران 3 ثوانٍ ثم عطّله أو أعد تشغيل الهاتف لفرض تحديث ذاكرة النطاق الأساسي",
                    fmtVal(after.simCountryIso), target.restoreIso.toUpperCase(Locale.ROOT)));
        }
        if (!opVerified) {
            stepNotes.add(L.f("! [Code check] Current SIM code is still %1$s (expected %2$s)",
                    "! [التحقق من الرمز] رمز الشريحة الحالي ما يزال %1$s (المتوقع %2$s)",
                    fmtVal(after.simOperator), target.restoreOp));
        }

        if (coreCarrierConfigOk && isoVerified && opVerified && !after.hasOverride()) {
            OriginBackupStore.saveVerifiedOrigin(
                    context, subId,
                    after.simOperator, after.simCountryIso,
                    after.simOperatorName, after.subDisplayName);
        } else if (coreCarrierConfigOk && isoVerified && !after.hasOverride()) {
            OriginBackupStore.backupIfAbsent(context, after);
        }

        boolean ovStillForeign = !after.overrideIso.isEmpty()
                && !target.restoreIso.isEmpty()
                && !after.overrideIso.equalsIgnoreCase(target.restoreIso);
        boolean overallOk = coreCarrierConfigOk;
        boolean partial = overallOk && (!isoVerified || !opVerified || ovStillForeign);
        long elapsed = System.currentTimeMillis() - startMs;

        String summaryMsg;
        if (!overallOk) {
            summaryMsg = coreErr != null ? coreErr : L.t("Unknown error", "خطأ غير معروف");
        } else if (!isoVerified) {
            summaryMsg = L.f("Override cleared, but the country code is still %1$s (toggle airplane mode for 3 seconds)",
                    "تم مسح التجاوز، لكن رمز الدولة ما يزال %1$s (فعّل وضع الطيران 3 ثوانٍ ثم عطّله)",
                    fmtVal(after.simCountryIso).toUpperCase(Locale.ROOT));
        } else {
            summaryMsg = L.f("Country code restored to %1$s · completed %2$d/%3$d layers%4$s",
                    "تمت استعادة رمز الدولة إلى %1$s · اكتملت %2$d/%3$d طبقة%4$s",
                    fmtVal(after.simCountryIso).toUpperCase(Locale.ROOT), okLayers, totalLayers,
                    neutralizedLegacyPersistent ? L.t(" (system residue neutralized)", " (تم تحييد بقايا النظام)") : "");
        }

        out.putBoolean("ok", overallOk);
        out.putBoolean("partial", partial);
        out.putInt("okLayers", okLayers);
        out.putInt("totalLayers", totalLayers);
        out.putInt("afterScore", after.getSimStealthScore());
        out.putLong("elapsedMs", elapsed);
        out.putString("msg", summaryMsg);
        out.putString("detail", buildSingleReport(subId, stepNotes, before, after));

        if (overallOk && isoVerified && opVerified && !ovStillForeign) {
            LogStore.ok(L.f("==== SIM Air restore succeeded (%1$d/%2$d layers, iso=%3$s, %4$dms) ====",
                    "==== SIM Air نجحت الاستعادة (%1$d/%2$d طبقة، iso=%3$s، %4$dms) ====",
                    okLayers, totalLayers, after.simCountryIso, elapsed));
        } else if (overallOk) {
            LogStore.warn(L.f("==== SIM Air restore partially applied (iso=%1$s != %2$s, ovIso=%3$s, %4$dms) ====",
                    "==== SIM Air طُبّقت الاستعادة جزئياً (iso=%1$s != %2$s، ovIso=%3$s، %4$dms) ====",
                    after.simCountryIso, target.restoreIso, after.overrideIso, elapsed));
        } else {
            LogStore.err(L.f("==== SIM Air restore failed (%1$dms): %2$s ====",
                    "==== SIM Air فشلت الاستعادة (%1$dms): %2$s ====", elapsed, coreErr), null);
        }
        return out;
    }

    public static String buildSingleReport(int subId, List<String> stepNotes, SimAuditInfo before, SimAuditInfo after) {
        return buildSingleReport(subId, stepNotes, before, after, false);
    }

    public static String buildSingleReport(int subId, List<String> stepNotes, SimAuditInfo before, SimAuditInfo after, boolean rootMode) {
        StringBuilder report = new StringBuilder();
        for (String note : stepNotes) {
            report.append(note).append('\n');
        }
        report.append(L.f("\n-- Before/after comparison (sub=%1$d) --\n",
                "\n-- مقارنة قبل/بعد (sub=%1$d) --\n", subId));
        report.append(L.t("SIM country code: ", "رمز دولة الشريحة: ")).append(fmtVal(before.simCountryIso)).append(" → ").append(fmtVal(after.simCountryIso)).append('\n');
        report.append(L.t("SIM code:         ", "رمز الشريحة:      ")).append(fmtVal(before.simOperator)).append(" → ").append(fmtVal(after.simOperator)).append('\n');
        report.append(L.t("SIM name:         ", "اسم الشريحة:      ")).append(fmtVal(before.simOperatorName)).append(" → ").append(fmtVal(after.simOperatorName)).append('\n');
        report.append("Carrier ID: ").append(before.simCarrierId).append('(').append(fmtVal(before.simCarrierIdName)).append(") → ")
                .append(after.simCarrierId).append('(').append(fmtVal(after.simCarrierIdName)).append(")\n");
        report.append(L.t("Network display:  ", "اسم عرض الشبكة:   ")).append(fmtVal(before.networkOperatorName)).append(" → ").append(fmtVal(after.networkOperatorName)).append('\n');
        report.append(L.t("Slot name:        ", "اسم الفتحة:       ")).append(fmtVal(before.subDisplayName)).append(" → ").append(fmtVal(after.subDisplayName)).append('\n');
        report.append(L.t("Roaming state:    ", "حالة التجوال:     "))
                .append(before.isNetworkRoaming ? L.t("roaming", "تجوال") : L.t("home", "محلية"))
                .append(" → ")
                .append(after.isNetworkRoaming ? L.t("roaming", "تجوال") : L.t("home", "محلية")).append('\n');
        report.append(L.t("SIM stealth:      ", "إخفاء الشريحة:    ")).append(before.getSimStealthScore()).append("/6 → ").append(after.getSimStealthScore()).append("/6\n");
        if (!after.isNetworkClean()) {
            report.append(L.t("\nNote: the current cell tower broadcasts netIso=",
                    "\nملاحظة: برج الخلية الحالي يبث netIso=")).append(fmtVal(after.networkCountryIso))
                    .append(" / netOp=").append(fmtVal(after.networkOperator))
                    .append(rootMode
                    ? L.t(" (broadcast live by the physical cell tower; to clear the tower item too, enable airplane mode + Wi-Fi).",
                    " (يبثه برج الخلية الفعلي مباشرة؛ لمسح عنصر البرج أيضاً، فعّل وضع الطيران + Wi-Fi).")
                    : L.t(" (decided by the live cell tower; without Root, to eliminate it completely, enable airplane mode + Wi-Fi).",
                    " (يحدده برج الخلية المباشر؛ دون Root، لإزالته بالكامل، فعّل وضع الطيران + Wi-Fi)."));
        }
        return report.toString().trim();
    }

    public static PersistableBundle buildStealthCarrierConfig(
            String iso,
            String carrier,
            String shortName,
            String mccMnc,
            String currentNetOp
    ) {
        PersistableBundle pb = new PersistableBundle();
        if (iso != null && iso.length() == 2) {
            pb.putString("sim_country_iso_override_string", iso.toLowerCase(Locale.ROOT));
        }

        // Collect the current tower and common home PLMNs, ensuring all of them
        // are mapped by CDNR to the applied carrier and marked non-roaming
        Set<String> plmnSet = new LinkedHashSet<>();
        if (currentNetOp != null && currentNetOp.length() >= 5) {
            plmnSet.add(currentNetOp);
        }
        for (String cn : CN_PLMNS) {
            plmnSet.add(cn);
        }
        if (mccMnc != null && mccMnc.length() >= 5) {
            plmnSet.add(mccMnc);
        }
        String[] allPlmns = plmnSet.toArray(new String[0]);

        if (carrier != null && !carrier.isEmpty()) {
            String sName = (shortName == null || shortName.isEmpty()) ? carrier : shortName;
            String pnnLong = carrier.replace(',', '，');
            String pnnShort = sName.replace(',', '，');

            pb.putBoolean("carrier_name_override_bool", true);
            pb.putString("carrier_name_string", carrier);
            pb.putBoolean("enable_carrier_display_name_resolver_bool", true);
            // AOSP CarrierConfigEfData uses this value directly as the
            // CarrierNameDisplayConditionBitmask (1=PLMN, 2=SPN, 3=PLMN|SPN):
            // never pass 0 (0 makes showSpn=false and showPlmn=false, so the status-bar
            // carrier name disappears entirely on ColorOS / OnePlus and similar).
            // Passing 3 shows PLMN/SPN together on standard AOSP (auto-deduped since
            // both names match) and keeps PLMN=true on modified 3GPP-conversion ROMs,
            // so the name never disappears on either path.
            pb.putInt("spn_display_condition_override_int", 3);
            pb.putStringArray("pnn_override_string_array", new String[]{pnnLong + "," + pnnShort});
            // AOSP CarrierDisplayNameResolver enters an unimplemented TODO branch when
            // efOpl is non-empty and drops the PNN; explicitly writing an empty array
            // (not null) both masks the SIM's original EF_OPL and triggers
            // efOpl.isEmpty()==true, using PNN[0] directly as the PLMN display name.
            pb.putStringArray("opl_override_opl_string_array", new String[0]);

            // CDMA home-network display-name sync override (no longer forces
            // wfc_carrier_name_override_by_pnn_bool, avoiding an empty WFC display
            // when there is no PNN in compatibility mode)
            pb.putBoolean("cdma_home_registered_plmn_name_override_bool", true);
            pb.putString("cdma_home_registered_plmn_name_string", carrier);
        }

        // Home-network and anti-roaming masking (avoids leaking a roaming marker)
        pb.putBoolean("force_home_network_bool", true);
        pb.putBoolean("show_roaming_indicator_bool", false);
        pb.putStringArray("spdi_override_string_array", allPlmns);
        pb.putStringArray("ehplmn_override_string_array", allPlmns);
        pb.putStringArray("non_roaming_operator_string_array", allPlmns);

        Set<String> nonRoamingMccs = new LinkedHashSet<>();
        nonRoamingMccs.add("460");
        if (currentNetOp != null && currentNetOp.length() >= 3) {
            nonRoamingMccs.add(currentNetOp.substring(0, 3));
        }
        if (mccMnc != null && mccMnc.length() >= 3) {
            nonRoamingMccs.add(mccMnc.substring(0, 3));
        }
        for (String plmn : plmnSet) {
            nonRoamingMccs.add(plmn);
        }
        pb.putStringArray("gsm_nonroaming_networks_string_array", nonRoamingMccs.toArray(new String[0]));
        return pb;
    }

    private static String invokeCarrierConfigOverride(
            Context context, int subId, PersistableBundle pb, boolean allowPersistent, List<String> notes
    ) {
        String ccmErr = invokeCarrierConfigViaManager(context, subId, pb, allowPersistent, notes);
        if (ccmErr == null) return null;

        // Fallback: if the CarrierConfigManager wrapper is vendor-restricted, try
        // the ICarrierConfigLoader binder directly once more
        String directErr = invokeCarrierConfigViaBinder(subId, pb, allowPersistent, notes);
        if (directErr == null) return null;
        return ccmErr + " | binder: " + directErr;
    }

    private static String invokeCarrierConfigViaManager(
            Context context, int subId, PersistableBundle pb, boolean allowPersistent, List<String> notes
    ) {
        try {
            CarrierConfigManager ccm = (CarrierConfigManager) context.getSystemService(Context.CARRIER_CONFIG_SERVICE);
            if (ccm == null) return L.t("CarrierConfigManager unavailable",
                    "CarrierConfigManager غير متاح");

            try {
                Method overrideMethod = CarrierConfigManager.class.getDeclaredMethod(
                        "overrideConfig", int.class, PersistableBundle.class, boolean.class);
                overrideMethod.setAccessible(true);

                if (allowPersistent) {
                    try {
                        overrideMethod.invoke(ccm, subId, pb, true);
                        if (pb != null && notes != null) notes.add(L.t("· Mode: persistent override (kept after reboot)",
                                "· الوضع: تجاوز محفوظ (يبقى بعد إعادة التشغيل)"));
                        return null;
                    } catch (InvocationTargetException ite) {
                        Throwable cause = ite.getCause() != null ? ite.getCause() : ite;
                        LogStore.info(L.f("persistent=true rejected by system policy; switching to runtime override automatically: %1$s",
                                "رفضت سياسة النظام persistent=true؛ يتم التبديل تلقائياً إلى تجاوز وقت التشغيل: %1$s",
                                cause.getMessage()));
                    }
                }
                try {
                    overrideMethod.invoke(ccm, subId, pb, false);
                    if (pb != null && notes != null) {
                        notes.add(L.f("· Mode: runtime override (Android %1$s system policy limit; the reboot auto-restore engine has taken over)",
                                "· الوضع: تجاوز وقت التشغيل (حد سياسة نظام Android %1$s؛ تولّى محرك الاستعادة التلقائية عند إعادة التشغيل الأمر)",
                                Build.VERSION.RELEASE));
                    }
                    return null;
                } catch (InvocationTargetException ite2) {
                    return simplifyErr(ite2.getCause() != null ? ite2.getCause() : ite2);
                }
            } catch (NoSuchMethodException ignored) {
                // Backward compatible with the Android 8-9 two-argument
                // overrideConfig(int, PersistableBundle)
                Method m2 = CarrierConfigManager.class.getDeclaredMethod(
                        "overrideConfig", int.class, PersistableBundle.class);
                m2.setAccessible(true);
                try {
                    m2.invoke(ccm, subId, pb);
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

    private static String invokeCarrierConfigViaBinder(
            int subId, PersistableBundle pb, boolean allowPersistent, List<String> notes
    ) {
        try {
            IBinder raw = SimInspector.getCarrierConfigBinder();
            if (raw == null) return L.t("carrier_config service unavailable",
                    "خدمة carrier_config غير متاحة");
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (loader == null) return L.t("ICarrierConfigLoader interface is empty",
                    "واجهة ICarrierConfigLoader فارغة");

            try {
                Method m3 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class, boolean.class);
                if (allowPersistent) {
                    try {
                        m3.invoke(loader, subId, pb, true);
                        if (pb != null && notes != null) notes.add(L.t("· Mode: direct persistent override (kept after reboot)",
                                "· الوضع: تجاوز محفوظ مباشر (يبقى بعد إعادة التشغيل)"));
                        return null;
                    } catch (InvocationTargetException ignored) {}
                }
                try {
                    m3.invoke(loader, subId, pb, false);
                    if (pb != null && notes != null) {
                        notes.add(L.f("· Mode: direct runtime override (Android %1$s)",
                                "· الوضع: تجاوز وقت تشغيل مباشر (Android %1$s)", Build.VERSION.RELEASE));
                    }
                    return null;
                } catch (InvocationTargetException ite2) {
                    return simplifyErr(ite2.getCause() != null ? ite2.getCause() : ite2);
                }
            } catch (NoSuchMethodException ignored) {
                Method m2 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class);
                try {
                    m2.invoke(loader, subId, pb);
                    if (pb != null && notes != null) notes.add(L.f("· Mode: direct compatibility override (API %1$d)",
                            "· الوضع: تجاوز توافق مباشر (API %1$d)", Build.VERSION.SDK_INT));
                    return null;
                } catch (InvocationTargetException ite) {
                    return simplifyErr(ite.getCause() != null ? ite.getCause() : ite);
                }
            }
        } catch (Throwable t) {
            return simplifyErr(t);
        }
    }

    private static SimAuditInfo waitForOverrideClearDrainDelegated(
            Context context, int slotIndex, int subId,
            boolean pulseSent, String restoreIso, String restoreName
    ) {
        if (!pulseSent) {
            sleepQuiet(220);
            return SimInspector.inspectSim(context, slotIndex, subId);
        }
        SimAuditInfo mid = null;
        for (int i = 0; i < 12; i++) {
            sleepQuiet(80);
            mid = SimInspector.inspectSim(context, slotIndex, subId);
            boolean stillPulseIso = !restoreIso.isEmpty() && mid.overrideIso.equalsIgnoreCase(restoreIso);
            boolean stillPulseCar = !restoreName.isEmpty() && mid.overrideCarrier.equalsIgnoreCase(restoreName);
            boolean stillPulse = restoreIso.isEmpty()
                    ? stillPulseCar
                    : (stillPulseIso && (restoreName.isEmpty() || stillPulseCar));
            if (!stillPulse) {
                sleepQuiet(120);
                return SimInspector.inspectSim(context, slotIndex, subId);
            }
        }
        sleepQuiet(120);
        return mid != null ? mid : SimInspector.inspectSim(context, slotIndex, subId);
    }

    private static boolean isAuditStuckOnReset(
            SimAuditInfo mid,
            SimOriginResolver.ResetTarget target,
            String beforeOverrideCar,
            String lastCarrier,
            String beforeSimName
    ) {
        if (mid == null) return false;
        boolean ovIsoStuck = !mid.overrideIso.isEmpty()
                && (target.restoreIso.isEmpty() || !mid.overrideIso.equalsIgnoreCase(target.restoreIso));
        boolean ovCarStuck = !mid.overrideCarrier.isEmpty()
                && (target.restoreName.isEmpty() || !mid.overrideCarrier.equalsIgnoreCase(target.restoreName));
        boolean extraKeyStuck = mid.overridePlmn || mid.hasOplPnn;
        boolean simIsoStuck = !target.restoreIso.isEmpty()
                && !mid.simCountryIso.isEmpty()
                && !mid.simCountryIso.equalsIgnoreCase(target.restoreIso);
        boolean simNameStuck = SimOriginResolver.isStuckSpoofedSimName(
                mid.simOperatorName, target.restoreIso, target.restoreName, beforeOverrideCar, lastCarrier)
                || (!beforeSimName.isEmpty() && SimOriginResolver.isStuckSpoofedSimName(
                mid.simOperatorName, target.restoreIso, target.restoreName, beforeSimName, lastCarrier));
        return ovIsoStuck || ovCarStuck || extraKeyStuck || simIsoStuck || simNameStuck;
    }

    private static boolean runTwoStageNeutralizeDelegated(
            Context context,
            int slotIndex,
            int subId,
            String restoreIso,
            String restoreName,
            String beforeOverrideCar,
            String lastCarrier,
            String beforeSimName,
            List<String> stepNotes
    ) {
        PersistableBundle stage1 = SimOriginResolver.buildNeutralizeWritebackConfig(restoreIso, restoreName);
        String s1Err = invokeCarrierConfigOverride(context, subId, stage1, false, null);
        if (s1Err != null) {
            stepNotes.add(L.f("! [Configuration layer] A lingering persistent override cannot be cleared: %1$s",
                    "! [طبقة الإعدادات] يوجد تجاوز محفوظ عالق لا يمكن مسحه: %1$s", s1Err));
            LogStore.warn("Phase3B: neutralize stage1 failed: " + s1Err);
            return false;
        }
        for (int i = 0; i < 10; i++) {
            sleepQuiet(80);
            SimAuditInfo probe = SimInspector.inspectSimBasic(context, slotIndex, subId);
            boolean isoOk = restoreIso.isEmpty() || restoreIso.equalsIgnoreCase(probe.simCountryIso);
            boolean nameOk = !SimOriginResolver.isStuckSpoofedSimName(
                    probe.simOperatorName, restoreIso, restoreName, beforeOverrideCar, lastCarrier)
                    && (beforeSimName.isEmpty() || !SimOriginResolver.isStuckSpoofedSimName(
                    probe.simOperatorName, restoreIso, restoreName, beforeSimName, lastCarrier));
            if (isoOk && nameOk) {
                break;
            }
        }
        sleepQuiet(120);

        PersistableBundle stage2 = SimOriginResolver.buildCleanNeutralizeConfig();
        String s2Err = invokeCarrierConfigOverride(context, subId, stage2, false, null);
        if (s2Err == null) {
            sleepQuiet(260);
            SimAuditInfo post = SimInspector.inspectSim(context, slotIndex, subId);
            boolean isoReverted = !restoreIso.isEmpty()
                    && !post.simCountryIso.isEmpty()
                    && !post.simCountryIso.equalsIgnoreCase(restoreIso);
            boolean nameReverted = SimOriginResolver.isStuckSpoofedSimName(
                    post.simOperatorName, restoreIso, restoreName, beforeOverrideCar, lastCarrier)
                    || (!beforeSimName.isEmpty() && SimOriginResolver.isStuckSpoofedSimName(
                    post.simOperatorName, restoreIso, restoreName, beforeSimName, lastCarrier));
            boolean cfgReverted = (!post.overrideIso.isEmpty() && !post.overrideIso.equalsIgnoreCase(restoreIso))
                    || (!post.overrideCarrier.isEmpty() && !post.overrideCarrier.equalsIgnoreCase(restoreName))
                    || post.overridePlmn || post.hasOplPnn;
            if (!isoReverted && !nameReverted && !cfgReverted) {
                stepNotes.add(L.t("✓ [Configuration layer] Lingering system persistent override detected; fully restored via two-stage runtime neutralization (override markers cleared)",
                        "✓ [طبقة الإعدادات] تم اكتشاف تجاوز محفوظ عالق في النظام؛ تمت الاستعادة بالكامل عبر تحييد وقت التشغيل على مرحلتين (تم مسح علامات التجاوز)"));
                LogStore.warn("Phase3B: legacy persistent override neutralized cleanly (2-stage)");
                return true;
            }
            invokeCarrierConfigOverride(context, subId, stage1, false, null);
            sleepQuiet(220);
        }
        stepNotes.add(L.t("✓ [Configuration layer] Lingering system persistent override detected; restore locked via original-value runtime neutralization",
                "✓ [طبقة الإعدادات] تم اكتشاف تجاوز محفوظ عالق في النظام؛ تم قفل الاستعادة عبر تحييد وقت التشغيل بالقيم الأصلية"));
        LogStore.warn("Phase3B: legacy persistent override locked via explicit runtime neutralize");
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
            LogStore.info("updateConfigForPhoneId(" + phoneId + ", " + simState + ") OK");
        } catch (Throwable t) {
            LogStore.info("updateConfigForPhoneId skipped: " + simplifyErr(t));
        }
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

    private static SubscriptionInfo querySubscriptionInfoDelegated(Context context, int subId) {
        try {
            IBinder raw = SimInspector.getSystemServiceBinder("isub");
            if (raw != null) {
                Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
                Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
                if (isub != null) {
                    String pkg = context.getPackageName();
                    try {
                        Method m = isub.getClass().getMethod(
                                "getActiveSubscriptionInfo", int.class, String.class, String.class);
                        Object r = m.invoke(isub, subId, pkg, null);
                        if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                    } catch (Throwable ignored) {}
                    try {
                        Method m = isub.getClass().getMethod(
                                "getActiveSubscriptionInfo", int.class, String.class);
                        Object r = m.invoke(isub, subId, pkg);
                        if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return SimInspector.querySubscriptionInfoViaShizuku(context, subId);
    }

    private static String queryRealImsiDelegated(Context context, int subId) {
        // 1. Prefer reading the physical IMSI directly via TelephonyManager under
        // the currently delegated shell permission (no package-name mismatch risk)
        try {
            TelephonyManager baseTm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
            if (baseTm != null) {
                TelephonyManager subTm = baseTm.createForSubscriptionId(subId);
                Method getSubId = TelephonyManager.class.getMethod("getSubscriberId");
                Object r = getSubId.invoke(subTm);
                if (r instanceof String && ((String) r).trim().length() >= 5) {
                    return ((String) r).trim();
                }
            }
        } catch (Throwable ignored) {}
        // 2. Fallback: direct IPhoneSubInfo binder (own package in the delegated
        // context first, then ShizukuBinderWrapper)
        try {
            IBinder raw = SimInspector.getSystemServiceBinder("iphonesubinfo");
            if (raw != null) {
                String imsi = SimOriginResolver.queryRealImsi(
                        subId, raw, new String[]{context.getPackageName()});
                if (!imsi.isEmpty()) return imsi;
                if (SimInspector.isShizukuUsable()) {
                    imsi = SimOriginResolver.queryRealImsi(
                            subId, new ShizukuBinderWrapper(raw), SimInspector.getShizukuCallingPackages(context));
                    if (!imsi.isEmpty()) return imsi;
                }
            }
        } catch (Throwable ignored) {}
        return "";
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
                // Override only mccmnc / pnn / spn; never overwrite imsi / iccid / gid /
                // privilege / apn, keeping calls and SMS stable
                m.invoke(phone, subId, mccMnc, null, null, null, null, pnn, spn, null, null);
                return null;
            } catch (NoSuchMethodException ignored10) {}
            try {
                // Android 10 (API 29): 9-arg signature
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
            // NAME_SOURCE_USER_INPUT = 2
            try {
                Method m = isub.getClass().getMethod("setDisplayNameUsingSrc", String.class, int.class, int.class);
                m.invoke(isub, displayName, subId, 2);
                return null;
            } catch (NoSuchMethodException ignored) {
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

    public static SimAuditInfo waitForRefresh(
            Context context, int slotIndex, int subId,
            int action, String targetIso, String targetMccMnc, boolean deepMode
    ) {
        // During polling, probe only basic fields with zero extra IPC to avoid
        // hammering system binders; do one full audit read-back at the end
        int maxAttempts = (action == ACTION_RESET) ? 12 : 8;
        for (int i = 0; i < maxAttempts; i++) {
            sleepQuiet(150);
            SimAuditInfo quick = SimInspector.inspectSimBasic(context, slotIndex, subId);
            if (action == ACTION_RESET) {
                boolean isoOk = targetIso == null || targetIso.isEmpty()
                        || targetIso.equalsIgnoreCase(quick.simCountryIso);
                boolean opOk = !deepMode || targetMccMnc == null || targetMccMnc.isEmpty()
                        || targetMccMnc.equals(quick.simOperator);
                if (isoOk && opOk) {
                    sleepQuiet(150);
                    break;
                }
            } else {
                boolean isoMatch = targetIso == null || targetIso.isEmpty()
                        || targetIso.equalsIgnoreCase(quick.simCountryIso);
                boolean opMatch = !deepMode || targetMccMnc == null || targetMccMnc.isEmpty()
                        || targetMccMnc.equals(quick.simOperator);
                if (isoMatch && opMatch) {
                    break;
                }
            }
        }
        SimAuditInfo full = SimInspector.inspectSim(context, slotIndex, subId);
        if (action == ACTION_RESET && full.hasOverride()) {
            sleepQuiet(200);
            full = SimInspector.inspectSim(context, slotIndex, subId);
        }
        return full;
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

    private static void waitForShizuku() {
        for (int i = 0; i < 100; i++) {
            try {
                if (Shizuku.pingBinder()) return;
            } catch (Throwable ignored) {}
            sleepQuiet(50);
        }
    }

    private static void bypassHiddenApi() {
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
        } catch (Throwable ignored) {}
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    private static int intArg(Bundle b, String key, int def) {
        if (b == null) return def;
        Object v = b.get(key);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try { return Integer.parseInt(((String) v).trim()); } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    private static boolean boolArg(Bundle b, String key, boolean def) {
        if (b == null) return def;
        Object v = b.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) return Boolean.parseBoolean((String) v);
        return def;
    }

    private static String strArg(Bundle b, String key) {
        if (b == null) return "";
        String s = b.getString(key);
        return s == null ? "" : s.trim();
    }

    private static String fmtVal(String v) {
        return (v == null || v.isEmpty()) ? "—" : v;
    }

    private static String simplifyErr(Throwable t) {
        if (t == null) return L.t("Unknown error", "خطأ غير معروف");
        String m = t.getMessage();
        return (m != null && !m.isEmpty()) ? (t.getClass().getSimpleName() + ": " + m) : t.getClass().getSimpleName();
    }
}
