package com.github.nrfr.pro.priv;

import android.content.Context;
import android.os.SystemClock;
import android.util.Base64;
import com.github.nrfr.pro.core.LogStore;
import com.github.nrfr.pro.core.OriginBackupStore;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * 原生 Root (su / Magisk / KernelSU / APatch) 通道管理器：
 * 1) 无感探测 su 二进制（绝不主动弹授权框打扰免 Root 用户）；
 * 2) 按需申请与缓存 Root 授权状态，自动识别 Magisk / KernelSU / APatch 版本标签；
 * 3) 通过 su + /system/bin/app_process 拉起独立 UID 0 进程执行 RootMain，
 *    采用 Base64(JSON) 经由 stdin/stdout 传输，100% 防注入、免重启、零闪退。
 */
public final class RootShell {
    private static final Object ROOT_LOCK = new Object();
    private static final long CACHE_TTL_MS = 15_000L;

    private static final String[] SU_PATHS = {
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/vendor/bin/su",
            "/product/bin/su",
            "/apex/com.android.runtime/bin/su",
            "/data/adb/magisk/su",
            "/data/adb/ksu/bin/ksu",
            "/data/adb/ap/bin/su"
    };

    private static volatile boolean cachedGranted = false;
    private static volatile long cachedCheckedAtMs = 0L;
    private static volatile String cachedSuLabel = "";

    public static final class ExecResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;
        public final boolean timedOut;

        public ExecResult(int exitCode, String stdout, String stderr, boolean timedOut) {
            this.exitCode = exitCode;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
            this.timedOut = timedOut;
        }
    }

    private RootShell() {}

    /**
     * 仅检测文件系统 PATH 与常见路径是否存在 su（不执行 su，不会弹出 Magisk/KernelSU 授权弹窗）。
     */
    public static boolean hasSuBinary() {
        for (String p : SU_PATHS) {
            try {
                File f = new File(p);
                if (f.exists()) return true;
            } catch (Throwable ignored) {}
        }
        try {
            String pathEnv = System.getenv("PATH");
            if (pathEnv != null) {
                for (String dir : pathEnv.split(":")) {
                    if (dir == null || dir.isEmpty()) continue;
                    File f = new File(dir, "su");
                    if (f.exists()) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static String getCachedSuLabel() {
        return cachedSuLabel == null ? "" : cachedSuLabel;
    }

    public static boolean isCachedGranted() {
        return cachedGranted;
    }

    public static void invalidateCache() {
        cachedCheckedAtMs = 0L;
    }

    /**
     * 检测（或主动请求）Root 授权状态。
     * @param forceRefresh 是否忽略短时缓存重新执行 su -c id
     * @param interactiveRequest 是否由用户主动触发（给予更长超时等待点击 Magisk/KSU 授权弹窗）
     */
    public static boolean checkRootAccess(Context context, boolean forceRefresh, boolean interactiveRequest) {
        long now = SystemClock.elapsedRealtime();
        if (!forceRefresh && cachedCheckedAtMs > 0 && (now - cachedCheckedAtMs) < CACHE_TTL_MS) {
            return cachedGranted;
        }

        synchronized (ROOT_LOCK) {
            now = SystemClock.elapsedRealtime();
            if (!forceRefresh && cachedCheckedAtMs > 0 && (now - cachedCheckedAtMs) < CACHE_TTL_MS) {
                return cachedGranted;
            }

            long timeoutMs = interactiveRequest ? 18_000L : 5_000L;
            ExecResult idRes = runSuCommand("id; su -v 2>/dev/null || true", null, timeoutMs);
            boolean ok = !idRes.timedOut && idRes.exitCode == 0 && idRes.stdout.contains("uid=0");

            cachedGranted = ok;
            cachedCheckedAtMs = SystemClock.elapsedRealtime();
            if (ok) {
                cachedSuLabel = parseSuLabel(idRes.stdout);
                if (context != null) {
                    OriginBackupStore.setRootEverGranted(context, true);
                }
                LogStore.info("Root 授权检测通过 (" + (cachedSuLabel.isEmpty() ? "uid=0" : cachedSuLabel) + ")");
            } else {
                String errReason = idRes.timedOut
                        ? "超时"
                        : ("exit=" + idRes.exitCode + (idRes.stderr.isEmpty() ? "" : (" " + idRes.stderr.trim())));
                LogStore.info("Root 授权未就绪: " + errReason);
            }
            return ok;
        }
    }

    /**
     * 在非交互状态下判断是否应静默探测 Root：
     * - 当用户显式选择了 ROOT 模式；
     * - 或处于 AUTO 模式且历史上曾授权过 Root。
     */
    public static boolean isRootUsableQuietly(Context context) {
        PrivMode mode = context != null ? OriginBackupStore.getPrivMode(context) : PrivMode.AUTO;
        if (mode == PrivMode.SHIZUKU) return false;
        if (mode == PrivMode.ROOT) {
            return checkRootAccess(context, false, false);
        }
        // AUTO 模式下：仅当曾经成功授权过 Root 时才静默探测，避免在未授权设备上意外弹 su 窗
        if (context != null && OriginBackupStore.wasRootEverGranted(context)) {
            return checkRootAccess(context, false, false);
        }
        return cachedGranted;
    }

    /**
     * 通过 su + app_process 执行 RootMain 并返回结构化 JSON 结果。
     */
    public static JSONObject callRootMain(Context context, JSONObject request, long timeoutMs) {
        if (context == null || request == null) return null;
        String apkPath = null;
        try {
            apkPath = context.getApplicationInfo().sourceDir;
        } catch (Throwable ignored) {}
        if (apkPath == null || apkPath.isEmpty()) {
            LogStore.err("RootShell 无法获取应用 APK 路径", null);
            return null;
        }

        // 防止路径中出现意外单引号导致 shell 语法破坏
        String safeApk = apkPath.replace("'", "'\\''");
        String cmd = "APP_PROC=/system/bin/app_process; "
                + "[ -x /system/bin/app_process64 ] && APP_PROC=/system/bin/app_process64; "
                + "export ANDROID_DATA=/data; "
                + "export CLASSPATH='" + safeApk + "'; "
                + "exec \"$APP_PROC\" /system/bin --nice-name=nrfr_root_worker "
                + "com.github.nrfr.pro.priv.RootMain -stdin";

        byte[] reqBytes = request.toString().getBytes(StandardCharsets.UTF_8);
        String reqB64 = Base64.encodeToString(reqBytes, Base64.NO_WRAP) + "\n";

        synchronized (ROOT_LOCK) {
            ExecResult res = runSuCommand(cmd, reqB64, timeoutMs);
            if (res.timedOut) {
                LogStore.err("RootMain 执行超时 (" + timeoutMs + "ms)", null);
                return null;
            }
            JSONObject parsed = extractJsonResponse(res.stdout);
            if (parsed != null) {
                cachedGranted = true;
                cachedCheckedAtMs = SystemClock.elapsedRealtime();
                return parsed;
            }

            // 如果失败且没有标记输出，记录完整诊断信息
            String errSummary = res.stderr.trim();
            if (errSummary.isEmpty()) errSummary = res.stdout.trim();
            if (errSummary.length() > 260) errSummary = errSummary.substring(0, 260) + "…";
            LogStore.err("RootMain 无有效回传 (exit=" + res.exitCode + "): " + errSummary, null);

            // 若 exitCode 非 0 且包含 denied/permission，刷新授权缓存
            String low = (res.stderr + " " + res.stdout).toLowerCase();
            if (res.exitCode != 0 && (low.contains("denied") || low.contains("permission") || low.contains("not found"))) {
                cachedGranted = false;
                cachedCheckedAtMs = SystemClock.elapsedRealtime();
            }
            return null;
        }
    }

    private static JSONObject extractJsonResponse(String stdout) {
        if (stdout == null || stdout.isEmpty()) return null;
        int start = stdout.lastIndexOf(RootMain.RESP_BEGIN);
        if (start < 0) return null;
        int payloadStart = start + RootMain.RESP_BEGIN.length();
        int end = stdout.indexOf(RootMain.RESP_END, payloadStart);
        if (end < 0) return null;
        String b64 = stdout.substring(payloadStart, end).trim();
        if (b64.isEmpty()) return null;
        try {
            byte[] decoded = Base64.decode(b64, Base64.DEFAULT);
            return new JSONObject(new String(decoded, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            LogStore.err("解析 RootMain 回传 JSON 失败", t);
            return null;
        }
    }

    private static ExecResult runSuCommand(String shellCmd, String stdinData, long timeoutMs) {
        // 优先直接调用 "su"（兼容 Magisk 及 KernelSU/APatch 内核 execve hook 隐藏路径场景）
        ExecResult first = runBinaryCommand("su", shellCmd, stdinData, timeoutMs);
        if (first.exitCode != -2) {
            return first;
        }
        // 仅当 PATH 中无法启动 "su" 时，尝试已知绝对路径兜底
        for (String path : SU_PATHS) {
            File f = new File(path);
            if (!f.exists()) continue;
            ExecResult alt = runBinaryCommand(path, shellCmd, stdinData, timeoutMs);
            if (alt.exitCode != -2) {
                return alt;
            }
        }
        return first;
    }

    private static ExecResult runBinaryCommand(String suBin, String shellCmd, String stdinData, long timeoutMs) {
        Process proc = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(suBin, "-c", shellCmd);
            proc = pb.start();

            if (stdinData != null) {
                OutputStream os = proc.getOutputStream();
                os.write(stdinData.getBytes(StandardCharsets.UTF_8));
                os.flush();
                os.close();
            } else {
                try { proc.getOutputStream().close(); } catch (Throwable ignored) {}
            }

            final ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            final ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
            final InputStream stdoutStream = proc.getInputStream();
            final InputStream stderrStream = proc.getErrorStream();

            Thread tOut = new Thread(new Runnable() {
                @Override
                public void run() {
                    drainStream(stdoutStream, outBuf);
                }
            }, "NRFR-RootOut");
            Thread tErr = new Thread(new Runnable() {
                @Override
                public void run() {
                    drainStream(stderrStream, errBuf);
                }
            }, "NRFR-RootErr");
            tOut.start();
            tErr.start();

            boolean finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                try { proc.destroyForcibly(); } catch (Throwable ignored) {}
                tOut.join(300);
                tErr.join(300);
                return new ExecResult(
                        -1,
                        new String(outBuf.toByteArray(), StandardCharsets.UTF_8),
                        new String(errBuf.toByteArray(), StandardCharsets.UTF_8),
                        true
                );
            }

            tOut.join(1500);
            tErr.join(1500);
            return new ExecResult(
                    proc.exitValue(),
                    new String(outBuf.toByteArray(), StandardCharsets.UTF_8),
                    new String(errBuf.toByteArray(), StandardCharsets.UTF_8),
                    false
            );
        } catch (java.io.IOException ioe) {
            if (proc != null) {
                try { proc.destroyForcibly(); } catch (Throwable ignored) {}
            }
            return new ExecResult(-2, "", "IOException: " + ioe.getMessage(), false);
        } catch (Throwable t) {
            if (proc != null) {
                try { proc.destroyForcibly(); } catch (Throwable ignored) {}
            }
            return new ExecResult(-1, "", t.getClass().getSimpleName() + ": " + t.getMessage(), false);
        }
    }

    private static void drainStream(InputStream in, ByteArrayOutputStream out) {
        byte[] buf = new byte[4096];
        try {
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        } catch (Throwable ignored) {
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static String parseSuLabel(String stdout) {
        if (stdout == null) return "Root";
        String[] lines = stdout.split("\\r?\\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("uid=")) continue;
            String low = line.toLowerCase();
            if (low.contains("magisk")) return "Magisk (" + trimTag(line) + ")";
            if (low.contains("kernelsu") || low.contains("ksu")) return "KernelSU (" + trimTag(line) + ")";
            if (low.contains("apatch")) return "APatch (" + trimTag(line) + ")";
            if (low.contains("supersu")) return "SuperSU";
            if (line.length() <= 32) return line;
        }
        return "Root su";
    }

    private static String trimTag(String s) {
        String t = s.trim();
        return t.length() > 22 ? t.substring(0, 22) : t;
    }
}
