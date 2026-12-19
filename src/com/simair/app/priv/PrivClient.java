package com.simair.app.priv;

import android.app.IInstrumentationWatcher;
import android.app.IUiAutomationConnection;
import android.app.UiAutomationConnection;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import com.simair.app.core.AutoRestoreManager;
import com.simair.app.core.LogStore;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.core.SimInspector;
import com.simair.app.model.SimAuditInfo;
import com.simair.app.model.StealthResult;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * 双引擎零闪退提权客户端：
 * 1) Shizuku 通道：ActivityManager.INSTR_FLAG_NO_RESTART (0x8) 免重启借壳执行；
 * 2) 原生 Root 通道：su + 独立 UID 0 app_process 直连系统 Telephony / CarrierConfig 服务，
 *    完全不依赖 Shizuku，同样免重启、零闪退。
 */
public final class PrivClient {
    public static final String INSTRUMENTATION = "com.simair.app.priv.PrivInstrumentation";
    // ActivityManager.INSTR_FLAG_NO_RESTART = 1 << 3 = 8
    private static final int INSTR_FLAG_NO_RESTART = 8;
    private static final Object INSTR_LOCK = new Object();

    public enum ActiveChannel {
        NONE,
        ROOT,
        SHIZUKU
    }

    public static final class ChannelStatus {
        public final PrivMode selectedMode;
        public final ActiveChannel activeChannel;
        public final boolean shizukuBinderReady;
        public final boolean shizukuGranted;
        public final boolean suBinaryPresent;
        public final boolean rootGranted;
        public final String rootLabel;

        public ChannelStatus(
                PrivMode selectedMode,
                ActiveChannel activeChannel,
                boolean shizukuBinderReady,
                boolean shizukuGranted,
                boolean suBinaryPresent,
                boolean rootGranted,
                String rootLabel
        ) {
            this.selectedMode = selectedMode == null ? PrivMode.AUTO : selectedMode;
            this.activeChannel = activeChannel == null ? ActiveChannel.NONE : activeChannel;
            this.shizukuBinderReady = shizukuBinderReady;
            this.shizukuGranted = shizukuGranted;
            this.suBinaryPresent = suBinaryPresent;
            this.rootGranted = rootGranted;
            this.rootLabel = rootLabel == null ? "" : rootLabel;
        }

        public boolean isReady() {
            return activeChannel != ActiveChannel.NONE;
        }

        public boolean isRootActive() {
            return activeChannel == ActiveChannel.ROOT;
        }

        public boolean isShizukuActive() {
            return activeChannel == ActiveChannel.SHIZUKU;
        }

        public String activeShortLabel() {
            if (activeChannel == ActiveChannel.ROOT) return "原生 Root";
            if (activeChannel == ActiveChannel.SHIZUKU) return "Shizuku";
            return "未就绪";
        }
    }

    private PrivClient() {}

    public static void ensureHiddenApiBypass() {
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
        } catch (Throwable ignored) {}
    }

    /**
     * 综合探测 Shizuku 与原生 Root 状态，并按用户选定模式决定当前激活通道。
     */
    public static ChannelStatus inspectChannelStatus(
            Context context,
            boolean forceRootProbe,
            boolean interactiveRootProbe
    ) {
        PrivMode mode = context != null ? OriginBackupStore.getPrivMode(context) : PrivMode.AUTO;

        boolean shizukuBinder = false;
        boolean shizukuGranted = false;
        try {
            shizukuBinder = Shizuku.pingBinder();
            if (shizukuBinder) {
                shizukuGranted = Shizuku.checkSelfPermission() == 0;
            }
        } catch (Throwable ignored) {}

        boolean suPresent = RootShell.hasRootEnvironment(context);
        boolean rootGranted = false;
        if (interactiveRootProbe) {
            rootGranted = RootShell.checkRootAccess(context, true, true);
        } else if (mode == PrivMode.ROOT) {
            rootGranted = RootShell.checkRootAccess(context, forceRootProbe, false);
        } else if (mode == PrivMode.AUTO) {
            if (forceRootProbe || (context != null && OriginBackupStore.wasRootEverGranted(context))) {
                rootGranted = RootShell.checkRootAccess(context, forceRootProbe, false);
            } else {
                rootGranted = RootShell.isCachedGranted();
            }
        } else {
            rootGranted = RootShell.isCachedGranted();
        }

        String rootLabel = RootShell.getCachedSuLabel();
        if (rootLabel.isEmpty()) {
            rootLabel = RootShell.detectInstalledRootManager(context);
        }

        ActiveChannel active = ActiveChannel.NONE;
        if (mode == PrivMode.ROOT) {
            if (rootGranted) active = ActiveChannel.ROOT;
        } else if (mode == PrivMode.SHIZUKU) {
            if (shizukuBinder && shizukuGranted) active = ActiveChannel.SHIZUKU;
        } else {
            // AUTO：优先使用当前已就绪的通道（两者均就绪时若曾主动开启 Root 则优先 Root，否则 Shizuku）
            if (rootGranted && (!shizukuBinder || !shizukuGranted)) {
                active = ActiveChannel.ROOT;
            } else if (shizukuBinder && shizukuGranted) {
                active = ActiveChannel.SHIZUKU;
            } else if (rootGranted) {
                active = ActiveChannel.ROOT;
            }
        }

        return new ChannelStatus(
                mode,
                active,
                shizukuBinder,
                shizukuGranted,
                suPresent,
                rootGranted,
                rootLabel
        );
    }

    public static boolean isAnyChannelUsable(Context context) {
        return inspectChannelStatus(context, false, false).isReady();
    }

    /**
     * 完整测试原生 Root 通道（su 授权 + app_process UID 0 + 系统 Telephony Binder）。
     */
    public static StealthResult testRootChannel(Context context) {
        long t0 = System.currentTimeMillis();
        LogStore.init(context);
        boolean granted = RootShell.checkRootAccess(context, true, true);
        if (!granted) {
            long elapsed = System.currentTimeMillis() - t0;
            boolean hasRootEnv = RootShell.hasRootEnvironment(context);
            String mgr = RootShell.detectInstalledRootManager(context);
            boolean ksuOrAp = RootShell.isKernelSuOrApatch(context);
            String lastErr = RootShell.getLastErrorDetail();
            String summary;
            String detail;
            if (ksuOrAp) {
                summary = "检测到 " + (mgr.isEmpty() ? "KernelSU / APatch" : mgr) + "，请在管理器「超级用户」中手动开启 SIM Air 授权";
                detail = "诊断原因：" + (lastErr.isEmpty() ? "未获 uid=0 响应" : lastErr) + "\n\n"
                        + "KernelSU / SukiSU / APatch 不会像 Magisk 一样主动弹窗，请按以下步骤开启：\n"
                        + "1. 打开 " + (mgr.isEmpty() ? "KernelSU / APatch" : mgr) + " 管理器 → 进入「超级用户」列表；\n"
                        + "2. 搜索并开启「SIM Air」的超级用户开关（确认未勾选「卸载模块 / 隐藏 Root」）；\n"
                        + "3. 返回 SIM Air 再次点击「自检 Root 通道」即可直连。";
            } else if (hasRootEnv) {
                summary = "请在 " + (mgr.isEmpty() ? "Magisk / KernelSU / APatch" : mgr) + " 中允许 SIM Air 超级用户权限";
                detail = "诊断原因：" + (lastErr.isEmpty() ? "未获 uid=0 响应" : lastErr) + "\n\n"
                        + "排查建议：\n"
                        + "1. 确认已在 Root 管理器中授予 SIM Air 超级用户权限；\n"
                        + "2. 若使用 Magisk / Kitsune / Zygisk，请确认未将 SIM Air 加入「排除列表 (DenyList) / 隐藏 Root」；\n"
                        + "3. 若使用 KernelSU / APatch，请到「超级用户」页手动勾选启用。";
            } else {
                summary = "未检测到 Root 授权（如使用 KernelSU / APatch 请先在管理器中手动授权）";
                detail = "诊断原因：" + (lastErr.isEmpty() ? "未检测到 su 二进制且无已知 Root 管理器" : lastErr) + "\n\n"
                        + "提示：\n"
                        + "· KernelSU / APatch 默认对未授权 App 隐藏 su，需先在管理器中手动勾选 SIM Air；\n"
                        + "· 若设备未 Root，可改用 Shizuku / Shevery 免 Root 通道。";
            }
            return new StealthResult(
                    false,
                    false,
                    false,
                    -1,
                    "Root 授权未通过",
                    summary,
                    detail,
                    elapsed
            );
        }

        try {
            JSONObject req = new JSONObject();
            req.put("cmd", "ping");
            JSONObject resp = RootShell.callRootMain(context, req, 10_000L);
            long elapsed = System.currentTimeMillis() - t0;
            if (resp == null) {
                String err = RootShell.getLastErrorDetail();
                return new StealthResult(
                        false, false, false, -1,
                        "Root 特权进程未响应",
                        "已获得 su 权限，但 app_process 执行失败",
                        "失败详情：" + (err.isEmpty() ? "无 stderr 输出" : err) + "\n\n"
                                + "常见原因：\n"
                                + "1. Magisk 排除列表 / KernelSU「卸载模块」限制了访问 APK；\n"
                                + "2. SELinux 策略拦截 app_process 启动；\n"
                                + "可打开「运行日志与审计」查看完整日志。",
                        elapsed
                );
            }
            boolean ok = resp.optBoolean("ok", false);
            int uid = resp.optInt("uid", -1);
            boolean hasCarrier = resp.optBoolean("hasCarrierConfig", false);
            boolean hasPhone = resp.optBoolean("hasPhone", false);
            boolean hasIsub = resp.optBoolean("hasIsub", false);
            String mgr = RootShell.getCachedSuLabel();
            String summary = (mgr.isEmpty() ? "UID " + uid : mgr) + " · carrier=" + hasCarrier + " phone=" + hasPhone + " isub=" + hasIsub;
            String detail = "Root 通道端到端自检结果：\n"
                    + "· 权限身份：UID " + uid + (mgr.isEmpty() ? "" : (" (" + mgr + ")")) + "\n"
                    + "· CarrierConfig 服务：" + (hasCarrier ? "正常直连" : "不可用") + "\n"
                    + "· Telephony (phone) 服务：" + (hasPhone ? "正常直连" : "不可用") + "\n"
                    + "· Subscription (isub) 服务：" + (hasIsub ? "正常直连" : "不可用") + "\n"
                    + "· 执行耗时：" + elapsed + " ms";
            return new StealthResult(
                    ok,
                    false,
                    false,
                    -1,
                    ok ? "原生 Root 通道自检通过" : "Root 通道服务受限",
                    summary,
                    detail,
                    elapsed
            );
        } catch (Throwable t) {
            return new StealthResult(
                    false, false, false, -1,
                    "Root 通道测试异常",
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t),
                    System.currentTimeMillis() - t0
            );
        }
    }

    static Object activityManager() throws Exception {
        ensureHiddenApiBypass();
        IBinder raw = SimInspector.getSystemServiceBinder("activity");
        if (raw == null) {
            throw new IllegalStateException("系统 activity 服务不可用");
        }
        IBinder wrapped = new ShizukuBinderWrapper(raw);
        Class<?> stub = Class.forName("android.app.IActivityManager$Stub");
        Object am = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
        if (am == null) {
            throw new IllegalStateException("无法获取 IActivityManager");
        }
        return am;
    }

    public static StealthResult applyStealth(
            Context context,
            SimAuditInfo sim,
            String countryCode,
            String carrierName,
            String shortName,
            String mccMnc,
            boolean deepMode
    ) {
        long t0 = System.currentTimeMillis();
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (sim == null || sim.subId <= 0) {
            return new StealthResult(false, false, false, -1,
                    "未选择有效 SIM 卡", "请先选择需要掩埋的 SIM 卡槽", "", 0);
        }
        String iso = countryCode == null ? "" : countryCode.trim().toLowerCase(Locale.ROOT);
        if (iso.length() != 2 || !Character.isLetter(iso.charAt(0)) || !Character.isLetter(iso.charAt(1))) {
            return new StealthResult(false, false, false, sim.subId,
                    "国家码格式不正确", "请输入有效的 2 位字母 ISO 国家码（如 JP、US、GB）", "", 0);
        }
        String cleanMccMnc = mccMnc == null ? "" : mccMnc.trim();
        if (deepMode && !cleanMccMnc.isEmpty() && (!cleanMccMnc.matches("\\d{5,6}"))) {
            return new StealthResult(false, false, false, sim.subId,
                    "MCC/MNC 格式不正确", "深度模式下的 MCC+MNC 需为 5~6 位纯数字（如 44010、310260）", "", 0);
        }

        // 首次写入前自动备份原始卡信息，并刷新手动写入冷却窗口（同时解除该卡槽旧熔断），防止写入后系统 SIM_STATE_CHANGED 反向触发自动恢复循环
        OriginBackupStore.backupIfAbsent(context, sim);
        AutoRestoreManager.notifyManualApply(context, sim.subId);

        ChannelStatus ch = inspectChannelStatus(context, false, false);
        if (ch.isRootActive()) {
            try {
                return applyStealthViaRoot(context, sim, iso, carrierName, shortName, cleanMccMnc, deepMode, t0);
            } finally {
                AutoRestoreManager.notifyManualApply(context, sim.subId);
            }
        }
        if (!ch.isShizukuActive()) {
            return new StealthResult(false, false, false, sim.subId,
                    "提权通道未就绪",
                    ch.selectedMode == PrivMode.ROOT
                            ? "请先授予 Root 超级用户权限"
                            : "请先启动并授权 Shizuku，或切换至原生 Root 模式",
                    "",
                    System.currentTimeMillis() - t0);
        }

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_SET);
        args.putInt("subId", sim.subId);
        args.putInt("slotIndex", sim.slotIndex);
        args.putString("iso", iso);
        args.putString("carrier", carrierName == null ? "" : carrierName.trim());
        args.putString("shortName", shortName == null ? "" : shortName.trim());
        args.putString("mccMnc", cleanMccMnc);
        args.putBoolean("deepMode", deepMode);

        Bundle res;
        try {
            res = runInstrumentation(context, args);
        } finally {
            AutoRestoreManager.notifyManualApply(context, sim.subId);
        }
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err("Instrumentation 无回传结果 (sub=" + sim.subId + ")", null);
            return new StealthResult(false, false, false, sim.subId,
                    "应用失败", "提权执行未返回结果，请检查 Shizuku 状态", "请打开运行日志查看详情", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        String msg = res.getString("msg", ok ? "已应用" : "未知错误");
        String detail = res.getString("detail", "");
        boolean netUnchanged = res.getBoolean("networkNameUnchanged", false);
        String beforeNetName = res.getString("beforeNetName", "");
        String afterNetName = res.getString("afterNetName", "");
        String brandOverrideErr = res.getString("brandOverrideErr", "");
        String upperIso = iso.toUpperCase(Locale.ROOT);
        String targetLabel = upperIso + (carrierName != null && !carrierName.isEmpty() ? (" · " + carrierName) : "")
                + (deepMode && !cleanMccMnc.isEmpty() ? (" (" + cleanMccMnc + ")") : "");

        if (ok) {
            OriginBackupStore.saveLastChoice(context, sim.subId, upperIso, carrierName, shortName, cleanMccMnc);
            OriginBackupStore.saveActiveProfile(context, sim.subId, sim.slotIndex, upperIso, carrierName, shortName, cleanMccMnc, deepMode);
            String title = partial ? ("部分层已生效：" + targetLabel) : ("掩埋成功：" + targetLabel);
            return new StealthResult(true, partial, false, sim.subId, title, msg, detail, elapsed,
                    netUnchanged, beforeNetName, afterNetName, carrierName, brandOverrideErr);
        } else {
            return new StealthResult(false, false, false, sim.subId,
                    "掩埋失败：" + targetLabel, msg, detail, elapsed,
                    netUnchanged, beforeNetName, afterNetName, carrierName, brandOverrideErr);
        }
    }

    private static StealthResult applyStealthViaRoot(
            Context context,
            SimAuditInfo sim,
            String iso,
            String carrierName,
            String shortName,
            String cleanMccMnc,
            boolean deepMode,
            long t0
    ) {
        String carrier = carrierName == null ? "" : carrierName.trim();
        String sName = (shortName == null || shortName.trim().isEmpty()) ? carrier : shortName.trim();
        String upperIso = iso.toUpperCase(Locale.ROOT);
        String targetLabel = upperIso + (!carrier.isEmpty() ? (" · " + carrier) : "")
                + (deepMode && !cleanMccMnc.isEmpty() ? (" (" + cleanMccMnc + ")") : "");

        SimAuditInfo before = SimInspector.inspectSim(context, sim.slotIndex, sim.subId);
        LogStore.info("==== SIM Air [ROOT] 执行开始 action=SET sub=" + sim.subId + " slot=" + sim.slotIndex
                + " iso=" + iso + " carrier=" + carrier + " mccMnc=" + cleanMccMnc + " deep=" + deepMode + " ====");
        LogStore.audit("BEFORE " + before.toAuditLine());

        try {
            JSONObject req = new JSONObject();
            req.put("cmd", "set");
            req.put("subId", sim.subId);
            req.put("slotIndex", sim.slotIndex);
            req.put("iso", iso);
            req.put("carrier", carrier);
            req.put("shortName", sName);
            req.put("mccMnc", cleanMccMnc);
            req.put("deepMode", deepMode);
            req.put("currentNetOp", before.networkOperator);

            JSONObject resp = RootShell.callRootMain(context, req, 25_000L);
            if (resp == null) {
                long elapsed = System.currentTimeMillis() - t0;
                return new StealthResult(false, false, false, sim.subId,
                        "掩埋失败：" + targetLabel,
                        "Root 特权进程未返回结果，请检查超级用户授权状态",
                        "请打开运行日志查看 RootShell 详细输出",
                        elapsed);
            }

            boolean coreOk = resp.optBoolean("ok", false);
            boolean partial = resp.optBoolean("partial", false);
            int okLayers = resp.optInt("okLayers", 0);
            int totalLayers = resp.optInt("totalLayers", 0);
            String coreErr = resp.optString("coreErr", resp.optString("msg", "未知错误"));
            String brandOverrideErr = resp.optString("brandOverrideErr", "");
            List<String> notes = jsonArrayToList(resp.optJSONArray("notes"));
            for (String n : notes) {
                LogStore.info("[ROOT] " + n);
            }

            SimAuditInfo after = waitForRefreshFastThenFull(context, sim.slotIndex, sim.subId, PrivRunner.ACTION_SET, iso, cleanMccMnc, deepMode);
            LogStore.audit("AFTER  " + after.toAuditLine());
            long elapsed = System.currentTimeMillis() - t0;

            boolean netUnchanged = StealthResult.isNetworkNameUnchanged(
                    carrier, sName, before.networkOperatorName, after.networkOperatorName);
            String report = PrivRunner.buildSingleReport(sim.subId, notes, before, after, true);
            String msg = coreOk
                    ? ("Root 完成 " + okLayers + "/" + totalLayers + " 层 · SIM 隐蔽度 " + after.getSimStealthScore() + "/6")
                    : coreErr;

            if (coreOk) {
                LogStore.ok("==== SIM Air [ROOT] 执行成功 (" + okLayers + "/" + totalLayers + " 层, "
                        + elapsed + "ms, score=" + after.getSimStealthScore() + "/6) ====");
                OriginBackupStore.saveLastChoice(context, sim.subId, upperIso, carrier, sName, cleanMccMnc);
                OriginBackupStore.saveActiveProfile(context, sim.subId, sim.slotIndex, upperIso, carrier, sName, cleanMccMnc, deepMode);
                String title = partial ? ("部分层已生效：" + targetLabel) : ("掩埋成功：" + targetLabel);
                return new StealthResult(true, partial, false, sim.subId, title, msg, report, elapsed,
                        netUnchanged, before.networkOperatorName, after.networkOperatorName, carrier, brandOverrideErr);
            } else {
                LogStore.err("==== SIM Air [ROOT] 执行失败 (" + elapsed + "ms): " + coreErr + " ====", null);
                return new StealthResult(false, false, false, sim.subId,
                        "掩埋失败：" + targetLabel, msg, report, elapsed,
                        netUnchanged, before.networkOperatorName, after.networkOperatorName, carrier, brandOverrideErr);
            }
        } catch (Throwable t) {
            LogStore.err("Root 掩埋执行异常", t);
            return new StealthResult(false, false, false, sim.subId,
                    "掩埋失败：" + targetLabel,
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t),
                    System.currentTimeMillis() - t0);
        }
    }

    /**
     * 单次批量恢复多张 SIM 卡（供重启 / Shizuku 就绪 / Root 开机自动恢复使用）。
     */
    public static StealthResult applyStealthBatch(
            Context context,
            List<OriginBackupStore.ActiveProfile> targets,
            String trigger
    ) {
        long t0 = System.currentTimeMillis();
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (targets == null || targets.isEmpty()) {
            return new StealthResult(true, false, false, -1, "无需恢复", "当前所有守护卡槽均已生效", "", 0);
        }

        ChannelStatus ch = inspectChannelStatus(context, false, false);
        if (ch.isRootActive()) {
            return applyStealthBatchViaRoot(context, targets, trigger, t0);
        }
        if (!ch.isShizukuActive()) {
            return new StealthResult(false, false, false, -1,
                    "自动恢复失败", "提权通道尚未就绪", "", System.currentTimeMillis() - t0);
        }

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_BATCH_SET);
        args.putString("trigger", trigger == null ? "auto" : trigger);
        args.putInt("count", targets.size());
        for (int i = 0; i < targets.size(); i++) {
            OriginBackupStore.ActiveProfile p = targets.get(i);
            args.putInt("subId_" + i, p.subId);
            args.putInt("slotIndex_" + i, p.slotIndex);
            args.putString("iso_" + i, p.iso.toLowerCase(Locale.ROOT));
            args.putString("carrier_" + i, p.carrier);
            args.putString("shortName_" + i, p.shortName);
            args.putString("mccMnc_" + i, p.mccMnc);
            args.putBoolean("deepMode_" + i, p.deepMode);
        }

        Bundle res = runInstrumentation(context, args);
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err("批量自动恢复 Instrumentation 无回传结果 (trigger=" + trigger + ")", null);
            return new StealthResult(false, false, false, -1,
                    "自动恢复失败", "提权执行未返回结果，请检查 Shizuku 状态", "", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        int okCount = res.getInt("okCount", 0);
        int totalCount = res.getInt("totalCount", targets.size());
        String msg = res.getString("msg", ok ? "已自动恢复" : "自动恢复失败");
        String detail = res.getString("detail", "");
        String title = ok
                ? (partial ? ("已部分自动恢复 (" + okCount + "/" + totalCount + " 卡)") : ("已自动恢复重启前配置"))
                : "自动恢复失败";
        return new StealthResult(ok, partial, false, targets.get(0).subId, title, msg, detail, elapsed);
    }

    private static StealthResult applyStealthBatchViaRoot(
            Context context,
            List<OriginBackupStore.ActiveProfile> targets,
            String trigger,
            long t0
    ) {
        LogStore.info("==== SIM Air [ROOT] 自动恢复批处理开始 trigger=" + trigger + " count=" + targets.size() + " ====");
        try {
            List<SimAuditInfo> befores = new ArrayList<>();
            JSONArray arr = new JSONArray();
            for (OriginBackupStore.ActiveProfile p : targets) {
                SimAuditInfo b = SimInspector.inspectSimBasic(context, p.slotIndex, p.subId);
                befores.add(b);
                JSONObject item = new JSONObject();
                item.put("subId", p.subId);
                item.put("slotIndex", p.slotIndex);
                item.put("iso", p.iso.toLowerCase(Locale.ROOT));
                item.put("carrier", p.carrier);
                item.put("shortName", p.shortName);
                item.put("mccMnc", p.mccMnc);
                item.put("deepMode", p.deepMode);
                item.put("currentNetOp", b.networkOperator);
                arr.put(item);
            }

            JSONObject req = new JSONObject();
            req.put("cmd", "batch_set");
            req.put("trigger", trigger == null ? "auto" : trigger);
            req.put("targets", arr);

            JSONObject resp = RootShell.callRootMain(context, req, 28_000L);
            if (resp == null) {
                long elapsed = System.currentTimeMillis() - t0;
                return new StealthResult(false, false, false, targets.get(0).subId,
                        "自动恢复失败", "Root 特权进程未返回结果", "", elapsed);
            }

            boolean ok = resp.optBoolean("ok", false);
            boolean partial = resp.optBoolean("partial", false);
            int okCount = resp.optInt("okCount", 0);
            int totalCount = resp.optInt("totalCount", targets.size());
            String firstErr = resp.optString("firstErr", "自动恢复失败");
            JSONArray resArr = resp.optJSONArray("results");

            // 稍作等待并统一刷新全部卡槽
            try { Thread.sleep(350L); } catch (InterruptedException ignored) {}
            List<SimAuditInfo> afterList = SimInspector.scanAllSims(context);

            StringBuilder summarySb = new StringBuilder();
            StringBuilder detailSb = new StringBuilder();
            for (int i = 0; i < targets.size(); i++) {
                OriginBackupStore.ActiveProfile p = targets.get(i);
                SimAuditInfo after = findBySubId(afterList, p.subId);
                if (after == null) after = SimInspector.inspectSimBasic(context, p.slotIndex, p.subId);
                int score = after.getSimStealthScore();

                String simTag = "SIM" + (p.slotIndex + 1) + " " + p.iso
                        + (p.carrier.isEmpty() ? "" : ("·" + p.carrier)) + "(" + score + "/6)";
                if (summarySb.length() > 0) summarySb.append(" / ");
                summarySb.append(simTag);

                List<String> notes = new ArrayList<>();
                if (resArr != null && i < resArr.length()) {
                    JSONObject rItem = resArr.optJSONObject(i);
                    if (rItem != null) notes = jsonArrayToList(rItem.optJSONArray("notes"));
                }
                if (detailSb.length() > 0) detailSb.append("\n\n");
                detailSb.append("【SIM ").append(p.slotIndex + 1).append(" · sub=").append(p.subId).append("】\n")
                        .append(PrivRunner.buildSingleReport(p.subId, notes, befores.get(i), after, true));
            }

            long elapsed = System.currentTimeMillis() - t0;
            String title = ok
                    ? (partial ? ("已部分自动恢复 (" + okCount + "/" + totalCount + " 卡)") : ("已通过 Root 自动恢复配置"))
                    : "自动恢复失败";
            String msg = ok ? ("Root · " + summarySb) : firstErr;
            if (ok) {
                LogStore.ok("==== SIM Air [ROOT] 自动恢复完成 (" + okCount + "/" + totalCount + " 卡, " + elapsed + "ms): " + summarySb + " ====");
            } else {
                LogStore.err("==== SIM Air [ROOT] 自动恢复失败 (" + elapsed + "ms): " + firstErr + " ====", null);
            }
            return new StealthResult(ok, partial, false, targets.get(0).subId, title, msg, detailSb.toString().trim(), elapsed);
        } catch (Throwable t) {
            LogStore.err("Root 批量自动恢复异常", t);
            return new StealthResult(false, false, false, targets.get(0).subId,
                    "自动恢复失败", t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t), System.currentTimeMillis() - t0);
        }
    }

    public static StealthResult resetStealth(Context context, SimAuditInfo sim) {
        long t0 = System.currentTimeMillis();
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (sim == null || sim.subId <= 0) {
            return new StealthResult(false, false, true, -1,
                    "未选择有效 SIM 卡", "请先选择要还原的 SIM 卡槽", "", 0);
        }
        ChannelStatus ch = inspectChannelStatus(context, false, false);
        if (!ch.isRootActive() && !ch.isShizukuActive()) {
            return new StealthResult(false, false, true, sim.subId,
                    "还原失败",
                    ch.selectedMode == PrivMode.ROOT ? "请先授予 Root 权限" : "请先启动并授权 Shizuku",
                    "",
                    System.currentTimeMillis() - t0);
        }

        // 确认提权通道就绪后，再解除自动恢复守护并标记手动还原冷却窗口，避免失败时误删守护配置
        OriginBackupStore.clearActiveProfile(context, sim.subId);
        AutoRestoreManager.notifyManualReset(context, sim.subId);
        OriginBackupStore.OriginSnapshot backup = OriginBackupStore.getBackup(context, sim.subId);
        String lastIso = OriginBackupStore.getLastIso(context, sim.subId);
        String lastCarrier = OriginBackupStore.getLastCarrier(context, sim.subId);
        String lastMccMnc = OriginBackupStore.getLastMccMnc(context, sim.subId);

        if (ch.isRootActive()) {
            try {
                return resetStealthViaRoot(context, sim, backup, lastIso, lastCarrier, lastMccMnc, t0);
            } finally {
                AutoRestoreManager.notifyManualReset(context, sim.subId);
            }
        }

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_RESET);
        args.putInt("subId", sim.subId);
        args.putInt("slotIndex", sim.slotIndex);
        args.putString("origSimOp", backup.origSimOp);
        args.putString("origSimIso", backup.origSimIso);
        args.putString("origSimName", backup.origSimName);
        args.putString("origDisplayName", backup.origDisplayName);
        args.putString("origSubCarrier", backup.origSubCarrier);
        args.putString("origNetName", backup.origNetName);
        args.putString("origCarrierIdName", backup.origCarrierIdName);
        args.putString("lastIso", lastIso);
        args.putString("lastCarrier", lastCarrier);
        args.putString("lastMccMnc", lastMccMnc);

        Bundle res;
        try {
            res = runInstrumentation(context, args);
        } finally {
            AutoRestoreManager.notifyManualReset(context, sim.subId);
        }
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err("还原失败：Instrumentation 无回传结果 (sub=" + sim.subId + ")", null);
            return new StealthResult(false, false, true, sim.subId,
                    "还原失败", "提权执行未返回结果，请检查 Shizuku 状态", "", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        String msg = res.getString("msg", ok ? "已还原" : "还原失败");
        String detail = res.getString("detail", "");
        if (ok) {
            String title = partial
                    ? ("SIM " + sim.getSlotNumber() + " 还原部分生效")
                    : ("已还原 SIM " + sim.getSlotNumber() + " 原始配置");
            return new StealthResult(true, partial, true, sim.subId, title, msg, detail, elapsed);
        } else {
            return new StealthResult(false, false, true, sim.subId,
                    "还原失败 (SIM " + sim.getSlotNumber() + ")", msg, detail, elapsed);
        }
    }

    private static StealthResult resetStealthViaRoot(
            Context context,
            SimAuditInfo sim,
            OriginBackupStore.OriginSnapshot backup,
            String lastIso,
            String lastCarrier,
            String lastMccMnc,
            long t0
    ) {
        SimAuditInfo before = SimInspector.inspectSim(context, sim.slotIndex, sim.subId);
        LogStore.info("==== SIM Air [ROOT] 执行开始 action=RESET sub=" + sim.subId + " slot=" + sim.slotIndex + " ====");
        LogStore.audit("BEFORE " + before.toAuditLine());

        try {
            JSONObject req = new JSONObject();
            req.put("cmd", "reset");
            req.put("subId", sim.subId);
            req.put("slotIndex", sim.slotIndex);
            req.put("origSimOp", backup.origSimOp);
            req.put("origSimIso", backup.origSimIso);
            req.put("origSimName", backup.origSimName);
            req.put("origDisplayName", backup.origDisplayName);
            req.put("origSubCarrier", backup.origSubCarrier);
            req.put("origNetName", backup.origNetName);
            req.put("origCarrierIdName", backup.origCarrierIdName);
            req.put("lastIso", lastIso);
            req.put("lastCarrier", lastCarrier);
            req.put("lastMccMnc", lastMccMnc);
            req.put("beforeSimOp", before.simOperator);
            req.put("beforeSimIso", before.simCountryIso);
            req.put("beforeSimName", before.simOperatorName);
            req.put("beforeNetOp", before.networkOperator);
            req.put("beforeNetIso", before.networkCountryIso);
            req.put("beforeNetName", before.networkOperatorName);
            req.put("beforeOverrideCar", before.overrideCarrier);

            JSONObject resp = RootShell.callRootMain(context, req, 25_000L);
            if (resp == null) {
                long elapsed = System.currentTimeMillis() - t0;
                return new StealthResult(false, false, true, sim.subId,
                        "还原失败 (SIM " + sim.getSlotNumber() + ")",
                        "Root 特权进程未返回结果，请检查超级用户授权状态",
                        "",
                        elapsed);
            }

            boolean coreOk = resp.optBoolean("ok", false);
            boolean partial = resp.optBoolean("partial", false);
            int okLayers = resp.optInt("okLayers", 0);
            int totalLayers = resp.optInt("totalLayers", 0);
            String coreErr = resp.optString("coreErr", resp.optString("msg", "还原失败"));
            String restoreIso = resp.optString("restoreIso", "").trim();
            String restoreOp = resp.optString("restoreOp", "").trim();
            boolean neutralized = resp.optBoolean("neutralized", false);
            List<String> notes = jsonArrayToList(resp.optJSONArray("notes"));
            for (String n : notes) {
                LogStore.info("[ROOT] " + n);
            }

            SimAuditInfo after = waitForRefreshFastThenFull(
                    context, sim.slotIndex, sim.subId, PrivRunner.ACTION_RESET,
                    restoreIso, restoreOp, !restoreOp.isEmpty());
            LogStore.audit("AFTER  " + after.toAuditLine());
            long elapsed = System.currentTimeMillis() - t0;

            boolean isoVerified = restoreIso.isEmpty() || restoreIso.equalsIgnoreCase(after.simCountryIso);
            boolean opVerified = restoreOp.isEmpty() || restoreOp.equals(after.simOperator);
            boolean ovStillForeign = !after.overrideIso.isEmpty()
                    && !restoreIso.isEmpty()
                    && !after.overrideIso.equalsIgnoreCase(restoreIso);
            if (!isoVerified) {
                notes.add("! [国家码校验] 当前国家码仍为 " + (after.simCountryIso.isEmpty() ? "—" : after.simCountryIso)
                        + "（期望 " + restoreIso.toUpperCase(Locale.ROOT)
                        + "），请开关飞行模式 3 秒或重启手机以强制刷新基带缓存");
            } else if (!restoreIso.isEmpty()) {
                notes.add("✓ [国家码校验] SIM 国家码已确认恢复为 " + after.simCountryIso.toUpperCase(Locale.ROOT));
            }
            if (!opVerified) {
                notes.add("! [编码校验] 当前 SIM 编码仍为 " + (after.simOperator.isEmpty() ? "—" : after.simOperator)
                        + "（期望 " + restoreOp + "）");
            }

            if (coreOk && isoVerified && opVerified && !after.hasOverride()) {
                OriginBackupStore.saveVerifiedOrigin(
                        context, sim.subId,
                        after.simOperator, after.simCountryIso,
                        after.simOperatorName, after.subDisplayName);
            } else if (coreOk && isoVerified && !after.hasOverride()) {
                OriginBackupStore.backupIfAbsent(context, after);
            }

            boolean coreVerified = coreOk && isoVerified && opVerified && !ovStillForeign;
            boolean finalPartial = coreOk && (!isoVerified || !opVerified || ovStillForeign);
            String report = PrivRunner.buildSingleReport(sim.subId, notes, before, after, true);
            String msg;
            if (!coreOk) {
                msg = coreErr;
            } else if (!isoVerified) {
                msg = "Root 覆写已清，但国家码仍为 " + after.simCountryIso.toUpperCase(Locale.ROOT) + "（建议开关飞行模式 3 秒）";
            } else {
                msg = "Root 国家码已恢复 " + after.simCountryIso.toUpperCase(Locale.ROOT)
                        + " · 完成 " + okLayers + "/" + totalLayers + " 层"
                        + (neutralized ? "（已对冲系统残留）" : "");
            }

            if (coreOk) {
                String title = finalPartial
                        ? ("SIM " + sim.getSlotNumber() + " 还原部分生效")
                        : ("已还原 SIM " + sim.getSlotNumber() + " 原始配置");
                if (coreVerified) {
                    LogStore.ok("==== SIM Air [ROOT] 还原完成 (" + okLayers + "/" + totalLayers + " 层, iso="
                            + after.simCountryIso + ", " + elapsed + "ms) ====");
                } else {
                    LogStore.warn("==== SIM Air [ROOT] 还原部分生效 (" + okLayers + "/" + totalLayers + " 层, iso="
                            + after.simCountryIso + " != " + restoreIso + ", ovIso=" + after.overrideIso + ", " + elapsed + "ms) ====");
                }
                return new StealthResult(true, finalPartial, true, sim.subId, title, msg, report, elapsed);
            } else {
                LogStore.err("==== SIM Air [ROOT] 还原失败 (" + elapsed + "ms): " + coreErr + " ====", null);
                return new StealthResult(false, false, true, sim.subId,
                        "还原失败 (SIM " + sim.getSlotNumber() + ")", msg, report, elapsed);
            }
        } catch (Throwable t) {
            LogStore.err("Root 还原执行异常", t);
            return new StealthResult(false, false, true, sim.subId,
                    "还原失败 (SIM " + sim.getSlotNumber() + ")",
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t),
                    System.currentTimeMillis() - t0);
        }
    }

    /**
     * Root 模式下先用零开销 TelephonyManager 快速轮询等待系统刷新，确认生效后再做 1 次完整 Root 审计回读，
     * 避免轮询循环里反复 fork su。
     */
    private static SimAuditInfo waitForRefreshFastThenFull(
            Context context,
            int slotIndex,
            int subId,
            int action,
            String targetIso,
            String targetMccMnc,
            boolean deepMode
    ) {
        int maxAttempts = (action == PrivRunner.ACTION_RESET) ? 14 : 10;
        for (int i = 0; i < maxAttempts; i++) {
            try { Thread.sleep(150L); } catch (InterruptedException ignored) {}
            SimAuditInfo quick = SimInspector.inspectSimBasic(context, slotIndex, subId);
            boolean isoMatch = targetIso == null || targetIso.isEmpty()
                    || targetIso.equalsIgnoreCase(quick.simCountryIso);
            boolean opMatch = !deepMode || targetMccMnc == null || targetMccMnc.isEmpty()
                    || targetMccMnc.equals(quick.simOperator);
            if (isoMatch && opMatch) {
                if (action == PrivRunner.ACTION_RESET) {
                    try { Thread.sleep(150L); } catch (InterruptedException ignored) {}
                }
                break;
            }
        }
        return SimInspector.inspectSim(context, slotIndex, subId);
    }

    private static SimAuditInfo findBySubId(List<SimAuditInfo> list, int subId) {
        if (list == null) return null;
        for (SimAuditInfo s : list) {
            if (s != null && s.subId == subId) return s;
        }
        return null;
    }

    private static List<String> jsonArrayToList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static Bundle runInstrumentation(Context context, Bundle args) {
        synchronized (INSTR_LOCK) {
            final CountDownLatch latch = new CountDownLatch(1);
            final Bundle[] holder = new Bundle[1];

            IInstrumentationWatcher watcher = new IInstrumentationWatcher.Stub() {
                @Override
                public void instrumentationStatus(ComponentName name, int resultCode, Bundle results) {}

                @Override
                public void instrumentationFinished(ComponentName name, int resultCode, Bundle results) {
                    holder[0] = results;
                    latch.countDown();
                }
            };

            try {
                Object am = activityManager();
                Method startInstr = am.getClass().getMethod(
                        "startInstrumentation",
                        ComponentName.class,
                        String.class,
                        int.class,
                        Bundle.class,
                        IInstrumentationWatcher.class,
                        IUiAutomationConnection.class,
                        int.class,
                        String.class
                );
                ComponentName cn = new ComponentName(context.getPackageName(), INSTRUMENTATION);
                UiAutomationConnection uac = new UiAutomationConnection();
                int userId = Process.myUid() / 100000;

                // 优先使用 INSTR_FLAG_NO_RESTART (8)：完全不杀宿主进程，零闪退零重启！
                boolean started = Boolean.TRUE.equals(
                        startInstr.invoke(am, cn, null, INSTR_FLAG_NO_RESTART, args, watcher, uac, userId, null));
                if (!started) {
                    LogStore.warn("INSTR_FLAG_NO_RESTART 被系统拒绝，尝试回退普通模式 (flags=0)");
                    started = Boolean.TRUE.equals(
                            startInstr.invoke(am, cn, null, 0, args, watcher, new UiAutomationConnection(), userId, null));
                }
                if (!started) {
                    Bundle err = new Bundle();
                    err.putBoolean("ok", false);
                    err.putString("msg", "startInstrumentation 被系统拒绝（请确认 Shizuku 正常运行并已授权）");
                    return err;
                }

                if (!latch.await(25L, TimeUnit.SECONDS)) {
                    Bundle err = new Bundle();
                    err.putBoolean("ok", false);
                    err.putString("msg", "执行超时 (25s)，请检查 Shizuku 服务状态");
                    return err;
                }
                // 留 120ms 给 AMS 完成 ActiveInstrumentation 清理，防止背靠背调用竞态
                try { Thread.sleep(120L); } catch (InterruptedException ignored) {}
                return holder[0];
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                LogStore.err("startInstrumentation 调用失败", cause);
                Bundle err = new Bundle();
                err.putBoolean("ok", false);
                err.putString("msg", cause.getClass().getSimpleName() + ": " + cause.getMessage());
                err.putString("detail", String.valueOf(cause));
                return err;
            }
        }
    }
}
