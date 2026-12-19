package com.simair.app.core;

import android.content.Context;
import android.os.Bundle;
import com.simair.app.i18n.L;
import com.simair.app.priv.PrivClient;
import rikka.shizuku.ShizukuProvider;

/**
 * Enhanced ShizukuProvider:
 * when the Shizuku service starts (wireless-debugging auto-start at boot,
 * root auto-start, or the user tapping start) and pushes its Binder to this
 * app, it immediately triggers an idempotent check on a background thread --
 * even if SIM Air was never opened -- and seamlessly restores the SIM masking
 * configuration that a restart cleared.
 */
public class SimAirShizukuProvider extends ShizukuProvider {

    @Override
    public boolean onCreate() {
        PrivClient.ensureHiddenApiBypass();
        Context ctx = getContext();
        if (ctx != null) {
            L.init(ctx);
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
                L.init(ctx);
                LogStore.info(L.t("SimAirShizukuProvider received the Shizuku Binder; triggering a post-restart restore check",
                        "استلم موفّر Shizuku رابط Binder؛ جارٍ بدء فحص الاستعادة بعد إعادة التشغيل"));
                AutoRestoreManager.triggerAsync(ctx, "shizuku_binder", false, false);
            }
        }
        return result;
    }
}
