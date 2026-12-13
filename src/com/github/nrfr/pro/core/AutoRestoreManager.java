package com.github.nrfr.pro.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.github.nrfr.pro.MainActivity;
import com.github.nrfr.pro.R;
import com.github.nrfr.pro.model.SimAuditInfo;
import com.github.nrfr.pro.model.StealthResult;
import com.github.nrfr.pro.priv.PrivClient;
import com.github.nrfr.pro.priv.PrivMode;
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
    public static final String CHANNEL_ID = "nrfr_auto_restore";
    private static final int NOTIF_ID = 2300;
    public static final int JOB_ID_DELAYED = 2301;
    public static final int JOB_ID_WIFI = 2302;
    public static final String EXTRA_FROM_NOTIFICATION = "extra_from_notification";

    private static final long MIN_COOLDOWN_MS = 10_000L;
    private static final ExecutorService BG = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile long lastRunElapsedMs = 0L;
    private static volatile long lastManualResetElapsedMs = 0L;

    public static void notifyManualReset() {
        lastManualResetElapsedMs = SystemClock.elapsedRealtime();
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

        // 先扫描一次 SIM 并平滑迁移 v2.2.0 旧版已选配置
        List<SimAuditInfo> initialSims = SimInspector.scanAllSims(appCtx);
        OriginBackupStore.migrateLegacyChoicesIfNeeded(appCtx, initialSims);
        for (SimAuditInfo s : initialSims) {
            OriginBackupStore.backupIfAbsent(appCtx, s);
        }

        List<OriginBackupStore.ActiveProfile> savedProfiles = OriginBackupStore.getAllActiveProfiles(appCtx);
        if (savedProfiles.isEmpty()) {
            cancelScheduledJobs(appCtx);
            return new RunOutcome(RunOutcome.STATUS_SKIPPED_NO_PROFILES, null);
        }

        long nowElapsed = SystemClock.elapsedRealtime();
        boolean manualResetCooling = lastManualResetElapsedMs > 0L
                && (nowElapsed - lastManualResetElapsedMs) < MIN_COOLDOWN_MS;
        long runCooldown = "sim_loaded".equals(trigger) ? 2_500L : MIN_COOLDOWN_MS;
        if (!forceBypassCooldown && (manualResetCooling || (lastRunElapsedMs > 0L && (nowElapsed - lastRunElapsedMs) < runCooldown))) {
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

            // 3. 逐卡比对漂移状态（幂等检查：只恢复已就绪且失效/漂移的卡槽）
            List<OriginBackupStore.ActiveProfile> needRestoreList = new ArrayList<>();
            for (SimAuditInfo sim : sims) {
                OriginBackupStore.ActiveProfile profile = OriginBackupStore.getActiveProfile(appCtx, sim.subId);
                if (profile != null && SimInspector.isSimReadyForApply(appCtx, sim) && needsRestore(sim, profile)) {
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
                cancelScheduledJobs(appCtx);
                dismissNotification(appCtx);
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

            lastRunElapsedMs = SystemClock.elapsedRealtime();
            LogStore.info("[AUTO:" + trigger + "] 通过 " + ch.activeShortLabel() + " 检测到 " + finalTargets.size() + " 张 SIM 掩埋已失效，开始自动恢复…");

            // 4. 一次批处理恢复全部失效卡槽
            StealthResult res = PrivClient.applyStealthBatch(appCtx, finalTargets, trigger);
            if (res.ok) {
                cancelScheduledJobs(appCtx);
                OriginBackupStore.recordAutoRestoreResult(appCtx, res.summary);
                if (!"ui_foreground".equals(trigger)) {
                    showRestoredNotification(appCtx, res);
                } else {
                    dismissNotification(appCtx);
                }
            } else {
                LogStore.warn("[AUTO:" + trigger + "] 自动恢复未成功: " + res.summary);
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
            b.setSmallIcon(R.drawable.ic_stat_nrfr)
                    .setContentTitle("SIM 掩埋待恢复 · " + targets)
                    .setContentText(isRootMode
                            ? "系统重启清空了临时覆写，请确认 Root 永久授权已开启"
                            : "系统重启清空了临时覆写，启动 Shizuku 或授权 Root 后将自动恢复")
                    .setStyle(new Notification.BigTextStyle().bigText(
                            "Android " + Build.VERSION.RELEASE + " 重启后会清空非系统应用的临时 SIM 覆写。\n"
                                    + (isRootMode
                                    ? ("当前为原生 Root 模式，确认 Magisk / KernelSU / APatch 已永久授权 NRFR PRO 后，开机将自动恢复 " + targets + "。")
                                    : ("只要启动 Shizuku（或在 NRFR PRO 中开启原生 Root 模式），后台将自动恢复 " + targets + "，无需手动重设。"))))
                    .setContentIntent(contentPi)
                    .setAutoCancel(true);

            if (!isRootMode) {
                Intent shizukuIntent = buildShizukuLaunchIntent(context);
                if (shizukuIntent != null) {
                    PendingIntent shizukuPi = PendingIntent.getActivity(context, 102, shizukuIntent, piFlags);
                    b.addAction(new Notification.Action.Builder(null, "打开 Shizuku", shizukuPi).build());
                }
            }
            b.addAction(new Notification.Action.Builder(null, "打开 NRFR PRO", contentPi).build());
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
            b.setSmallIcon(R.drawable.ic_stat_nrfr)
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
                    "moe.shizuku.manager"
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
        boolean foundGuarded = false;
        for (SimAuditInfo s : sims) {
            if (s == null || s.subId <= 0) continue;
            if (OriginBackupStore.getActiveProfile(ctx, s.subId) != null) {
                foundGuarded = true;
                if (SimInspector.isSimReadyForApply(ctx, s)) return true;
            }
        }
        return !foundGuarded;
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
