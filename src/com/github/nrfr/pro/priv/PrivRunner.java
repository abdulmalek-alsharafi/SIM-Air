package com.github.nrfr.pro.priv;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.Process;
import android.telephony.CarrierConfigManager;
import com.github.nrfr.pro.core.LogStore;
import com.github.nrfr.pro.core.SimInspector;
import com.github.nrfr.pro.model.SimAuditInfo;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import rikka.shizuku.Shizuku;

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
            String origSimName = strArg(args, "origSimName");
            String origDisplayName = strArg(args, "origDisplayName");

            LogStore.info("==== NRFR PRO 执行开始 action=" + (action == ACTION_RESET ? "RESET" : "SET")
                    + " sub=" + subId + " slot=" + slotIndex
                    + " iso=" + iso + " carrier=" + carrier
                    + " mccMnc=" + mccMnc + " deep=" + deepMode + " ====");

            if (action == ACTION_RESET) {
                return runSingleReset(context, subId, slotIndex, origSimOp, origSimName, origDisplayName, startMs);
            } else {
                SingleApplyOutcome outcome = applyOneSim(context, subId, slotIndex, iso, carrier, shortName, mccMnc, deepMode);
                boolean overallOk = outcome.coreOk;
                boolean partial = overallOk && (outcome.okLayers < outcome.totalLayers);
                long elapsed = System.currentTimeMillis() - startMs;

                String report = buildSingleReport(subId, outcome.notes, outcome.before, outcome.after);
                out.putBoolean("ok", overallOk);
                out.putBoolean("partial", partial);
                out.putInt("okLayers", outcome.okLayers);
                out.putInt("totalLayers", outcome.totalLayers);
                out.putInt("afterScore", outcome.after.getSimStealthScore());
                out.putLong("elapsedMs", elapsed);
                out.putString("msg", overallOk
                        ? ("完成 " + outcome.okLayers + "/" + outcome.totalLayers + " 层 · SIM 隐蔽度 " + outcome.after.getSimStealthScore() + "/6")
                        : (outcome.coreErr != null ? outcome.coreErr : "未知错误"));
                out.putString("detail", report);

                if (overallOk) {
                    LogStore.ok("==== NRFR PRO 执行成功 (" + outcome.okLayers + "/" + outcome.totalLayers + " 层, "
                            + elapsed + "ms, score=" + outcome.after.getSimStealthScore() + "/6) ====");
                } else {
                    LogStore.err("==== NRFR PRO 执行失败 (" + elapsed + "ms): " + outcome.coreErr + " ====", null);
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
        LogStore.info("==== NRFR PRO 自动恢复批处理开始 trigger=" + trigger + " count=" + count + " ====");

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
            LogStore.ok("==== NRFR PRO 自动恢复完成 (" + okSims + "/" + count + " 卡, " + elapsed + "ms): " + summarySb + " ====");
        } else {
            LogStore.err("==== NRFR PRO 自动恢复失败 (" + elapsed + "ms): " + firstErr + " ====", null);
        }
        return out;
    }

    private static SingleApplyOutcome applyOneSim(
            Context context, int subId, int slotIndex,
            String iso, String carrier, String shortName, String mccMnc, boolean deepMode
    ) {
        SingleApplyOutcome r = new SingleApplyOutcome();
        r.before = SimInspector.inspectSim(context, slotIndex, subId);
        LogStore.audit("BEFORE " + r.before.toAuditLine());

        // Layer 1: 深度模式覆写 SIM MCC/MNC/PNN/SPN -> 改写 getSimOperator() & CarrierId!
        if (deepMode && mccMnc.length() >= 5 && mccMnc.length() <= 6) {
            r.totalLayers++;
            String l1Err = invokeCarrierTestOverride(subId, mccMnc, carrier, carrier);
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
        r.totalLayers++;
        PersistableBundle pb = buildStealthCarrierConfig(iso, carrier, shortName, mccMnc, r.before.networkOperator);
        String l2Err = invokeCarrierConfigOverride(context, subId, pb, r.notes);
        if (l2Err == null) {
            r.coreOk = true;
            r.okLayers++;
            r.notes.add("✓ [配置层] CarrierConfig 全维度覆写 (" + pb.size() + " 项键) 已生效");
            LogStore.ok("Layer2(CarrierConfig) OK keys=" + pb.size());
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
        LogStore.audit("AFTER  " + r.after.toAuditLine());
        return r;
    }

    private static Bundle runSingleReset(
            Context context, int subId, int slotIndex,
            String origSimOp, String origSimName, String origDisplayName, long startMs
    ) {
        Bundle out = new Bundle();
        SimAuditInfo before = SimInspector.inspectSim(context, slotIndex, subId);
        LogStore.audit("BEFORE " + before.toAuditLine());

        List<String> stepNotes = new ArrayList<>();
        int okLayers = 0;
        int totalLayers = 0;
        boolean coreCarrierConfigOk = false;
        String coreErr = null;

        // 1. 恢复 SIM MCC/MNC & SPN (若曾被深度覆写)
        if (!origSimOp.isEmpty() || !before.simOperator.equals(origSimOp)) {
            totalLayers++;
            String restoreOp = !origSimOp.isEmpty() ? origSimOp : null;
            String restoreName = !origSimName.isEmpty() ? origSimName : null;
            if (restoreOp != null) {
                String r1 = invokeCarrierTestOverride(subId, restoreOp, null, restoreName);
                if (r1 == null) {
                    okLayers++;
                    stepNotes.add("✓ SIM 底层编码 (MCC/MNC) 已恢复: " + restoreOp);
                    LogStore.ok("Layer1(Reset CarrierTestOverride) -> " + restoreOp);
                    sleepQuiet(220);
                } else {
                    stepNotes.add("! SIM 底层编码恢复受限: " + r1);
                    LogStore.warn("Layer1(Reset CarrierTestOverride) skipped: " + r1);
                }
            }
        }

        // 2. 清空 CarrierConfig 覆写
        totalLayers++;
        String ccErr = invokeCarrierConfigOverride(context, subId, null, stepNotes);
        if (ccErr == null) {
            coreCarrierConfigOk = true;
            okLayers++;
            stepNotes.add("✓ CarrierConfig 覆盖已全部清空");
            LogStore.ok("Layer2(Reset CarrierConfig) OK");
        } else {
            coreErr = ccErr;
            stepNotes.add("✗ CarrierConfig 清空失败: " + ccErr);
            LogStore.err("Layer2(Reset CarrierConfig) failed: " + ccErr, null);
        }

        // 3. 清除 OperatorBrandOverride
        totalLayers++;
        String brandErr = invokeOperatorBrandOverride(subId, null);
        if (brandErr == null) {
            okLayers++;
            stepNotes.add("✓ 运营商显示品牌覆盖已清除");
            LogStore.ok("Layer3(Reset BrandOverride) OK");
        } else {
            stepNotes.add("· 品牌覆盖清除跳过: " + brandErr);
            LogStore.warn("Layer3(Reset BrandOverride): " + brandErr);
        }

        // 4. 恢复 Subscription DisplayName
        if (!origDisplayName.isEmpty()) {
            totalLayers++;
            String dispErr = invokeSetSubDisplayName(subId, origDisplayName);
            if (dispErr == null) {
                okLayers++;
                stepNotes.add("✓ SIM 卡显示名已恢复: " + origDisplayName);
                LogStore.ok("Layer4(Reset DisplayName) -> " + origDisplayName);
            } else {
                stepNotes.add("· SIM 卡显示名恢复跳过: " + dispErr);
                LogStore.warn("Layer4(Reset DisplayName): " + dispErr);
            }
        }

        SimAuditInfo after = waitForRefresh(context, slotIndex, subId, ACTION_RESET, "", "", false);
        LogStore.audit("AFTER  " + after.toAuditLine());

        boolean overallOk = coreCarrierConfigOk;
        boolean partial = overallOk && (okLayers < totalLayers);
        long elapsed = System.currentTimeMillis() - startMs;

        out.putBoolean("ok", overallOk);
        out.putBoolean("partial", partial);
        out.putInt("okLayers", okLayers);
        out.putInt("totalLayers", totalLayers);
        out.putInt("afterScore", after.getSimStealthScore());
        out.putLong("elapsedMs", elapsed);
        out.putString("msg", overallOk
                ? ("完成 " + okLayers + "/" + totalLayers + " 层 · SIM 隐蔽度 " + after.getSimStealthScore() + "/6")
                : (coreErr != null ? coreErr : "未知错误"));
        out.putString("detail", buildSingleReport(subId, stepNotes, before, after));

        if (overallOk) {
            LogStore.ok("==== NRFR PRO 还原成功 (" + okLayers + "/" + totalLayers + " 层, " + elapsed + "ms) ====");
        } else {
            LogStore.err("==== NRFR PRO 还原失败 (" + elapsed + "ms): " + coreErr + " ====", null);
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
            pb.putBoolean("carrier_name_override_bool", true);
            pb.putString("carrier_name_string", carrier);
            pb.putBoolean("carrier_name_plmn_override_bool", true);
            pb.putBoolean("enable_carrier_display_name_resolver_bool", true);
            // 0 = 不强制显示真实 PLMN，优先展示覆盖的 SPN/PNN
            pb.putInt("spn_display_condition_override_int", 0);
            pb.putStringArray("pnn_override_string_array", new String[]{carrier + "," + sName});

            // OPL 格式严格遵循 CarrierConfigEfData.getOperatorPlmnList: "PLMN,lacStart(十进制),lacEnd(十进制),pnnIndex(1-based)"
            List<String> oplList = new ArrayList<>();
            for (String plmn : plmnSet) {
                oplList.add(plmn + ",0,65534,1");
            }
            pb.putStringArray("opl_override_opl_string_array", oplList.toArray(new String[0]));

            // Wi-Fi Calling & CDMA 显示名同步覆盖
            pb.putBoolean("wfc_spn_override_bool", true);
            pb.putBoolean("wfc_carrier_name_override_by_pnn_bool", true);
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

    private static String invokeCarrierConfigOverride(Context context, int subId, PersistableBundle pb, List<String> notes) {
        try {
            CarrierConfigManager ccm = (CarrierConfigManager) context.getSystemService(Context.CARRIER_CONFIG_SERVICE);
            if (ccm == null) return "CarrierConfigManager 不可用";
            Method overrideMethod = CarrierConfigManager.class.getDeclaredMethod(
                    "overrideConfig", int.class, PersistableBundle.class, boolean.class);
            overrideMethod.setAccessible(true);

            // Android 14+ user build 上 persistent=true 仅限系统应用，先试 persistent=true，被拒则自动切 persistent=false
            try {
                overrideMethod.invoke(ccm, subId, pb, true);
                if (pb != null) notes.add("· 模式：持久化覆写 (重启保留)");
                return null;
            } catch (InvocationTargetException ite) {
                Throwable cause = ite.getCause() != null ? ite.getCause() : ite;
                LogStore.info("persistent=true 被系统策略拒绝，自动切换运行时覆写: " + cause.getMessage());
                try {
                    overrideMethod.invoke(ccm, subId, pb, false);
                    if (pb != null) notes.add("· 模式：运行时覆写（Android " + Build.VERSION.RELEASE + " 系统策略限制，已由重启自动恢复引擎接管）");
                    return null;
                } catch (InvocationTargetException ite2) {
                    return simplifyErr(ite2.getCause() != null ? ite2.getCause() : ite2);
                }
            }
        } catch (Throwable t) {
            return simplifyErr(t);
        }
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
            // 仅覆写 mccmnc / pnn / spn，绝不覆盖 imsi / iccid / gid / privilege / apn，确保通话短信稳定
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
            // NAME_SOURCE_USER_INPUT = 2
            Method m = isub.getClass().getMethod("setDisplayNameUsingSrc", String.class, int.class, int.class);
            m.invoke(isub, displayName, subId, 2);
            return null;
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
        SimAuditInfo latest = SimInspector.inspectSim(context, slotIndex, subId);
        for (int i = 0; i < 10; i++) {
            sleepQuiet(150);
            latest = SimInspector.inspectSim(context, slotIndex, subId);
            if (action == ACTION_RESET) {
                if (!latest.hasOverride()) {
                    sleepQuiet(150);
                    return SimInspector.inspectSim(context, slotIndex, subId);
                }
            } else {
                boolean isoMatch = targetIso.isEmpty() || targetIso.equalsIgnoreCase(latest.simCountryIso);
                boolean opMatch = !deepMode || targetMccMnc.isEmpty() || targetMccMnc.equals(latest.simOperator);
                if (isoMatch && opMatch) {
                    return latest;
                }
            }
        }
        return latest;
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
