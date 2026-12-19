package com.simair.app.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.simair.app.i18n.L;

/**
 * Receiver for boot-completed / app-updated / SIM-ready broadcasts:
 * 1) starts this app's process so Shizuku's IProcessObserver immediately
 *    re-pushes its Binder to SimAirShizukuProvider;
 * 2) if Shizuku is already ready, silently restores every guarded slot on the spot;
 * 3) if Shizuku has not started yet right after boot, schedules JobScheduler
 *    jobs (20s delay + Wi-Fi trigger) and posts a pending-restore reminder.
 */
public class BootRestoreReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(final Context context, Intent intent) {
        if (context == null || intent == null) return;
        final String action = intent.getAction();
        if (action == null) return;

        final Context appCtx = context.getApplicationContext();
        L.init(appCtx);
        if (!OriginBackupStore.isStorageUnlocked(appCtx)) return;
        if (!OriginBackupStore.isAutoRestoreEnabled(appCtx)) return;
        if (!OriginBackupStore.hasAnyActiveProfile(appCtx)) return;

        final String trigger;
        final boolean isBoot;
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            trigger = "boot_completed";
            isBoot = true;
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            trigger = "pkg_replaced";
            isBoot = false;
        } else if ("android.intent.action.SIM_STATE_CHANGED".equals(action)) {
            // Only react to the final LOADED state, not the transitional READY,
            // so twin broadcasts do not hammer system services back to back
            String ss = intent.getStringExtra("ss");
            if (!"LOADED".equals(ss)) {
                return;
            }
            trigger = "sim_loaded";
            isBoot = false;
        } else {
            return;
        }

        // During cooldown, while a run is active, or when every guarded slot is
        // circuit-tripped for this boot, pass silently: never spin up a
        // background thread or the privileged channel
        if (!isBoot && !AutoRestoreManager.shouldAcceptBackgroundBroadcast(appCtx, trigger)) {
            return;
        }

        LogStore.init(appCtx);
        LogStore.info(L.f("BootRestoreReceiver received event: %1$s (%2$s)",
                "استقبل مستقبِل الاستعادة بعد إعادة التشغيل حدثًا: %1$s (%2$s)", action, trigger));

        // Prefer handing off to JobScheduler for immediate async execution,
        // fully avoiding the BroadcastReceiver 10s ANR limit
        if (AutoRestoreManager.scheduleImmediateBootJob(appCtx)) {
            if (isBoot) {
                AutoRestoreManager.scheduleRetryJobs(appCtx);
            }
            return;
        }

        // Fallback: only if JobScheduler is unavailable, use goAsync
        // (no long wait loops, to stay strictly within 10s)
        final PendingResult pr = goAsync();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    AutoRestoreManager.runSync(appCtx, trigger, false, false, isBoot);
                } catch (Throwable err) {
                    LogStore.err(L.t("BootRestoreReceiver failed", "حدث خطأ في مستقبِل الاستعادة بعد إعادة التشغيل"), err);
                } finally {
                    try {
                        pr.finish();
                    } catch (Throwable ignored) {}
                }
            }
        }, "SimAir-BootRestore");
        t.start();
    }
}
