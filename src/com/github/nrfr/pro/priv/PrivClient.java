package com.github.nrfr.pro.priv;

import android.app.IInstrumentationWatcher;
import android.app.IUiAutomationConnection;
import android.app.UiAutomationConnection;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.IBinder;
import com.github.nrfr.pro.core.LogStore;
import com.github.nrfr.pro.core.OriginBackupStore;
import com.github.nrfr.pro.core.SimInspector;
import com.github.nrfr.pro.model.SimAuditInfo;
import com.github.nrfr.pro.model.StealthResult;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * 零闪退提权客户端：使用 ActivityManager.INSTR_FLAG_NO_RESTART (0x8)
 * 在不杀宿主进程的前提下借用 Shell 权限身份执行多层级 SIM 掩埋、双卡批处理恢复与还原。
 */
public final class PrivClient {
    public static final String INSTRUMENTATION = "com.github.nrfr.pro.priv.PrivInstrumentation";
    // ActivityManager.INSTR_FLAG_NO_RESTART = 1 << 3 = 8
    private static final int INSTR_FLAG_NO_RESTART = 8;
    private static final Object INSTR_LOCK = new Object();

    private PrivClient() {}

    public static void ensureHiddenApiBypass() {
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
        } catch (Throwable ignored) {}
    }

    static Object activityManager() throws Exception {
        ensureHiddenApiBypass();
        IBinder raw = SimInspector.getSystemServiceBinder("activity");
        if (raw == null) {
            throw new IllegalStateException("系统 activity 服务不可用");
        }
        IBinder wrapped = new ShizukuBinderWrapper(raw);
        Class<?> stub = Class.forName("android.app.IActivityManager$Stub");
        Object am = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
        if (am == null) {
            throw new IllegalStateException("无法获取 IActivityManager");
        }
        return am;
    }

    public static StealthResult applyStealth(
            Context context,
            SimAuditInfo sim,
            String countryCode,
            String carrierName,
            String shortName,
            String mccMnc,
            boolean deepMode
    ) {
        long t0 = System.currentTimeMillis();
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (sim == null || sim.subId <= 0) {
            return new StealthResult(false, false, false, -1,
                    "未选择有效 SIM 卡", "请先选择需要掩埋的 SIM 卡槽", "", 0);
        }
        String iso = countryCode == null ? "" : countryCode.trim().toLowerCase(Locale.ROOT);
        if (iso.length() != 2 || !Character.isLetter(iso.charAt(0)) || !Character.isLetter(iso.charAt(1))) {
            return new StealthResult(false, false, false, sim.subId,
                    "国家码格式不正确", "请输入有效的 2 位字母 ISO 国家码（如 JP、US、GB）", "", 0);
        }
        String cleanMccMnc = mccMnc == null ? "" : mccMnc.trim();
        if (deepMode && !cleanMccMnc.isEmpty() && (!cleanMccMnc.matches("\\d{5,6}"))) {
            return new StealthResult(false, false, false, sim.subId,
                    "MCC/MNC 格式不正确", "深度模式下的 MCC+MNC 需为 5~6 位纯数字（如 44010、310260）", "", 0);
        }

        // 首次写入前自动备份原始卡信息，保障可精准还原
        OriginBackupStore.backupIfAbsent(context, sim);

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_SET);
        args.putInt("subId", sim.subId);
        args.putInt("slotIndex", sim.slotIndex);
        args.putString("iso", iso);
        args.putString("carrier", carrierName == null ? "" : carrierName.trim());
        args.putString("shortName", shortName == null ? "" : shortName.trim());
        args.putString("mccMnc", cleanMccMnc);
        args.putBoolean("deepMode", deepMode);

        Bundle res = runInstrumentation(context, args);
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err("Instrumentation 无回传结果 (sub=" + sim.subId + ")", null);
            return new StealthResult(false, false, false, sim.subId,
                    "应用失败", "提权执行未返回结果，请检查 Shizuku 状态", "请打开运行日志查看详情", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        String msg = res.getString("msg", ok ? "已应用" : "未知错误");
        String detail = res.getString("detail", "");
        String upperIso = iso.toUpperCase(Locale.ROOT);
        String targetLabel = upperIso + (carrierName != null && !carrierName.isEmpty() ? (" · " + carrierName) : "")
                + (deepMode && !cleanMccMnc.isEmpty() ? (" (" + cleanMccMnc + ")") : "");

        if (ok) {
            OriginBackupStore.saveLastChoice(context, sim.subId, upperIso, carrierName, shortName, cleanMccMnc);
            OriginBackupStore.saveActiveProfile(context, sim.subId, sim.slotIndex, upperIso, carrierName, shortName, cleanMccMnc, deepMode);
            String title = partial ? ("部分层已生效：" + targetLabel) : ("掩埋成功：" + targetLabel);
            return new StealthResult(true, partial, false, sim.subId, title, msg, detail, elapsed);
        } else {
            return new StealthResult(false, false, false, sim.subId,
                    "掩埋失败：" + targetLabel, msg, detail, elapsed);
        }
    }

    /**
     * 单次 Instrumentation 批量恢复多张 SIM 卡（供重启 / Shizuku 就绪自动恢复使用）。
     */
    public static StealthResult applyStealthBatch(
            Context context,
            List<OriginBackupStore.ActiveProfile> targets,
            String trigger
    ) {
        long t0 = System.currentTimeMillis();
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (targets == null || targets.isEmpty()) {
            return new StealthResult(true, false, false, -1, "无需恢复", "当前所有守护卡槽均已生效", "", 0);
        }

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_BATCH_SET);
        args.putString("trigger", trigger == null ? "auto" : trigger);
        args.putInt("count", targets.size());
        for (int i = 0; i < targets.size(); i++) {
            OriginBackupStore.ActiveProfile p = targets.get(i);
            args.putInt("subId_" + i, p.subId);
            args.putInt("slotIndex_" + i, p.slotIndex);
            args.putString("iso_" + i, p.iso.toLowerCase(Locale.ROOT));
            args.putString("carrier_" + i, p.carrier);
            args.putString("shortName_" + i, p.shortName);
            args.putString("mccMnc_" + i, p.mccMnc);
            args.putBoolean("deepMode_" + i, p.deepMode);
        }

        Bundle res = runInstrumentation(context, args);
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err("批量自动恢复 Instrumentation 无回传结果 (trigger=" + trigger + ")", null);
            return new StealthResult(false, false, false, -1,
                    "自动恢复失败", "提权执行未返回结果，请检查 Shizuku 状态", "", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        int okCount = res.getInt("okCount", 0);
        int totalCount = res.getInt("totalCount", targets.size());
        String msg = res.getString("msg", ok ? "已自动恢复" : "自动恢复失败");
        String detail = res.getString("detail", "");
        String title = ok
                ? (partial ? ("已部分自动恢复 (" + okCount + "/" + totalCount + " 卡)") : ("已自动恢复重启前配置"))
                : "自动恢复失败";
        return new StealthResult(ok, partial, false, targets.get(0).subId, title, msg, detail, elapsed);
    }

    public static StealthResult resetStealth(Context context, SimAuditInfo sim) {
        long t0 = System.currentTimeMillis();
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (sim == null || sim.subId <= 0) {
            return new StealthResult(false, false, true, -1,
                    "未选择有效 SIM 卡", "请先选择要还原的 SIM 卡槽", "", 0);
        }
        // 先解除自动恢复守护，防止系统广播导致自动恢复与手动还原冲突
        OriginBackupStore.clearActiveProfile(context, sim.subId);
        OriginBackupStore.OriginSnapshot backup = OriginBackupStore.getBackup(context, sim.subId);

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_RESET);
        args.putInt("subId", sim.subId);
        args.putInt("slotIndex", sim.slotIndex);
        args.putString("origSimOp", backup.origSimOp);
        args.putString("origSimName", backup.origSimName);
        args.putString("origDisplayName", backup.origDisplayName);

        Bundle res = runInstrumentation(context, args);
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err("还原失败：Instrumentation 无回传结果 (sub=" + sim.subId + ")", null);
            return new StealthResult(false, false, true, sim.subId,
                    "还原失败", "提权执行未返回结果，请检查 Shizuku 状态", "", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        String msg = res.getString("msg", ok ? "已还原" : "还原失败");
        String detail = res.getString("detail", "");
        if (ok) {
            return new StealthResult(true, partial, true, sim.subId,
                    "已还原 SIM " + sim.getSlotNumber() + " 原始配置", msg, detail, elapsed);
        } else {
            return new StealthResult(false, false, true, sim.subId,
                    "还原失败 (SIM " + sim.getSlotNumber() + ")", msg, detail, elapsed);
        }
    }

    private static Bundle runInstrumentation(Context context, Bundle args) {
        synchronized (INSTR_LOCK) {
            final CountDownLatch latch = new CountDownLatch(1);
            final Bundle[] holder = new Bundle[1];

            IInstrumentationWatcher watcher = new IInstrumentationWatcher.Stub() {
                @Override
                public void instrumentationStatus(ComponentName name, int resultCode, Bundle results) {}

                @Override
                public void instrumentationFinished(ComponentName name, int resultCode, Bundle results) {
                    holder[0] = results;
                    latch.countDown();
                }
            };

            try {
                Object am = activityManager();
                Method startInstr = am.getClass().getMethod(
                        "startInstrumentation",
                        ComponentName.class,
                        String.class,
                        int.class,
                        Bundle.class,
                        IInstrumentationWatcher.class,
                        IUiAutomationConnection.class,
                        int.class,
                        String.class
                );
                ComponentName cn = new ComponentName(context.getPackageName(), INSTRUMENTATION);
                UiAutomationConnection uac = new UiAutomationConnection();

                // 优先使用 INSTR_FLAG_NO_RESTART (8)：完全不杀宿主进程，零闪退零重启！
                boolean started = Boolean.TRUE.equals(
                        startInstr.invoke(am, cn, null, INSTR_FLAG_NO_RESTART, args, watcher, uac, 0, null));
                if (!started) {
                    LogStore.warn("INSTR_FLAG_NO_RESTART 被系统拒绝，尝试回退普通模式 (flags=0)");
                    started = Boolean.TRUE.equals(
                            startInstr.invoke(am, cn, null, 0, args, watcher, new UiAutomationConnection(), 0, null));
                }
                if (!started) {
                    Bundle err = new Bundle();
                    err.putBoolean("ok", false);
                    err.putString("msg", "startInstrumentation 被系统拒绝（请确认 Shizuku 正常运行并已授权）");
                    return err;
                }

                if (!latch.await(25L, TimeUnit.SECONDS)) {
                    Bundle err = new Bundle();
                    err.putBoolean("ok", false);
                    err.putString("msg", "执行超时 (25s)，请检查 Shizuku 服务状态");
                    return err;
                }
                // 留 120ms 给 AMS 完成 ActiveInstrumentation 清理，防止背靠背调用竞态
                try { Thread.sleep(120L); } catch (InterruptedException ignored) {}
                return holder[0];
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                LogStore.err("startInstrumentation 调用失败", cause);
                Bundle err = new Bundle();
                err.putBoolean("ok", false);
                err.putString("msg", cause.getClass().getSimpleName() + ": " + cause.getMessage());
                err.putString("detail", String.valueOf(cause));
                return err;
            }
        }
    }
}
