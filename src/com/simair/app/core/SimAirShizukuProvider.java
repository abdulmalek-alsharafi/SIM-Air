package com.simair.app.core;

import android.content.Context;
import android.os.Bundle;
import com.simair.app.priv.PrivClient;
import rikka.shizuku.ShizukuProvider;

/**
 * 增强型 ShizukuProvider：
 * 当 Shizuku 服务启动（开机无线调试自启 / Root 自启 / 用户手动点启动）向本应用推送 Binder 时，
 * 即使 SIM Air 未打开，也在后台线程立即触发一次幂等检查并无感恢复被重启清空的 SIM 掩埋配置。
 */
public class SimAirShizukuProvider extends ShizukuProvider {

    @Override
    public boolean onCreate() {
        PrivClient.ensureHiddenApiBypass();
        Context ctx = getContext();
        if (ctx != null) {
            LogStore.init(ctx);
        }
        return super.onCreate();
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        PrivClient.ensureHiddenApiBypass();
        Bundle result = super.call(method, arg, extras);
        if (result != null && METHOD_SEND_BINDER.equals(method)) {
            Context ctx = getContext();
            if (ctx != null) {
                LogStore.info("SimAirShizukuProvider 收到 Shizuku Binder，触发重启恢复检查");
                AutoRestoreManager.triggerAsync(ctx, "shizuku_binder", false, false);
            }
        }
        return result;
    }
}
