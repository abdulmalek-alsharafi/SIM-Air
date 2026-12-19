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
import com.simair.app.i18n.L;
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
 * Seamless multi-channel auto-restore engine for restart / Shizuku reconnect /
 * airplane-mode recovery.
 *
 * Principles:
 * 1) strictly idempotent: writes only when a guarded SIM's current system
 *    values have drifted or reverted (e.g. cleared by a restart);
 * 2) single-flight debounce: AtomicBoolean mutex + cooldown interval, so no
 *    broadcast loop or repeated privilege escalation can occur;
 * 3) batched: dual SIMs are restored in one Instrumentation pass, zero races;
 * 4) zero resident power use: if Shizuku is not ready at boot, only a delayed /
 *    Wi-Fi JobScheduler job is scheduled, once.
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
     * Pre-broadcast gate: rejects immediately during cooldown, while a run is
     * active, or when every guarded slot is circuit-tripped for this boot --
     * zero background-thread overhead.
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
        L.init(appCtx);
        BG.execute(new Runnable() {
            @Override
            public void run() {
                runSync(appCtx, trigger, allowNotifyWaiting, forceBypassCooldown, false);
            }
        });
    }

    /**
     * Runs one auto-restore check and execution synchronously
     * (must be called on a background thread).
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
        L.init(appCtx);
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
            // 1. Check the currently effective privileged channel
            //    (native Root direct connection or Shizuku Binder)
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
                LogStore.info(L.f("[AUTO:%1$s] Privileged channel (%2$s) is not ready yet; scheduling delayed/Wi-Fi retry checks",
                        "[AUTO:%1$s] قناة الصلاحيات (%2$s) غير جاهزة بعد؛ جارٍ جدولة إعادة المحاولة بعد تأخير أو عند اتصال Wi-Fi",
                        trigger, ch.selectedMode.name()));
                scheduleRetryJobs(appCtx);
                if (allowNotifyWaiting) {
                    showWaitingChannelNotification(appCtx, savedProfiles, ch);
                }
                return new RunOutcome(RunOutcome.STATUS_WAITING_SHIZUKU, null);
            }

            // 2. Scan SIMs and confirm they finished loading (avoid racing ahead
            //    before boot/airplane-mode readiness, which would waste the
            //    Layer1/Layer2 passes and wrongly consume the cooldown)
            List<SimAuditInfo> sims = SimInspector.scanAllSims(appCtx);
            if (sims.isEmpty() || !hasAnyReadyGuardedSim(appCtx, sims)) {
                for (int i = 0; i < 6; i++) {
                    sleepQuiet(1200);
                    sims = SimInspector.scanAllSims(appCtx);
                    if (!sims.isEmpty() && hasAnyReadyGuardedSim(appCtx, sims)) break;
                }
            }
            if (sims.isEmpty() || !hasAnyReadyGuardedSim(appCtx, sims)) {
                LogStore.warn(L.f("[AUTO:%1$s] The SIM has not finished loading; scheduling a delayed retry and waiting for SIM_STATE_CHANGED",
                        "[AUTO:%1$s] لم يكتمل تحميل الشريحة بعد؛ جارٍ جدولة إعادة محاولة مؤجلة وانتظار SIM_STATE_CHANGED",
                        trigger));
                scheduleRetryJobs(appCtx);
                return new RunOutcome(RunOutcome.STATUS_NO_SIM_READY, null);
            }

            // Self-heal the original backup once before overwriting
            // (right after a restart the SIM is in its true factory state)
            for (SimAuditInfo s : sims) {
                OriginBackupStore.backupIfAbsent(appCtx, s);
            }

            // 3. Compare drift per SIM (idempotency check: restore only slots that
            //    are ready, not circuit-tripped this boot, and lapsed/drifted)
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
                // Dual-SIM boot race guard: if a guarded subId has not appeared in
                // the current sims yet, keep the retry jobs instead of cancelling early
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
                    LogStore.info(L.f("[AUTO:%1$s] Guarded slot is circuit-tripped for this boot; skipping repeated background writes",
                            "[AUTO:%1$s] فتحة الشريحة المحمية موقوفة احترازيًا في إعادة التشغيل هذه؛ يتم تخطي الكتابات المتكررة في الخلفية",
                            trigger));
                    return new RunOutcome(RunOutcome.STATUS_CIRCUIT_TRIPPED, null);
                }
                if (allGuardedPresent) {
                    dismissNotification(appCtx);
                }
                return new RunOutcome(RunOutcome.STATUS_ALREADY_CLEAN, null);
            }

            // Re-confirm each profile is still guarded before writing (closes the
            // microsecond race window against the user tapping Restore)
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

            LogStore.info(L.f("[AUTO:%1$s] Via %2$s, detected %3$d SIM(s) whose masking has lapsed; starting auto-restore\u2026",
                    "[AUTO:%1$s] عبر %2$s، تم رصد %3$d من الشرائح انتهى إخفاؤها؛ بدء الاستعادة التلقائية\u2026",
                    trigger, ch.activeShortLabel(), finalTargets.size()));

            // 4. Restore all lapsed slots in one batch; the cooldown timestamp is
            //    recorded strictly after execution, eliminating self-trigger loops
            StealthResult res = null;
            try {
                res = PrivClient.applyStealthBatch(appCtx, finalTargets, trigger);
            } finally {
                markAutoRunFinished(appCtx);
            }

            // 5. Verify each SIM after writing and maintain this boot's circuit breaker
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
                        LogStore.warn(L.f("[AUTO:%1$s] SIM%2$d (sub=%3$d) still does not read back the target values after restore; circuit breaker tripped for this boot (prevents write loops; clears after a restart or manual re-apply)",
                                "[AUTO:%1$s] الشريحة SIM%2$d (sub=%3$d) لا تُظهر القيم المستهدفة بعد الاستعادة؛ تم تفعيل الإيقاف الاحترازي لإعادة التشغيل هذه (لمنع حلقات الكتابة؛ ويُرفع بعد إعادة التشغيل أو إعادة التطبيق يدويًا)",
                                trigger, p.slotIndex + 1, p.subId));
                    } else if (attempts >= MAX_AUTO_ATTEMPTS_PER_BOOT) {
                        tripCircuitForBoot(appCtx, p.subId);
                        LogStore.info(L.f("[AUTO:%1$s] SIM%2$d (sub=%3$d) reached this boot's auto-restore limit (%4$d attempts); locked against further background retries",
                                "[AUTO:%1$s] بلغت الشريحة SIM%2$d (sub=%3$d) حد الاستعادة التلقائية لإعادة التشغيل هذه (%4$d محاولات)؛ تم إيقاف المزيد من المحاولات في الخلفية",
                                trigger, p.slotIndex + 1, p.subId, attempts));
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
                LogStore.warn(L.f("[AUTO:%1$s] Auto-restore did not succeed; circuit breaker tripped for this boot: %2$s",
                        "[AUTO:%1$s] لم تنجح الاستعادة التلقائية؛ تم تفعيل الإيقاف الاحترازي لإعادة التشغيل هذه: %2$s",
                        trigger, res.summary));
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
     * Whether a SIM's current system state has lapsed/drifted from its target
     * profile (e.g. after a phone restart, airplane-mode toggle, or system reload).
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
        L.init(context);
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
            LogStore.warn(L.f("Failed to schedule the immediate restore job: %1$s",
                    "فشل جدولة مهمة الاستعادة الفورية: %1$s", String.valueOf(t.getMessage())));
            return false;
        }
    }

    public static void scheduleRetryJobs(Context context) {
        L.init(context);
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName svc = new ComponentName(context, AutoRestoreJobService.class);

            // Job 1: one delayed retry after 20 seconds (covers slow boot
            // initialization and Shizuku's process observer re-pushing the Binder)
            JobInfo delayed = new JobInfo.Builder(JOB_ID_DELAYED, svc)
                    .setMinimumLatency(20_000L)
                    .setOverrideDeadline(50_000L)
                    .build();
            js.schedule(delayed);

            // Job 2: fires once Wi-Fi connects (precisely matches the moment
            // Shizuku wireless debugging auto-starts at boot)
            JobInfo wifiJob = new JobInfo.Builder(JOB_ID_WIFI, svc)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setMinimumLatency(6_000L)
                    .build();
            js.schedule(wifiJob);
        } catch (Throwable t) {
            LogStore.warn(L.f("Failed to schedule the auto-restore jobs: %1$s",
                    "فشل جدولة مهام الاستعادة التلقائية: %1$s", String.valueOf(t.getMessage())));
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
        L.init(context);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    L.t("Auto-restore after restart", "الاستعادة التلقائية بعد إعادة التشغيل"),
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            ch.setDescription(L.t("Reminds you to start Shizuku, or confirms the restore, after a restart clears the system's temporary SIM overrides",
                    "يذكّرك بتشغيل Shizuku أو يؤكد الاستعادة بعد أن تمسح إعادة التشغيل تجاوزات الشريحة المؤقتة في النظام"));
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
        L.init(context);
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
                    .setContentTitle(L.f("SIM masking awaiting restore \u00b7 %1$s",
                            "إخفاء الشريحة بانتظار الاستعادة \u00b7 %1$s", targets))
                    .setContentText(isRootMode
                            ? L.t("The restart cleared the temporary overrides; make sure permanent Root access is granted",
                                    "مسحت إعادة التشغيل التجاوزات المؤقتة؛ تأكد من منح صلاحية Root الدائمة")
                            : L.t("The restart cleared the temporary overrides; they will be restored automatically once Shizuku starts or Root is granted",
                                    "مسحت إعادة التشغيل التجاوزات المؤقتة؛ وستتم استعادتها تلقائيًا عند تشغيل Shizuku أو منح صلاحية Root"))
                    .setStyle(new Notification.BigTextStyle().bigText(isRootMode
                            ? L.f("Android %1$s clears temporary SIM overrides from non-system apps after a restart.\nYou are in native Root mode. Make sure Magisk / KernelSU / APatch has permanently granted SIM Air root access, and %2$s will be restored automatically after boot.",
                                    "يمسح Android %1$s تجاوزات الشريحة المؤقتة من التطبيقات غير النظامية بعد إعادة التشغيل.\nأنت في وضع Root الأصلي. تأكد من منح Magisk / KernelSU / APatch صلاحية Root الدائمة لتطبيق SIM Air، وستتم استعادة %2$s تلقائيًا بعد إعادة التشغيل.",
                                    Build.VERSION.RELEASE, targets)
                            : L.f("Android %1$s clears temporary SIM overrides from non-system apps after a restart.\nJust start Shizuku (or enable native Root mode in SIM Air) and %2$s will be restored automatically in the background, with no manual setup.",
                                    "يمسح Android %1$s تجاوزات الشريحة المؤقتة من التطبيقات غير النظامية بعد إعادة التشغيل.\nما عليك سوى تشغيل Shizuku (أو تفعيل وضع Root الأصلي في SIM Air) وستتم استعادة %2$s تلقائيًا في الخلفية دون إعداد يدوي.",
                                    Build.VERSION.RELEASE, targets)))
                    .setContentIntent(contentPi)
                    .setAutoCancel(true);

            if (!isRootMode) {
                Intent shizukuIntent = buildShizukuLaunchIntent(context);
                if (shizukuIntent != null) {
                    PendingIntent shizukuPi = PendingIntent.getActivity(context, 102, shizukuIntent, piFlags);
                    b.addAction(new Notification.Action.Builder(null, L.t("Open Shizuku", "فتح Shizuku"), shizukuPi).build());
                }
            }
            b.addAction(new Notification.Action.Builder(null, L.t("Open SIM Air", "فتح SIM Air"), contentPi).build());
            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable t) {
            LogStore.warn(L.f("Failed to send the pending-restore notification: %1$s",
                    "فشل إرسال إشعار الاستعادة المعلّقة: %1$s", String.valueOf(t.getMessage())));
        }
    }

    public static void showRestoredNotification(Context context, StealthResult res) {
        L.init(context);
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
