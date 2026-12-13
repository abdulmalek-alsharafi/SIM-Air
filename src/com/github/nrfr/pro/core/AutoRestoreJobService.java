package com.github.nrfr.pro.core;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * 零常驻耗电的重启补救任务服务：
 * - JOB_ID_DELAYED：开机 20 秒后再次唤醒检查（适配开机较慢的 SIM / Shizuku 启动）；
 * - JOB_ID_WIFI：连接 Wi-Fi 时自动唤醒（精准衔接免 Root Shizuku 无线调试自动激活）。
 */
public class AutoRestoreJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        final int jobId = params != null ? params.getJobId() : -1;
        final String trigger = jobId == AutoRestoreManager.JOB_ID_WIFI ? "job_wifi" : "job_delayed";
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    AutoRestoreManager.runSync(getApplicationContext(), trigger, false, false, true);
                } catch (Throwable t) {
                    LogStore.err("AutoRestoreJobService 执行异常", t);
                } finally {
                    jobFinished(params, false);
                }
            }
        }, "NRFR-AutoJob");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
