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
 * 4 层协同 SIM 深度掩埋、双卡批处理自动恢复与精准还原引擎（在 Shell 权限委派上下文中运行）。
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

            LogStore.info("==== SIM Air 执行开始 action=" + (action == ACTION_RESET ? "RESET" : "SET")
                    + " sub=" + subId + " slot=" + slotIndex
                    + " iso=" + iso + " carrier=" + carrier
                    + " mccMnc=" + mccMnc + " deep=" + deepMode + " ====");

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
                        ? ("完成 " + outcome.okLayers + "/" + outcome.totalLayers + " 层 · SIM 隐蔽度 " + outcome.after.getSimStealthScore() + "/6")
                        : (outcome.coreErr != null ? outcome.coreErr : "未知错误"));
                out.putString("detail", report);

                if (overallOk) {
                    LogStore.ok("==== SIM Air 执行成功 (" + outcome.okLayers + "/" + outcome.totalLayers + " 层, "
                            + elapsed + "ms, score=" + outcome.after.getSimStealthScore() + "/6) ====");
                } else {
                    LogStore.err("==== SIM Air 执行失败 (" + elapsed + "ms): " + outcome.coreErr + " ====", null);
                }
                return out;
            }

        } catch (Throwable t) {
            LogStore.err("特权执行异常", t);
            out.putBoolean("ok", false);
            out.putString("msg", simplifyErr(t));
            out.putString("detail", "异常类型: " + t.getClass().getName() + "\n原因: " + t.getMessage());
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
        LogStore.info("==== SIM Air 自动恢复批处理开始 trigger=" + trigger + " count=" + count + " ====");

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
            detailSb.append("【SIM ").append(slotIndex + 1).append(" · sub=").append(subId).append("】\n")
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
                : (firstErr != null ? firstErr : "未恢复任何 SIM 卡"));
        out.putString("detail", detailSb.toString().trim());

        if (okSims > 0) {
            LogStore.ok("==== SIM Air 自动恢复完成 (" + okSims + "/" + count + " 卡, " + elapsed + "ms): " + summarySb + " ====");
        } else {
            LogStore.err("==== SIM Air 自动恢复失败 (" + elapsed + "ms): " + firstErr + " ====", null);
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
            LogStore.warn("SIM 诊断 slot=" + slotIndex + " phoneId=" + phoneId + " sub=" + subId
                    + " state=" + simSt + " propIso=" + fmtVal(pIso) + " propOp=" + fmtVal(pOp));
        }

        // Layer 1: 深度模式覆写 SIM MCC/MNC/PNN/SPN -> 改写 getSimOperator() & CarrierId!
        if (deepMode && mccMnc.length() >= 5 && mccMnc.length() <= 6) {
            r.totalLayers++;
            String nameArg = carrier.isEmpty() ? null : carrier;
            String l1Err = invokeCarrierTestOverride(subId, mccMnc, nameArg, nameArg);
            if (l1Err == null) {
                r.okLayers++;
                r.notes.add("✓ [深度层] SIM MCC/MNC & CarrierId 已掩埋为 " + mccMnc);
                LogStore.ok("Layer1(CarrierTestOverride) -> mccmnc=" + mccMnc + " spn=" + carrier);
                // 等待 CarrierResolver 完成匹配广播，避免冲掉随后写入的 CarrierConfig
                sleepQuiet(320);
            } else {
                r.notes.add("! [深度层] MCC/MNC 覆写受限: " + l1Err);
                LogStore.warn("Layer1(CarrierTestOverride) rejected: " + l1Err);
            }
        }

        // Layer 2: 全维度 CarrierConfig 覆盖 (ISO + SPN + PNN + OPL + SPDI + EHPLMN + 防漫游)
        // Android 15/16/17 (API 35+，含澎湃OS 2/3/4) 直接使用单次运行时覆写 (persistent=false)，
        // 严禁在单次应用内重复叠写 overrideConfig 或强行调用 updateConfigForPhoneId("LOADED")，
        // 防止触发澎湃OS 3 / 高版本 ROM 的 Telephony/基带重载异常与看门狗关机。
        r.totalLayers++;
        PersistableBundle pb = buildStealthCarrierConfig(iso, carrier, shortName, mccMnc, r.before.networkOperator);
        boolean allowPersistent = Build.VERSION.SDK_INT < 35;
        String l2Err = invokeCarrierConfigOverride(context, subId, pb, allowPersistent, r.notes);
        if (l2Err == null) {
            r.coreOk = true;
            r.okLayers++;
            r.notes.add("✓ [配置层] CarrierConfig 全维度覆写 (" + pb.size() + " 项键) 已下发");
            LogStore.ok("Layer2(CarrierConfig) OK keys=" + pb.size() + " persistentAllowed=" + allowPersistent);
        } else {
            r.coreErr = l2Err;
            r.notes.add("✗ [配置层] CarrierConfig 覆写失败: " + l2Err);
            LogStore.err("Layer2(CarrierConfig) failed: " + l2Err, null);
        }

        // Layer 3: UiccPort 运营商显示品牌覆写（消除国内基站“中国联通”等残留）
        if (!carrier.isEmpty()) {
            r.totalLayers++;
            String l3Err = invokeOperatorBrandOverride(subId, carrier);
            if (l3Err == null) {
                r.okLayers++;
                r.notes.add("✓ [品牌层] 运营商网络显示名已覆写为 " + carrier);
                LogStore.ok("Layer3(BrandOverride) -> " + carrier);
            } else {
                r.brandOverrideErr = l3Err;
                r.notes.add("· [品牌层] 未生效（系统不支持或跳过）: " + l3Err);
                LogStore.warn("Layer3(BrandOverride): " + l3Err);
            }
        }

        // Layer 4: SubscriptionInfo DisplayName 同步覆写（消除“聯通/移动/电信”中文槽名）
        if (!carrier.isEmpty()) {
            r.totalLayers++;
            String l4Err = invokeSetSubDisplayName(subId, carrier);
            if (l4Err == null) {
                r.okLayers++;
                r.notes.add("✓ [卡槽层] Subscription 显示名已同步为 " + carrier);
                LogStore.ok("Layer4(SubDisplayName) -> " + carrier);
            } else {
                r.notes.add("· [卡槽层] 显示名同步跳过: " + l4Err);
                LogStore.warn("Layer4(SubDisplayName): " + l4Err);
            }
        }

        r.after = waitForRefresh(context, slotIndex, subId, ACTION_SET, iso, mccMnc, deepMode);
        if (r.coreOk && iso.length() == 2 && !iso.equalsIgnoreCase(r.after.simCountryIso)) {
            String simSt = SimInspector.getSimStateLabel(context, slotIndex);
            if (!"READY".equalsIgnoreCase(simSt) && !"LOADED".equalsIgnoreCase(simSt)) {
                r.notes.add("! [状态提示] SIM 当前状态为 " + simSt + "（尚未加载完成），等待卡就绪或开关飞行模式后将自动补齐");
            } else if (!iso.equalsIgnoreCase(r.after.overrideIso)) {
                r.notes.add("! [系统拦截] 系统未回读到目标国家码（澎湃OS 3 / 部分 Android 16+ ROM 可能拦截 Shell 层覆写，请确认开启「USB 调试(安全设置)」或改用「原生 Root」模式）");
            } else {
                r.notes.add("· [生效提示] CarrierConfig 已写入 (" + r.after.overrideIso + ")，如未即时刷新可开关飞行模式 3 秒");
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
        LogStore.info("解析原始还原目标 sub=" + subId + " phoneId=" + phoneId + " -> " + target.sourceHint
                + " name=" + fmtVal(target.restoreName) + " pnn=" + fmtVal(target.restorePnnName)
                + " disp=" + fmtVal(target.restoreDisplayName));

        List<String> stepNotes = new ArrayList<>();
        int okLayers = 0;
        int totalLayers = 0;
        boolean coreCarrierConfigOk = false;
        String coreErr = null;
        boolean neutralizedLegacyPersistent = false;

        // 1. 先在当前（伪装态）CarrierId 下预清一次 CarrierConfig，避免持久化 XML 按伪装 CID 命名而残留
        boolean allowPersistentClear = Build.VERSION.SDK_INT < 35 || !isXiaomiHyperOrMiui();
        String preClearErr = invokeCarrierConfigOverride(context, subId, null, allowPersistentClear, null);
        if (preClearErr == null) {
            LogStore.info("Phase1(Pre-clear spoofed-CID CarrierConfig) OK");
        } else {
            LogStore.warn("Phase1(Pre-clear CarrierConfig): " + preClearErr);
        }

        // 2. 清除 OperatorBrandOverride（优先清掉 com.android.phone 持久化品牌键）
        totalLayers++;
        String brandErr = invokeOperatorBrandOverride(subId, null);
        if (brandErr == null) {
            okLayers++;
            stepNotes.add("✓ [品牌层] 运营商显示品牌覆盖已清除");
            LogStore.ok("Layer3(Reset BrandOverride) OK");
        } else {
            stepNotes.add("· [品牌层] 品牌覆盖清除跳过: " + brandErr);
            LogStore.warn("Layer3(Reset BrandOverride): " + brandErr);
        }

        // 3. 恢复 Layer 1: SIM 底层编码 MCC/MNC & 原始 PNN/SPN，并轮询等待 CarrierResolver 切回真实 CarrierId
        if (SimOriginResolver.isValidPlmn(target.restoreOp)) {
            totalLayers++;
            String spnArg = target.restoreName.isEmpty() ? null : target.restoreName;
            String pnnArg = target.restorePnnName.isEmpty() ? spnArg : target.restorePnnName;
            String r1 = invokeCarrierTestOverride(subId, target.restoreOp, pnnArg, spnArg);
            if (r1 == null) {
                okLayers++;
                stepNotes.add("✓ [深度层] SIM 底层编码 (MCC/MNC) 与原始名称已恢复: " + target.restoreOp
                        + (spnArg != null ? (" · " + spnArg) : ""));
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
                stepNotes.add("! [深度层] SIM 底层编码恢复受限: " + r1);
                LogStore.warn("Layer1(Reset CarrierTestOverride) skipped: " + r1);
            }
        }

        // 4. 双步原值回写：先发短时非持久化脉冲让 UiccProfile 回写 gsm.sim.operator.iso-country / alpha，
        //    再清空 CarrierConfig(null)，彻底解决 AOSP 10–17（含 HyperOS Android 15/16/17）清空不还原国家码的缺陷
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

        // 5. 最终彻底清空 CarrierConfig + 同步排空异步 mHandler + 重载后核验与两阶段对冲
        totalLayers++;
        String ccErr = invokeCarrierConfigOverride(context, subId, null, allowPersistentClear, null);
        if (ccErr == null) {
            coreCarrierConfigOk = true;
            okLayers++;

            // 5A. 同步等待 CarrierConfigLoader.mHandler 排空 Step 4 脉冲，杜绝读到旧脉冲导致漏检滞留的持久化覆写
            SimAuditInfo mid = waitForOverrideClearDrainDelegated(
                    context, slotIndex, subId, pulseSent, target.restoreIso, target.restoreName);

            // 5B. 非小米机型在终态核验之前执行 LOADED 刷新，严禁在核验之后盲目重载拉回旧持久化配置
            boolean preStuck = isAuditStuckOnReset(mid, target, before.overrideCarrier, lastCarrier, before.simOperatorName);
            if (!isXiaomiHyperOrMiui() && !preStuck) {
                invokeUpdateConfigForPhoneId(phoneId, "LOADED");
                sleepQuiet(380);
                mid = SimInspector.inspectSim(context, slotIndex, subId);
            }

            // 5C. 终态核验：检查是否仍残留受策略保护无法删除的 mPersistentOverrideConfigs（含 ISO/运营商名/PNN/PLMN）
            boolean legacyPersistentStuck = isAuditStuckOnReset(
                    mid, target, before.overrideCarrier, lastCarrier, before.simOperatorName);
            if (legacyPersistentStuck) {
                if (runTwoStageNeutralizeDelegated(
                        context, slotIndex, subId, target.restoreIso, target.restoreName,
                        before.overrideCarrier, lastCarrier, before.simOperatorName, stepNotes)) {
                    neutralizedLegacyPersistent = true;
                }
            } else {
                stepNotes.add("✓ [配置层] CarrierConfig 覆盖已彻底清空" + (pulseSent ? "（含国家码实时回写）" : ""));
                LogStore.ok("Layer2(Reset CarrierConfig) OK");
            }
        } else {
            coreErr = ccErr;
            stepNotes.add("✗ [配置层] CarrierConfig 清空失败: " + ccErr);
            LogStore.err("Layer2(Reset CarrierConfig) failed: " + ccErr, null);
        }

        // 6. 恢复 Layer 4: Subscription DisplayName（无备份时传空串 "" 触发系统自动回退为真实运营商名）
        totalLayers++;
        String dispErr = invokeSetSubDisplayName(subId, target.restoreDisplayName);
        if (dispErr == null) {
            okLayers++;
            stepNotes.add(target.restoreDisplayName.isEmpty()
                    ? "✓ [卡槽层] SIM 卡显示名已重置为系统默认"
                    : ("✓ [卡槽层] SIM 卡显示名已恢复: " + target.restoreDisplayName));
            LogStore.ok("Layer4(Reset DisplayName) -> " + fmtVal(target.restoreDisplayName));
        } else {
            stepNotes.add("· [卡槽层] SIM 卡显示名恢复跳过: " + dispErr);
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
            stepNotes.add("✓ [国家码校验] SIM 国家码已确认恢复为 " + after.simCountryIso.toUpperCase(Locale.ROOT));
        } else if (!isoVerified) {
            stepNotes.add("! [国家码校验] 当前国家码仍为 " + fmtVal(after.simCountryIso)
                    + "（期望 " + target.restoreIso.toUpperCase(Locale.ROOT)
                    + "），请开关飞行模式 3 秒或重启手机以强制刷新基带缓存");
        }
        if (!opVerified) {
            stepNotes.add("! [编码校验] 当前 SIM 编码仍为 " + fmtVal(after.simOperator)
                    + "（期望 " + target.restoreOp + "）");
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
            summaryMsg = coreErr != null ? coreErr : "未知错误";
        } else if (!isoVerified) {
            summaryMsg = "覆写已清，但国家码仍为 " + fmtVal(after.simCountryIso).toUpperCase(Locale.ROOT) + "（建议开关飞行模式 3 秒）";
        } else {
            summaryMsg = "国家码已恢复 " + fmtVal(after.simCountryIso).toUpperCase(Locale.ROOT)
                    + " · 完成 " + okLayers + "/" + totalLayers + " 层"
                    + (neutralizedLegacyPersistent ? "（已对冲系统残留）" : "");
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
            LogStore.ok("==== SIM Air 还原成功 (" + okLayers + "/" + totalLayers + " 层, iso="
                    + after.simCountryIso + ", " + elapsed + "ms) ====");
        } else if (overallOk) {
            LogStore.warn("==== SIM Air 还原部分生效 (iso=" + after.simCountryIso
                    + " != " + target.restoreIso + ", ovIso=" + after.overrideIso + ", " + elapsed + "ms) ====");
        } else {
            LogStore.err("==== SIM Air 还原失败 (" + elapsed + "ms): " + coreErr + " ====", null);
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
        report.append("\n── 生效前后对比 (sub=").append(subId).append(") ──\n");
        report.append("SIM 国家码: ").append(fmtVal(before.simCountryIso)).append(" → ").append(fmtVal(after.simCountryIso)).append('\n');
        report.append("SIM 编码:   ").append(fmtVal(before.simOperator)).append(" → ").append(fmtVal(after.simOperator)).append('\n');
        report.append("SIM 名称:   ").append(fmtVal(before.simOperatorName)).append(" → ").append(fmtVal(after.simOperatorName)).append('\n');
        report.append("Carrier ID: ").append(before.simCarrierId).append('(').append(fmtVal(before.simCarrierIdName)).append(") → ")
                .append(after.simCarrierId).append('(').append(fmtVal(after.simCarrierIdName)).append(")\n");
        report.append("网络显示名: ").append(fmtVal(before.networkOperatorName)).append(" → ").append(fmtVal(after.networkOperatorName)).append('\n');
        report.append("卡槽名称:   ").append(fmtVal(before.subDisplayName)).append(" → ").append(fmtVal(after.subDisplayName)).append('\n');
        report.append("漫游状态:   ").append(before.isNetworkRoaming ? "漫游" : "本地").append(" → ").append(after.isNetworkRoaming ? "漫游" : "本地").append('\n');
        report.append("SIM 隐蔽度: ").append(before.getSimStealthScore()).append("/6 → ").append(after.getSimStealthScore()).append("/6\n");
        if (!after.isNetworkClean()) {
            report.append("\n提示：当前蜂窝基站广播 netIso=").append(fmtVal(after.networkCountryIso))
                    .append(" / netOp=").append(fmtVal(after.networkOperator))
                    .append(rootMode
                            ? "（由物理蜂窝塔实时广播，如需连基站项也清零，开启飞行模式 + Wi-Fi 即可清空）。"
                            : "（由实时蜂窝塔决定，无 Root 下如需彻底消除，开启飞行模式 + Wi-Fi 即可清空）。");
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

        // 收集当前基站与常见国内 PLMN，确保全部被 CDNR 映射为伪装运营商且标记为非漫游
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
            // AOSP CarrierConfigEfData 直接将此值作为 CarrierNameDisplayConditionBitmask（1=PLMN, 2=SPN, 3=PLMN|SPN）：
            // 严禁传 0（传 0 会令 showSpn=false 且 showPlmn=false，导致 ColorOS / 一加等机型状态栏运营商名直接消失！）。
            // 传 3 在标准 AOSP 下同时显示 PLMN/SPN 且因二者同名自动去重，在魔改 3GPP 转换 ROM 下亦保持 PLMN=true，双路永不消失。
            pb.putInt("spn_display_condition_override_int", 3);
            pb.putStringArray("pnn_override_string_array", new String[]{pnnLong + "," + pnnShort});
            // AOSP CarrierDisplayNameResolver 在 efOpl 非空时进入未实现的 TODO 分支从而丢弃 PNN；
            // 显式写入空数组（非 null）既屏蔽 SIM 原 EF_OPL，又触发 efOpl.isEmpty()==true 直接用 PNN[0] 作为 PLMN 显示名。
            pb.putStringArray("opl_override_opl_string_array", new String[0]);

            // CDMA 归属网显示名同步覆盖（不再强制 wfc_carrier_name_override_by_pnn_bool，避免兼容模式下无 PNN 导致 WFC 显示为空）
            pb.putBoolean("cdma_home_registered_plmn_name_override_bool", true);
            pb.putString("cdma_home_registered_plmn_name_string", carrier);
        }

        // 归属网络与反漫游掩埋（避免漫游标识泄露）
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

        // 兜底：若 CarrierConfigManager 封装受厂商限制，直连 ICarrierConfigLoader Binder 再试一次
        String directErr = invokeCarrierConfigViaBinder(subId, pb, allowPersistent, notes);
        if (directErr == null) return null;
        return ccmErr + " | binder: " + directErr;
    }

    private static String invokeCarrierConfigViaManager(
            Context context, int subId, PersistableBundle pb, boolean allowPersistent, List<String> notes
    ) {
        try {
            CarrierConfigManager ccm = (CarrierConfigManager) context.getSystemService(Context.CARRIER_CONFIG_SERVICE);
            if (ccm == null) return "CarrierConfigManager 不可用";

            try {
                Method overrideMethod = CarrierConfigManager.class.getDeclaredMethod(
                        "overrideConfig", int.class, PersistableBundle.class, boolean.class);
                overrideMethod.setAccessible(true);

                if (allowPersistent) {
                    try {
                        overrideMethod.invoke(ccm, subId, pb, true);
                        if (pb != null && notes != null) notes.add("· 模式：持久化覆写 (重启保留)");
                        return null;
                    } catch (InvocationTargetException ite) {
                        Throwable cause = ite.getCause() != null ? ite.getCause() : ite;
                        LogStore.info("persistent=true 被系统策略拒绝，自动切换运行时覆写: " + cause.getMessage());
                    }
                }
                try {
                    overrideMethod.invoke(ccm, subId, pb, false);
                    if (pb != null && notes != null) {
                        notes.add("· 模式：运行时覆写（Android " + Build.VERSION.RELEASE + " 系统策略限制，已由重启自动恢复引擎接管）");
                    }
                    return null;
                } catch (InvocationTargetException ite2) {
                    return simplifyErr(ite2.getCause() != null ? ite2.getCause() : ite2);
                }
            } catch (NoSuchMethodException ignored) {
                // 向下兼容 Android 8 - 9 的 2 参数 overrideConfig(int, PersistableBundle)
                Method m2 = CarrierConfigManager.class.getDeclaredMethod(
                        "overrideConfig", int.class, PersistableBundle.class);
                m2.setAccessible(true);
                try {
                    m2.invoke(ccm, subId, pb);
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

    private static String invokeCarrierConfigViaBinder(
            int subId, PersistableBundle pb, boolean allowPersistent, List<String> notes
    ) {
        try {
            IBinder raw = SimInspector.getCarrierConfigBinder();
            if (raw == null) return "carrier_config 服务不可用";
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (loader == null) return "ICarrierConfigLoader 接口为空";

            try {
                Method m3 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class, boolean.class);
                if (allowPersistent) {
                    try {
                        m3.invoke(loader, subId, pb, true);
                        if (pb != null && notes != null) notes.add("· 模式：直连持久化覆写 (重启保留)");
                        return null;
                    } catch (InvocationTargetException ignored) {}
                }
                try {
                    m3.invoke(loader, subId, pb, false);
                    if (pb != null && notes != null) {
                        notes.add("· 模式：直连运行时覆写（Android " + Build.VERSION.RELEASE + "）");
                    }
                    return null;
                } catch (InvocationTargetException ite2) {
                    return simplifyErr(ite2.getCause() != null ? ite2.getCause() : ite2);
                }
            } catch (NoSuchMethodException ignored) {
                Method m2 = loader.getClass().getMethod("overrideConfig", int.class, PersistableBundle.class);
                try {
                    m2.invoke(loader, subId, pb);
                    if (pb != null && notes != null) notes.add("· 模式：直连兼容覆写 (API " + Build.VERSION.SDK_INT + ")");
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
            stepNotes.add("! [配置层] 存在滞留持久化覆写无法清除: " + s1Err);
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
                stepNotes.add("✓ [配置层] 检测到系统滞留持久化覆写，已通过两阶段运行时对冲彻底还原（覆写标记已清零）");
                LogStore.warn("Phase3B: legacy persistent override neutralized cleanly (2-stage)");
                return true;
            }
            invokeCarrierConfigOverride(context, subId, stage1, false, null);
            sleepQuiet(220);
        }
        stepNotes.add("✓ [配置层] 检测到系统滞留持久化覆写，已通过原值运行时对冲锁定还原");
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
        // 1. 优先通过当前已委派 Shell 权限的 TelephonyManager 直读物理 IMSI（无包名错配风险）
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
        // 2. 兜底直连 IPhoneSubInfo Binder（先本包名委派上下文，再 ShizukuBinderWrapper）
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
            if (raw == null) return "phone 服务未找到";
            Class<?> stub = Class.forName("com.android.internal.telephony.ITelephony$Stub");
            Object phone = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
            if (phone == null) return "ITelephony 接口为空";
            try {
                Method m = phone.getClass().getMethod(
                        "setCarrierTestOverride",
                        int.class,
                        String.class, String.class, String.class, String.class,
                        String.class, String.class, String.class, String.class, String.class);
                // 仅覆写 mccmnc / pnn / spn，绝不覆盖 imsi / iccid / gid / privilege / apn，确保通话短信稳定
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
        // 轮询阶段仅做零额外 IPC 的基础字段探测，避免高频冲击系统 Binder；结束后仅做 1 次完整审计回读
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
        if (t == null) return "未知错误";
        String m = t.getMessage();
        return (m != null && !m.isEmpty()) ? (t.getClass().getSimpleName() + ": " + m) : t.getClass().getSimpleName();
    }
}
