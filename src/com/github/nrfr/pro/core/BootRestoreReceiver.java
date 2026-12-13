package com.github.nrfr.pro.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机完成 / 应用覆盖升级 / SIM 就绪广播接收器：
 * 1) 拉起本应用进程，促使 Shizuku 的 IProcessObserver 立即向 NrfrShizukuProvider 补推 Binder；
 * 2) 若 Shizuku 已就绪则当场静默恢复所有守护卡槽；
 * 3) 若刚开机 Shizuku 尚未启动，则预约系统 JobScheduler（20s 延时 + Wi-Fi 联网自动触发）并发送待恢复提醒。
 */
public class BootRestoreReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(final Context context, Intent intent) {
        if (context == null || intent == null) return;
        final String action = intent.getAction();
        if (action == null) return;

        final Context appCtx = context.getApplicationContext();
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
            // 仅响应最终 LOADED 状态，不再响应过渡态 READY，避免双广播连续撞击系统服务
            String ss = intent.getStringExtra("ss");
            if (!"LOADED".equals(ss)) {
                return;
            }
            trigger = "sim_loaded";
            isBoot = false;
        } else {
            return;
        }

        // 冷却期 / 已有任务在跑 / 全部守护卡槽本轮均已熔断时直接静默放行，绝不拉起后台线程与提权通道
        if (!isBoot && !AutoRestoreManager.shouldAcceptBackgroundBroadcast(appCtx, trigger)) {
            return;
        }

        LogStore.init(appCtx);
        LogStore.info("BootRestoreReceiver 收到事件: " + action + " (" + trigger + ")");

        final PendingResult pr = goAsync();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // 开机时先短暂等待 Shizuku Binder（最多 ~4.8s，安全处于 BroadcastReceiver 10s 限制内）
                    AutoRestoreManager.runSync(appCtx, trigger, isBoot, false, isBoot);
                } catch (Throwable err) {
                    LogStore.err("BootRestoreReceiver 执行异常", err);
                } finally {
                    try {
                        pr.finish();
                    } catch (Throwable ignored) {}
                }
            }
        }, "NRFR-BootRestore");
        t.start();
    }
}
