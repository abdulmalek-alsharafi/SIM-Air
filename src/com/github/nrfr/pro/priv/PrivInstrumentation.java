package com.github.nrfr.pro.priv;

import android.app.Instrumentation;
import android.os.Bundle;
import com.github.nrfr.pro.core.LogStore;

/**
 * 在 INSTR_FLAG_NO_RESTART 模式下运行于宿主进程：
 * 异步派生工作线程执行 PrivRunner，确保不阻塞主 UI 线程渲染动画。
 */
public class PrivInstrumentation extends Instrumentation {
    @Override
    public void onCreate(final Bundle arguments) {
        super.onCreate(arguments);
        final Bundle argsCopy = arguments != null ? new Bundle(arguments) : new Bundle();
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                Bundle result;
                try {
                    result = PrivRunner.run(getContext(), argsCopy);
                } catch (Throwable t) {
                    LogStore.err("PrivInstrumentation 执行崩溃", t);
                    result = new Bundle();
                    result.putBoolean("ok", false);
                    result.putString("msg", String.valueOf(t));
                }
                finish(-1, result);
            }
        }, "NRFR-PRO-PrivWorker");
        worker.start();
    }
}
