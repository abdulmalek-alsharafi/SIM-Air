package com.simair.app.priv;

import android.app.Instrumentation;
import android.os.Bundle;
import com.simair.app.core.LogStore;
import com.simair.app.i18n.L;

/**
 * Runs in the host app process under INSTR_FLAG_NO_RESTART:
 * spawns a worker thread to run PrivRunner so the main UI thread
 * animation rendering is never blocked.
 */
public class PrivInstrumentation extends Instrumentation {
    @Override
    public void onCreate(final Bundle arguments) {
        super.onCreate(arguments);
        // Same process and prefs as the app, so the in-app language
        // choice applies to every string PrivRunner composes.
        L.init(getContext());
        final Bundle argsCopy = arguments != null ? new Bundle(arguments) : new Bundle();
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                Bundle result;
                try {
                    result = PrivRunner.run(getContext(), argsCopy);
                } catch (Throwable t) {
                    LogStore.err(L.t("PrivInstrumentation crashed",
                            "تعطّل تنفيذ PrivInstrumentation"), t);
                    result = new Bundle();
                    result.putBoolean("ok", false);
                    result.putString("msg", String.valueOf(t));
                }
                finish(-1, result);
            }
        }, "SimAir-PrivWorker");
        worker.start();
    }
}
