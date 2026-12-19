package com.simair.app.core;

import android.app.job.JobParameters;
import android.app.job.JobService;
import com.simair.app.i18n.L;

/**
 * Zero-resident-power boot recovery job service:
 * - JOB_ID_DELAYED: wakes again 20 seconds after boot to re-check
 *   (covers slow SIM / Shizuku startup);
 * - JOB_ID_WIFI: wakes when Wi-Fi connects (lines up precisely with
 *   rootless Shizuku wireless-debugging auto-activation).
 */
public class AutoRestoreJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        L.init(this);
        final int jobId = params != null ? params.getJobId() : -1;
        final boolean isBootImmediate = jobId == AutoRestoreManager.JOB_ID_IMMEDIATE;
        final String trigger = isBootImmediate
                ? "job_boot_immediate"
                : (jobId == AutoRestoreManager.JOB_ID_WIFI ? "job_wifi" : "job_delayed");
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    AutoRestoreManager.runSync(getApplicationContext(), trigger, isBootImmediate, false, true);
                } catch (Throwable t) {
                    LogStore.err(L.t("AutoRestoreJobService failed", "حدث خطأ في خدمة الاستعادة التلقائية"), t);
                } finally {
                    if (params != null) {
                        jobFinished(params, false);
                    }
                }
            }
        }, "SimAir-AutoJob");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
