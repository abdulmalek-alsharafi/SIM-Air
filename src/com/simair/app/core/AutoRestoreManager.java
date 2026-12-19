package com.simair.app.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import com.simair.app.MainActivity;
import com.simair.app.R;
import com.simair.app.model.SimAuditInfo;
import com.simair.app.model.StealthResult;
import com.simair.app.priv.PrivClient;
import com.simair.app.priv.PrivMode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import rikka.shizuku.Shizuku;

/**
 * 重启 / Shizuku 重连 / 飞行模式恢复 多通道无感自动恢复引擎。
 *
 * 工作原则：
 * 1) 严格幂等：仅当检测到已守护 SIM 的当前系统值已漂移/回退（如重启清空）时才触发写入；
 * 2) 单飞防抖：AtomicBoolean 互斥 + 冷却间隔，杜绝任何广播循环或重复提权；
 * 3) 批处理合并：双卡同一次 Instrumentation 一次恢复，零竞态；
 * 4) 零常驻耗电：开机若 Shizuku 尚未就绪，仅通过系统 JobScheduler 预约延时/Wi-Fi 触发一次。
 */
public final class AutoRestoreManager {
    public static final String CHANNEL_ID = "simair_auto_restore";
    private static final int NOTIF_ID = 2300;
    public static final int JOB_ID_DELAYED = 2301;
    public static final int JOB_ID_WIFI = 2302;
    public static final String EXTRA_FROM_NOTIFICATION = "extra_from_notification";

    private static final String GUARD_PREFS = "simair_auto_restore_guard";
    private static final String KEY_LAST_RUN_BOOT = "last_run_boot";
    private static final String KEY_LAST_RUN_ELAPSED = "last_run_elapsed";
    private static final String KEY_LAST_MANUAL_BOOT = "last_manual_boot";
    private static final String KEY_LAST_MANUAL_ELAPSED = "last_manual_elapsed";
    private static final String KEY_TRIPPED_PREFIX = "tripped_boot_sub_";
    private static final String KEY_ATTEMPT_BOOT_PREFIX = "attempt_boot_sub_";
    private static final String KEY_ATTEMPT_CNT_PREFIX = "attempt_cnt_sub_";

    private static final long MIN_COOLDOWN_MS = 30_000L;
    private static final long MANUAL_COOLDOWN_MS = 45_000L;
    private static final int MAX_AUTO_ATTEMPTS_PER_BOOT = 2;

    private static final ExecutorService BG = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile long lastRunElapsedMs = 0L;
    private static volatile long lastManualActionElapsedMs = 0L;

    public static void notifyManualReset() {
        lastManualActionElapsedMs = SystemClock.elapsedRealtime();
    }

    public static void notifyManualReset(Context context, int subId) {
        recordManualAction(context, subId);
    }

    public static void notifyManualApply(Context context, int subId) {
        recordManualAction(context, subId);
    }

    private static void recordManualAction(Context context, int subId) {
        long now = SystemClock.elapsedRealtime();
        lastManualActionElapsedMs = now;
        if (context == null) return;
        try {
            Context appCtx = context.getApplicationContext();
            if (!OriginBackupStore.isStorageUnlocked(appCtx)) return;
            SharedPreferences.Editor ed = guardPrefs(appCtx).edit();
            ed.putString(KEY_LAST_MANUAL_BOOT, getBootToken(appCtx));
            ed.putLong(KEY_LAST_MANUAL_ELAPSED, now);
            if (subId > 0) {
                ed.remove(KEY_TRIPPED_PREFIX + subId);
                ed.remove(KEY_ATTEMPT_BOOT_PREFIX + subId);
                ed.remove(KEY_ATTEMPT_CNT_PREFIX + subId);
            }
            ed.apply();
        } catch (Throwable ignored) {}
    }

    public static boolean isCircuitTripped(Context context, int subId) {
        if (context == null || subId <= 0) return false;
        try {
            Context appCtx = context.getApplicationContext();
            if (!OriginBackupStore.isStorageUnlocked(appCtx)) return false;
            SharedPreferences sp = guardPrefs(appCtx);
            String boot = getBootToken(appCtx);
            if (boot.equals(sp.getString(KEY_TRIPPED_PREFIX + subId, ""))) {
                return true;
            }
            if (boot.equals(sp.getString(KEY_ATTEMPT_BOOT_PREFIX + subId, ""))) {
                int attempts = sp.getInt(KEY_ATTEMPT_CNT_PREFIX + subId, 0);
                if (attempts >= MAX_AUTO_ATTEMPTS_PER_BOOT) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean isInCooldown(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (lastManualActionElapsedMs > 0L && (now - lastManualActionElapsedMs) < MANUAL_COOLDOWN_MS) {
            return true;
        }
        if (lastRunElapsedMs > 0L && (now - lastRunElapsedMs) < MIN_COOLDOWN_MS) {
            return true;
        }
        if (context == null) return false;
        try {
            Context appCtx = context.getApplicationContext();
            if (!OriginBackupStore.isStorageUnlocked(appCtx)) return false;
            SharedPreferences sp = guardPrefs(appCtx);
            String boot = getBootToken(appCtx);
            if (boot.equals(sp.getString(KEY_LAST_MANUAL_BOOT, ""))) {
                long saved = sp.getLong(KEY_LAST_MANUAL_ELAPSED, 0L);
                if (saved > 0L && now >= saved && (now - saved) < MANUAL_COOLDOWN_MS) {
                    return true;
                }
            }
            if (boot.equals(sp.getString(KEY_LAST_RUN_BOOT, ""))) {
                long saved = sp.getLong(KEY_LAST_RUN_ELAPSED, 0L);
                if (saved > 0L && now >= saved && (now - saved) < MIN_COOLDOWN_MS) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /**
     * 广播前置门禁：在冷却期、已有任务在跑、或全部守护卡槽本轮均已熔断时直接拦截，零后台线程开销。
     */
    public static boolean shouldAcceptBackgroundBroadcast(Context context, String trigger) {
        if (context == null) return false;
        if (RUNNING.get()) return false;
        if (isInCooldown(context)) return false;
        List<OriginBackupStore.ActiveProfile> profiles = OriginBackupStore.getAllActiveProfiles(context);
        if (profiles.isEmpty()) return false;
        for (OriginBackupStore.ActiveProfile p : profiles) {
            if (!isCircuitTripped(context, p.subId)) {
                return true;
            }
        }
        return false;
    }

    private static void markAutoRunFinished(Context context) {
        long now = SystemClock.elapsedRealtime();
        lastRunElapsedMs = now;
        if (context == null) return;
        try {
            Context appCtx = context.getApplicationContext();
            if (!OriginBackupStore.isStorageUnlocked(appCtx)) return;
            guardPrefs(appCtx).edit()
                    .putString(KEY_LAST_RUN_BOOT, getBootToken(appCtx))
                    .putLong(KEY_LAST_RUN_ELAPSED, now)
                    .apply();
        } catch (Throwable ignored) {}
    }

    private static int incrementBootAttempt(Context context, int subId) {
        if (context == null || subId <= 0) return 1;
        try {
            Context appCtx = context.getApplicationContext();
            if (!OriginBackupStore.isStorageUnlocked(appCtx)) return 1;
            SharedPreferences sp = guardPrefs(appCtx);
            String boot = getBootToken(appCtx);
            int cur = boot.equals(sp.getString(KEY_ATTEMPT_BOOT_PREFIX + subId, ""))
                    ? sp.getInt(KEY_ATTEMPT_CNT_PREFIX + subId, 0) : 0;
            int next = cur + 1;
            sp.edit()
                    .putString(KEY_ATTEMPT_BOOT_PREFIX + subId, boot)
                    .putInt(KEY_ATTEMPT_CNT_PREFIX + subId, next)
                    .apply();
            return next;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    private static void tripCircuitForBoot(Context context, int subId) {
        if (context == null || subId <= 0) return;
        try {
            Context appCtx = context.getApplicationContext();
            if (!OriginBackupStore.isStorageUnlocked(appCtx)) return;
            guardPrefs(appCtx).edit()
                    .putString(KEY_TRIPPED_PREFIX + subId, getBootToken(appCtx))
                    .apply();
        } catch (Throwable ignored) {}
    }

    private static void clearCircuitForProfiles(Context context, List<OriginBackupStore.ActiveProfile> profiles) {
        if (context == null || profiles == null || profiles.isEmpty()) return;
        try {
            Context appCtx = context.getApplicationContext();
            if (!OriginBackupStore.isStorageUnlocked(appCtx)) return;
            SharedPreferences.Editor ed = guardPrefs(appCtx).edit();
            for (OriginBackupStore.ActiveProfile p : profiles) {
                if (p != null && p.subId > 0) {
                    ed.remove(KEY_TRIPPED_PREFIX + p.subId);
                    ed.remove(KEY_ATTEMPT_BOOT_PREFIX + p.subId);
                    ed.remove(KEY_ATTEMPT_CNT_PREFIX + p.subId);
                }
            }
            ed.apply();
        } catch (Throwable ignored) {}
    }

    private static SharedPreferences guardPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE);
    }

    private static String getBootToken(Context context) {
        try {
            int bc = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            if (bc >= 0) {
                return "bc_" + bc;
            }
        } catch (Throwable ignored) {}
        long approxBootMin = Math.max(0L, (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L);
        return "bt_" + approxBootMin;
    }

    public interface AutoRestoreListener {
        void onAutoRestoreCompleted(StealthResult result, String trigger);
    }

    private static final CopyOnWriteArrayList<AutoRestoreListener> LISTENERS = new CopyOnWriteArrayList<>();

    public static final class RunOutcome {
        public static final int STATUS_SKIPPED_DISABLED = 0;
        public static final int STATUS_SKIPPED_NO_PROFILES = 1;
        public static final int STATUS_SKIPPED_BUSY_OR_COOLDOWN = 2;
        public static final int STATUS_WAITING_SHIZUKU = 3;
        public static final int STATUS_ALREADY_CLEAN = 4;
        public static final int STATUS_RESTORED_OK = 5;
        public static final int STATUS_RESTORE_FAILED = 6;
        public static final int STATUS_NO_SIM_READY = 7;
        public static final int STATUS_CIRCUIT_TRIPPED = 8;

        public final int status;
        public final StealthResult result;

        public RunOutcome(int status, StealthResult result) {
            this.status = status;
            this.result = result;
        }
    }

    private AutoRestoreManager() {}

    public static void addListener(AutoRestoreListener l) {
        if (l != null) LISTENERS.addIfAbsent(l);
    }

    public static void removeListener(AutoRestoreListener l) {
        if (l != null) LISTENERS.remove(l);
    }

    public static void triggerAsync(
            final Context context,
            final String trigger,
            final boolean allowNotifyWaiting,
            final boolean forceBypassCooldown
    ) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        BG.execute(new Runnable() {
            @Override
            public void run() {
                runSync(appCtx, trigger, allowNotifyWaiting, forceBypassCooldown, false);
            }
        });
    }

    /**
     * 同步执行一次自动恢复检测与执行（必须在后台线程调用）。
     */
    public static RunOutcome runSync(
            Context context,
            String trigger,
            boolean allowNotifyWaiting,
            boolean forceBypassCooldown,
            boolean waitBrieflyForBinder
    ) {
        if (context == null) {
            return new RunOutcome(RunOutcome.STATUS_SKIPPED_DISABLED, null);
        }
        Context appCtx = context.getApplicationContext();
        if (!OriginBackupStore.isStorageUnlocked(appCtx)) {
            return new RunOutcome(RunOutcome.STATUS_SKIPPED_DISABLED, null);
        }
        LogStore.init(appCtx);
        PrivClient.ensureHiddenApiBypass();

        if (!OriginBackupStore.isAutoRestoreEnabled(appCtx) && !forceBypassCooldown) {
            return new RunOutcome(RunOutcome.STATUS_SKIPPED_DISABLED, null);
        }

        List<OriginBackupStore.ActiveProfile> savedProfiles = OriginBackupStore.getAllActiveProfiles(appCtx);
        if (savedProfiles.isEmpty()) {
            cancelScheduledJobs(appCtx);
            return new RunOutcome(RunOutcome.STATUS_SKIPPED_NO_PROFILES, null);
        }

        boolean isManualForceCheck = forceBypassCooldown && "ui_manual_check".equals(trigger);
        if (isManualForceCheck) {
            clearCircuitForProfiles(appCtx, savedProfiles);
        } else if (!forceBypassCooldown && isInCooldown(appCtx)) {
            return new RunOutcome(RunOutcome.STATUS_SKIPPED_BUSY_OR_COOLDOWN, null);
        }

        if (!RUNNING.compareAndSet(false, true)) {
            return new RunOutcome(RunOutcome.STATUS_SKIPPED_BUSY_OR_COOLDOWN, null);
        }

        try {
            // 1. 检查当前生效的提权通道（原生 Root 直连 或 Shizuku Binder）
            PrivClient.ChannelStatus ch = PrivClient.inspectChannelStatus(appCtx, false, false);
            boolean channelReady = ch.isReady();
            if (!channelReady && waitBrieflyForBinder && ch.selectedMode != PrivMode.ROOT) {
                for (int i = 0; i < 12; i++) {
                    sleepQuiet(400);
                    ch = PrivClient.inspectChannelStatus(appCtx, false, false);
                    if (ch.isReady()) {
                        channelReady = true;
                        break;
                    }
                }
            }

            if (!channelReady) {
                LogStore.info("[AUTO:" + trigger + "] 提权通道(" + ch.selectedMode.name() + ")尚未就绪，预约延迟/Wi-Fi 重试检测");
                scheduleRetryJobs(appCtx);
                if (allowNotifyWaiting) {
                    showWaitingChannelNotification(appCtx, savedProfiles, ch);
                }
                return new RunOutcome(RunOutcome.STATUS_WAITING_SHIZUKU, null);
            }

            // 2. 扫描 SIM 并确认卡已完成加载（避免开机/切飞行模式未就绪时抢跑导致 Layer1/Layer2 空跑并误占冷却）
            List<SimAuditInfo> sims = SimInspector.scanAllSims(appCtx);
            if (sims.isEmpty() || !hasAnyReadyGuardedSim(appCtx, sims)) {
                for (int i = 0; i < 6; i++) {
                    sleepQuiet(1200);
                    sims = SimInspector.scanAllSims(appCtx);
                    if (!sims.isEmpty() && hasAnyReadyGuardedSim(appCtx, sims)) break;
                }
            }
            if (sims.isEmpty() || !hasAnyReadyGuardedSim(appCtx, sims)) {
                LogStore.warn("[AUTO:" + trigger + "] SIM 卡尚未完成加载，预约延迟重试并等待 SIM_STATE_CHANGED");
                scheduleRetryJobs(appCtx);
                return new RunOutcome(RunOutcome.STATUS_NO_SIM_READY, null);
            }

            // 在覆盖之前先自愈一次原始备份（重启后此时 SIM 为真实出厂态）
            for (SimAuditInfo s : sims) {
                OriginBackupStore.backupIfAbsent(appCtx, s);
            }

            // 3. 逐卡比对漂移状态（幂等检查：只恢复已就绪、未触发本轮开机熔断且失效/漂移的卡槽）
            List<OriginBackupStore.ActiveProfile> needRestoreList = new ArrayList<>();
            boolean skippedByCircuit = false;
            for (SimAuditInfo sim : sims) {
                OriginBackupStore.ActiveProfile profile = OriginBackupStore.getActiveProfile(appCtx, sim.subId);
                if (profile != null && SimInspector.isSimReadyForApply(appCtx, sim) && needsRestore(sim, profile)) {
                    if (!isManualForceCheck && isCircuitTripped(appCtx, sim.subId)) {
                        skippedByCircuit = true;
                        continue;
                    }
                    needRestoreList.add(new OriginBackupStore.ActiveProfile(
                            sim.subId,
                            sim.slotIndex,
                            profile.iso,
                            profile.carrier,
                            profile.shortName,
                            profile.mccMnc,
                            profile.deepMode
                    ));
                }
            }

            if (needRestoreList.isEmpty()) {
                // 双卡开机竞态保护：若仍有已守护 subId 尚未出现在当前 sims 中，则保留重试任务不提前取消
                boolean allGuardedPresent = true;
                for (OriginBackupStore.ActiveProfile gp : savedProfiles) {
                    if (findSimBySubId(sims, gp.subId) == null) {
                        allGuardedPresent = false;
                        break;
                    }
                }
                if (allGuardedPresent) {
                    cancelScheduledJobs(appCtx);
                } else {
                    scheduleRetryJobs(appCtx);
                }
                if (skippedByCircuit) {
                    LogStore.info("[AUTO:" + trigger + "] 守护卡槽已触发本轮开机熔断保护，跳过后台重复写入");
                    return new RunOutcome(RunOutcome.STATUS_CIRCUIT_TRIPPED, null);
                }
                if (allGuardedPresent) {
                    dismissNotification(appCtx);
                }
                return new RunOutcome(RunOutcome.STATUS_ALREADY_CLEAN, null);
            }

            // 写入前二次确认档案仍处于守护态（关闭与用户点击「还原」之间的微秒级竞态窗口）
            List<OriginBackupStore.ActiveProfile> finalTargets = new ArrayList<>();
            for (OriginBackupStore.ActiveProfile p : needRestoreList) {
                if (OriginBackupStore.getActiveProfile(appCtx, p.subId) != null) {
                    finalTargets.add(p);
                }
            }
            if (finalTargets.isEmpty()) {
                cancelScheduledJobs(appCtx);
                dismissNotification(appCtx);
                return new RunOutcome(RunOutcome.STATUS_ALREADY_CLEAN, null);
            }

            LogStore.info("[AUTO:" + trigger + "] 通过 " + ch.activeShortLabel() + " 检测到 " + finalTargets.size() + " 张 SIM 掩埋已失效，开始自动恢复…");

            // 4. 一次批处理恢复全部失效卡槽；冷却计时严格记录在执行结束后，彻底杜绝自触发循环
            StealthResult res = null;
            try {
                res = PrivClient.applyStealthBatch(appCtx, finalTargets, trigger);
            } finally {
                markAutoRunFinished(appCtx);
            }

            // 5. 写入后逐卡校验并维护本轮开机熔断保护
            cancelScheduledJobs(appCtx);
            if (res.ok) {
                OriginBackupStore.recordAutoRestoreResult(appCtx, res.summary);
                List<SimAuditInfo> afterSims = SimInspector.scanAllSims(appCtx);
                for (OriginBackupStore.ActiveProfile p : finalTargets) {
                    int attempts = incrementBootAttempt(appCtx, p.subId);
                    SimAuditInfo after = findSimBySubId(afterSims, p.subId);
                    boolean stillDrifted = after == null || needsRestore(after, p);
                    if (stillDrifted) {
                        tripCircuitForBoot(appCtx, p.subId);
                        LogStore.warn("[AUTO:" + trigger + "] SIM" + (p.slotIndex + 1) + "(sub=" + p.subId
                                + ") 恢复后系统仍未回读到目标值，已触发本轮开机熔断保护（防止循环写入，重启或手动重新应用后解除）");
                    } else if (attempts >= MAX_AUTO_ATTEMPTS_PER_BOOT) {
                        tripCircuitForBoot(appCtx, p.subId);
                        LogStore.info("[AUTO:" + trigger + "] SIM" + (p.slotIndex + 1) + "(sub=" + p.subId
                                + ") 已达本轮开机自动恢复上限(" + attempts + "次)，锁定停止后续后台重试");
                    }
                }
                if (!"ui_foreground".equals(trigger) && !"ui_manual_check".equals(trigger)) {
                    showRestoredNotification(appCtx, res);
                } else {
                    dismissNotification(appCtx);
                }
            } else {
                for (OriginBackupStore.ActiveProfile p : finalTargets) {
                    incrementBootAttempt(appCtx, p.subId);
                    tripCircuitForBoot(appCtx, p.subId);
                }
                LogStore.warn("[AUTO:" + trigger + "] 自动恢复未成功并已触发本轮开机熔断: " + res.summary);
                if (allowNotifyWaiting) {
                    showWaitingChannelNotification(appCtx, savedProfiles, ch);
                }
            }

            notifyListeners(res, trigger);
            return new RunOutcome(res.ok ? RunOutcome.STATUS_RESTORED_OK : RunOutcome.STATUS_RESTORE_FAILED, res);
        } finally {
            RUNNING.set(false);
        }
    }

    /**
     * 判断某张 SIM 当前系统状态是否已相对目标档案失效/漂移（例如手机重启、开关飞行模式或系统重载后）。
     */
    public static boolean needsRestore(SimAuditInfo sim, OriginBackupStore.ActiveProfile profile) {
        if (sim == null || profile == null || !profile.isValid()) return false;
        if (!profile.iso.equalsIgnoreCase(sim.simCountryIso)) {
            return true;
        }
        if (!profile.iso.equalsIgnoreCase(sim.overrideIso)) {
            return true;
        }
        if (profile.deepMode && profile.mccMnc.length() >= 5 && !profile.mccMnc.equals(sim.simOperator)) {
            return true;
        }
        if (!profile.carrier.isEmpty()) {
            boolean carrierApplied = profile.carrier.equalsIgnoreCase(sim.overrideCarrier)
                    || profile.carrier.equalsIgnoreCase(sim.simOperatorName);
            if (!carrierApplied) {
                return true;
            }
        }
        return false;
    }

    public static final int JOB_ID_IMMEDIATE = 8303;

    public static boolean scheduleImmediateBootJob(Context context) {
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return false;
            ComponentName svc = new ComponentName(context, AutoRestoreJobService.class);
            JobInfo immediate = new JobInfo.Builder(JOB_ID_IMMEDIATE, svc)
                    .setMinimumLatency(0L)
                    .setOverrideDeadline(2_000L)
                    .build();
            return js.schedule(immediate) == JobScheduler.RESULT_SUCCESS;
        } catch (Throwable t) {
            LogStore.warn("预约立即恢复 Job 失败: " + t.getMessage());
            return false;
        }
    }

    public static void scheduleRetryJobs(Context context) {
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName svc = new ComponentName(context, AutoRestoreJobService.class);

            // 任务 1：20 秒后延迟重试一次（覆盖开机慢速初始化 & Shizuku 进程观察者补推 Binder）
            JobInfo delayed = new JobInfo.Builder(JOB_ID_DELAYED, svc)
                    .setMinimumLatency(20_000L)
                    .setOverrideDeadline(50_000L)
                    .build();
            js.schedule(delayed);

            // 任务 2：连接 Wi-Fi 后触发一次（精准匹配 Shizuku 无线调试开机自动启动的时机）
            JobInfo wifiJob = new JobInfo.Builder(JOB_ID_WIFI, svc)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setMinimumLatency(6_000L)
                    .build();
            js.schedule(wifiJob);
        } catch (Throwable t) {
            LogStore.warn("预约自动恢复 Job 失败: " + t.getMessage());
        }
    }

    public static void cancelScheduledJobs(Context context) {
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                js.cancel(JOB_ID_DELAYED);
                js.cancel(JOB_ID_WIFI);
                js.cancel(JOB_ID_IMMEDIATE);
            }
        } catch (Throwable ignored) {}
    }

    public static boolean hasNotificationPermission(Context context) {
        if (Build.VERSION.SDK_INT < 33) return true;
        try {
            return context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void ensureChannel(Context context, NotificationManager nm) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "重启自动恢复提醒",
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            ch.setDescription("手机重启清空系统临时 SIM 覆写后，提醒启动 Shizuku 或通知已自动恢复");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    public static void showWaitingShizukuNotification(Context context, List<OriginBackupStore.ActiveProfile> profiles) {
        showWaitingChannelNotification(context, profiles, null);
    }

    public static void showWaitingChannelNotification(
            Context context,
            List<OriginBackupStore.ActiveProfile> profiles,
            PrivClient.ChannelStatus ch
    ) {
        if (!hasNotificationPermission(context)) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            ensureChannel(context, nm);

            StringBuilder targets = new StringBuilder();
            for (OriginBackupStore.ActiveProfile p : profiles) {
                if (targets.length() > 0) targets.append(" · ");
                targets.append(p.shortLabel());
            }

            boolean isRootMode = ch != null && ch.selectedMode == PrivMode.ROOT;
            Intent openApp = new Intent(context, MainActivity.class);
            openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            openApp.putExtra(EXTRA_FROM_NOTIFICATION, true);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
            PendingIntent contentPi = PendingIntent.getActivity(context, 101, openApp, piFlags);

            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            b.setSmallIcon(R.drawable.ic_stat_simair)
                    .setContentTitle("SIM 掩埋待恢复 · " + targets)
                    .setContentText(isRootMode
                            ? "系统重启清空了临时覆写，请确认 Root 永久授权已开启"
                            : "系统重启清空了临时覆写，启动 Shizuku 或授权 Root 后将自动恢复")
                    .setStyle(new Notification.BigTextStyle().bigText(
                            "Android " + Build.VERSION.RELEASE + " 重启后会清空非系统应用的临时 SIM 覆写。\n"
                                    + (isRootMode
                                    ? ("当前为原生 Root 模式，确认 Magisk / KernelSU / APatch 已永久授权 SIM Air 后，开机将自动恢复 " + targets + "。")
                                    : ("只要启动 Shizuku（或在 SIM Air 中开启原生 Root 模式），后台将自动恢复 " + targets + "，无需手动重设。"))))
                    .setContentIntent(contentPi)
                    .setAutoCancel(true);

            if (!isRootMode) {
                Intent shizukuIntent = buildShizukuLaunchIntent(context);
                if (shizukuIntent != null) {
                    PendingIntent shizukuPi = PendingIntent.getActivity(context, 102, shizukuIntent, piFlags);
                    b.addAction(new Notification.Action.Builder(null, "打开 Shizuku", shizukuPi).build());
                }
            }
            b.addAction(new Notification.Action.Builder(null, "打开 SIM Air", contentPi).build());
            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable t) {
            LogStore.warn("发送待恢复通知失败: " + t.getMessage());
        }
    }

    public static void showRestoredNotification(Context context, StealthResult res) {
        if (!hasNotificationPermission(context) || res == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            ensureChannel(context, nm);

            Intent openApp = new Intent(context, MainActivity.class);
            openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
            PendingIntent contentPi = PendingIntent.getActivity(context, 103, openApp, piFlags);

            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            b.setSmallIcon(R.drawable.ic_stat_simair)
                    .setContentTitle("✓ " + res.title)
                    .setContentText(res.summary)
                    .setContentIntent(contentPi)
                    .setAutoCancel(true);
            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable ignored) {}
    }

    public static void dismissNotification(Context context) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {}
    }

    public static Intent buildShizukuLaunchIntent(Context context) {
        try {
            PackageManager pm = context.getPackageManager();
            String[] candidates = {
                    "moe.shizuku.privileged.api",
                    "moe.shizuku.manager",
                    AppMeta.SHEVERY_PACKAGE_NAME
            };
            for (String pkg : candidates) {
                Intent i = pm.getLaunchIntentForPackage(pkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    return i;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void notifyListeners(final StealthResult res, final String trigger) {
        if (LISTENERS.isEmpty() || res == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                for (AutoRestoreListener l : LISTENERS) {
                    try {
                        l.onAutoRestoreCompleted(res, trigger);
                    } catch (Throwable ignored) {}
                }
            }
        });
    }

    private static boolean hasAnyReadyGuardedSim(Context ctx, List<SimAuditInfo> sims) {
        if (sims == null || sims.isEmpty()) return false;
        boolean hasSavedProfiles = OriginBackupStore.hasAnyActiveProfile(ctx);
        boolean foundGuarded = false;
        for (SimAuditInfo s : sims) {
            if (s == null || s.subId <= 0) continue;
            if (OriginBackupStore.getActiveProfile(ctx, s.subId) != null) {
                foundGuarded = true;
                if (SimInspector.isSimReadyForApply(ctx, s)) return true;
            }
        }
        return !hasSavedProfiles && !foundGuarded;
    }

    private static SimAuditInfo findSimBySubId(List<SimAuditInfo> sims, int subId) {
        if (sims == null) return null;
        for (SimAuditInfo s : sims) {
            if (s != null && s.subId == subId) return s;
        }
        return null;
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
