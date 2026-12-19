package com.simair.app.priv;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Base64;
import com.simair.app.core.LogStore;
import com.simair.app.core.OriginBackupStore;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * 原生 Root (Magisk / Kitsune / KernelSU / KernelSU Next / SukiSU / APatch / SuperSU) 通道管理器：
 * 1) 兼容 KernelSU / APatch 内核隐藏 su 场景：联合检测 su 路径、/debug_ramdisk/su 与已安装 Root 管理器包名；
 * 2) 多策略容错提权：自动在「su -c」「su stdin 交互管道」「su --mount-master」间切换并缓存有效策略，
 *    修复部分 Root 环境下 su -c 参数截断、stdin EOF 竞争或命名空间隔离导致的无法使用问题；
 * 3) 请求负载改由环境变量 SIMAIR_REQ_B64 传入 RootMain（杜绝 su 守护进程提前关闭 stdin 丢包），
 *    并自动匹配 64/32 位 app_process 与无 --nice-name / 自定义 ANDROID_DATA 兜底。
 */
public final class RootShell {
    private static final Object ROOT_LOCK = new Object();
    private static final long CACHE_TTL_MS = 15_000L;

    private static final String[] SU_PATHS = {
            "/debug_ramdisk/su",
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/vendor/bin/su",
            "/product/bin/su",
            "/system_ext/bin/su",
            "/odm/bin/su",
            "/apex/com.android.runtime/bin/su",
            "/data/adb/magisk/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ksu/bin/ksu",
            "/data/adb/ap/bin/su",
            "/data/local/tmp/su"
    };

    private static final String[] MAGISK_MARKERS = {
            "/debug_ramdisk/.magisk",
            "/sbin/.magisk",
            "/system/bin/magisk",
            "/dev/magisk"
    };

    private static final String[][] ROOT_MANAGER_PKGS = {
            {"me.weishu.kernelsu", "KernelSU"},
            {"com.rifsxd.ksunext", "KernelSU Next"},
            {"com.sukisu.ultra", "SukiSU Ultra"},
            {"me.shirkneh.sukisu", "SukiSU"},
            {"me.bmax.apatch", "APatch"},
            {"com.topjohnwu.magisk", "Magisk"},
            {"io.github.huskydg.magisk", "Kitsune Mask"},
            {"eu.chainfire.supersu", "SuperSU"}
    };

    private static volatile boolean cachedGranted = false;
    private static volatile long cachedCheckedAtMs = 0L;
    private static volatile String cachedSuLabel = "";
    private static volatile String cachedSuBin = null;
    private static volatile boolean cachedUseStdinMode = false;
    private static volatile boolean cachedUseMountMaster = false;
    private static volatile String lastErrorDetail = "";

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
     * 仅检测文件系统 PATH 与常见路径是否存在 su（不执行 su，不会弹出授权弹窗）。
     */
    public static boolean hasSuBinary() {
        for (String p : SU_PATHS) {
            try {
                if (new File(p).exists()) return true;
            } catch (Throwable ignored) {}
        }
        for (String m : MAGISK_MARKERS) {
            try {
                if (new File(m).exists()) return true;
            } catch (Throwable ignored) {}
        }
        try {
            String pathEnv = System.getenv("PATH");
            if (pathEnv != null) {
                for (String dir : pathEnv.split(":")) {
                    if (dir == null || dir.isEmpty()) continue;
                    if (new File(dir, "su").exists()) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /**
     * 检测已安装的常见 Root 管理器（专门解决 KernelSU / APatch 在未授权前对普通 App 隐藏 su 文件的问题）。
     */
    public static String detectInstalledRootManager(Context context) {
        if (context == null) return "";
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) return "";
            for (String[] pair : ROOT_MANAGER_PKGS) {
                try {
                    pm.getPackageInfo(pair[0], 0);
                    return pair[1];
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return "";
    }

    /**
     * 综合判断设备是否存在 Root 环境（su 二进制、Magisk 标记或已安装 Root 管理器）。
     */
    public static boolean hasRootEnvironment(Context context) {
        return hasSuBinary() || !detectInstalledRootManager(context).isEmpty();
    }

    public static boolean isKernelSuOrApatch(Context context) {
        String mgr = detectInstalledRootManager(context);
        if (mgr.isEmpty()) mgr = cachedSuLabel;
        if (mgr == null) return false;
        String low = mgr.toLowerCase(Locale.ROOT);
        return low.contains("kernelsu") || low.contains("ksu") || low.contains("sukisu") || low.contains("apatch");
    }

    public static String getCachedSuLabel() {
        return cachedSuLabel == null ? "" : cachedSuLabel;
    }

    public static String getLastErrorDetail() {
        return lastErrorDetail == null ? "" : lastErrorDetail;
    }

    public static boolean isCachedGranted() {
        return cachedGranted;
    }

    public static void invalidateCache() {
        cachedCheckedAtMs = 0L;
        cachedSuBin = null;
        cachedUseStdinMode = false;
        cachedUseMountMaster = false;
    }

    /**
     * 检测（或主动请求）Root 授权状态。
     * @param forceRefresh 是否忽略短时缓存重新执行检测
     * @param interactiveRequest 是否由用户主动触发（给予更长超时等待点击 Magisk 授权弹窗）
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

            long timeoutMs = interactiveRequest ? 20_000L : 5_000L;
            // 在 UID 0 shell 内直接探测管理器类型与版本，不再嵌套调用 su -v 避免部分 su 挂起或二次弹框
            String probeCmd = "id; "
                    + "if [ -x /data/adb/ksud ]; then echo \"KSU:$(/data/adb/ksud -V 2>/dev/null)\"; "
                    + "elif [ -d /data/adb/ksu ]; then echo 'KSU:KernelSU'; "
                    + "elif [ -x /data/adb/apd ]; then echo \"AP:$(/data/adb/apd -V 2>/dev/null)\"; "
                    + "elif [ -d /data/adb/ap ]; then echo 'AP:APatch'; "
                    + "elif command -v magisk >/dev/null 2>&1; then echo \"MGK:$(magisk -v 2>/dev/null)\"; "
                    + "else true; fi";

            ExecResult idRes = runSuCommandWithFallback(probeCmd, timeoutMs, true);
            boolean ok = !idRes.timedOut && idRes.stdout.contains("uid=0");

            cachedGranted = ok;
            cachedCheckedAtMs = SystemClock.elapsedRealtime();
            if (ok) {
                String parsed = parseSuLabel(idRes.stdout);
                if (parsed.isEmpty() || "Root su".equals(parsed)) {
                    String mgrPkg = detectInstalledRootManager(context);
                    if (!mgrPkg.isEmpty()) parsed = mgrPkg;
                }
                cachedSuLabel = parsed;
                lastErrorDetail = "";
                if (context != null) {
                    OriginBackupStore.setRootEverGranted(context, true);
                }
                LogStore.info("Root 授权检测通过 (" + (cachedSuLabel.isEmpty() ? "uid=0" : cachedSuLabel)
                        + ", bin=" + (cachedSuBin == null ? "su" : cachedSuBin)
                        + (cachedUseStdinMode ? ", stdin" : ", -c")
                        + (cachedUseMountMaster ? ", -mm" : "") + ")");
            } else {
                String errReason = idRes.timedOut
                        ? "等待 Root 授权超时"
                        : ("exit=" + idRes.exitCode + (idRes.stderr.isEmpty() ? "" : (" " + idRes.stderr.trim())));
                lastErrorDetail = errReason;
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
        if (context != null && OriginBackupStore.wasRootEverGranted(context)) {
            return checkRootAccess(context, false, false);
        }
        return cachedGranted;
    }

    /**
     * 通过 su + app_process 执行 RootMain 并返回结构化 JSON 结果。
     * 采用环境变量 SIMAIR_REQ_B64 传递 Base64 请求，彻底避免部分 su 实现关闭/截断 stdin 的兼容性问题。
     */
    public static JSONObject callRootMain(Context context, JSONObject request, long timeoutMs) {
        if (context == null || request == null) return null;
        String apkPath = null;
        try {
            apkPath = context.getApplicationInfo().sourceDir;
        } catch (Throwable ignored) {}
        if (apkPath == null || apkPath.isEmpty()) {
            lastErrorDetail = "无法获取应用 APK 路径";
            LogStore.err("RootShell 无法获取应用 APK 路径", null);
            return null;
        }

        String safeApk = apkPath.replace("'", "'\\''");
        byte[] reqBytes = request.toString().getBytes(StandardCharsets.UTF_8);
        String reqB64 = Base64.encodeToString(reqBytes, Base64.NO_WRAP);

        String primaryCmd = buildAppProcessCmd(safeApk, reqB64, true, false);
        String fallbackCmd = buildAppProcessCmd(safeApk, reqB64, false, true);

        synchronized (ROOT_LOCK) {
            ExecResult res = runSuCommandWithFallback(primaryCmd, timeoutMs, false);
            if (!res.timedOut) {
                JSONObject parsed = extractJsonResponse(res.stdout);
                if (parsed != null) {
                    cachedGranted = true;
                    cachedCheckedAtMs = SystemClock.elapsedRealtime();
                    lastErrorDetail = "";
                    return parsed;
                }
            }

            // 若首次启动 app_process 失败（常见于部分 ROM 拒收 --nice-name、/data/dalvik-cache 只读或挂载命名空间隔离），
            // 自动降级：无 --nice-name + /data/local/tmp ANDROID_DATA + 尝试 --mount-master
            String firstErr = summarizeExecErr(res);
            boolean looksDenied = isPermissionDeniedOutput(res);
            if (!res.timedOut && !looksDenied) {
                LogStore.warn("RootMain 首次执行未获回传，尝试兼容模式重跑: " + firstErr);
                ExecResult retry = runSuCommandWithFallback(fallbackCmd, timeoutMs, false);
                if (!retry.timedOut) {
                    JSONObject parsed2 = extractJsonResponse(retry.stdout);
                    if (parsed2 != null) {
                        cachedGranted = true;
                        cachedCheckedAtMs = SystemClock.elapsedRealtime();
                        lastErrorDetail = "";
                        return parsed2;
                    }
                }
                // 再试一次 --mount-master（适配 Magisk 隔离命名空间看不到 /data/app 的情况）
                if (!cachedUseMountMaster) {
                    String bin = cachedSuBin != null ? cachedSuBin : "su";
                    ExecResult mmRes = runBinaryCommand(bin, true, cachedUseStdinMode, fallbackCmd, timeoutMs);
                    if (!mmRes.timedOut) {
                        JSONObject parsed3 = extractJsonResponse(mmRes.stdout);
                        if (parsed3 != null) {
                            cachedUseMountMaster = true;
                            cachedGranted = true;
                            cachedCheckedAtMs = SystemClock.elapsedRealtime();
                            lastErrorDetail = "";
                            LogStore.info("RootMain 通过 --mount-master 兼容通道恢复成功");
                            return parsed3;
                        }
                    }
                    firstErr = summarizeExecErr(retry.exitCode != -2 ? retry : mmRes);
                } else {
                    firstErr = summarizeExecErr(retry);
                }
            }

            lastErrorDetail = res.timedOut ? ("执行超时 (" + timeoutMs + "ms)") : firstErr;
            LogStore.err("RootMain 无有效回传: " + lastErrorDetail, null);

            if (looksDenied) {
                cachedGranted = false;
                cachedCheckedAtMs = SystemClock.elapsedRealtime();
            }
            return null;
        }
    }

    private static String buildAppProcessCmd(String safeApk, String reqB64, boolean withNiceName, boolean altDataDir) {
        StringBuilder sb = new StringBuilder();
        sb.append("APP_PROC=/system/bin/app_process; ");
        sb.append("ARCH=$(uname -m 2>/dev/null); ");
        sb.append("case \"$ARCH\" in ");
        sb.append("*64*) [ -x /system/bin/app_process64 ] && APP_PROC=/system/bin/app_process64 ;; ");
        sb.append("*) [ -x /system/bin/app_process32 ] && APP_PROC=/system/bin/app_process32 ;; ");
        sb.append("esac; ");
        sb.append("export ANDROID_ROOT=/system; ");
        if (altDataDir) {
            sb.append("mkdir -p /data/local/tmp/simair_dc/dalvik-cache 2>/dev/null || true; ");
            sb.append("export ANDROID_DATA=/data/local/tmp/simair_dc; ");
        } else {
            sb.append("export ANDROID_DATA=/data; ");
        }
        sb.append("export TMPDIR=/data/local/tmp; ");
        sb.append("export CLASSPATH='").append(safeApk).append("'; ");
        sb.append("export SIMAIR_REQ_B64='").append(reqB64).append("'; ");
        sb.append("cd /data/local/tmp 2>/dev/null || cd /; ");
        sb.append("\"$APP_PROC\" /system/bin ");
        if (withNiceName) {
            sb.append("--nice-name=simair_root_worker ");
        }
        sb.append("com.simair.app.priv.RootMain -env");
        return sb.toString();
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

    private static ExecResult runSuCommandWithFallback(String shellCmd, long timeoutMs, boolean isIdProbe) {
        List<String> candidates = collectSuCandidates();
        ExecResult bestErr = new ExecResult(-2, "", "未找到可执行 su", false);

        for (int idx = 0; idx < candidates.size(); idx++) {
            String bin = candidates.get(idx);
            boolean tryStdinFirst = cachedUseStdinMode && bin.equals(cachedSuBin);
            boolean useMm = cachedUseMountMaster && bin.equals(cachedSuBin);

            ExecResult r1 = runBinaryCommand(bin, useMm, tryStdinFirst, shellCmd, timeoutMs);
            if (isSuccessfulOutput(r1, isIdProbe)) {
                cachedSuBin = bin;
                cachedUseStdinMode = tryStdinFirst;
                cachedUseMountMaster = useMm;
                return r1;
            }
            if (r1.timedOut) {
                return r1;
            }
            if (r1.exitCode != -2) {
                bestErr = r1;
            }

            // 如果二进制确实被拉起但模式不兼容（例如部分 su 不支持 -c 或参数被截断），切换 stdin 交互管道再试一次
            if (r1.exitCode != -2 && !isPermissionDeniedOutput(r1)) {
                ExecResult r2 = runBinaryCommand(bin, useMm, !tryStdinFirst, shellCmd, Math.min(timeoutMs, 8_000L));
                if (isSuccessfulOutput(r2, isIdProbe)) {
                    cachedSuBin = bin;
                    cachedUseStdinMode = !tryStdinFirst;
                    cachedUseMountMaster = useMm;
                    return r2;
                }
                if (r2.timedOut) {
                    return r2;
                }
                if (r2.exitCode != -2) {
                    bestErr = r2;
                }
            }
        }
        return bestErr;
    }

    private static List<String> collectSuCandidates() {
        Set<String> set = new LinkedHashSet<>();
        if (cachedSuBin != null && !cachedSuBin.isEmpty()) {
            set.add(cachedSuBin);
        }
        // 始终优先 "su"：兼容 Magisk PATH 与 KernelSU / APatch 内核 execve("su") 劫持
        set.add("su");
        for (String p : SU_PATHS) {
            try {
                if (new File(p).exists()) set.add(p);
            } catch (Throwable ignored) {}
        }
        try {
            String pathEnv = System.getenv("PATH");
            if (pathEnv != null) {
                for (String dir : pathEnv.split(":")) {
                    if (dir == null || dir.isEmpty()) continue;
                    File f = new File(dir, "su");
                    if (f.exists()) set.add(f.getAbsolutePath());
                }
            }
        } catch (Throwable ignored) {}
        return new ArrayList<>(set);
    }

    private static boolean isSuccessfulOutput(ExecResult r, boolean isIdProbe) {
        if (r == null || r.timedOut) return false;
        if (isIdProbe) {
            return r.stdout.contains("uid=0");
        }
        return r.stdout.contains(RootMain.RESP_BEGIN);
    }

    private static boolean isPermissionDeniedOutput(ExecResult r) {
        if (r == null) return false;
        String low = (r.stderr + " " + r.stdout).toLowerCase(Locale.ROOT);
        return low.contains("permission denied")
                || low.contains("access denied")
                || low.contains("not allowed")
                || low.contains("unauthorized")
                || low.contains("root denied")
                || (r.exitCode == 13);
    }

    private static String summarizeExecErr(ExecResult r) {
        if (r == null) return "无输出";
        String msg = r.stderr.trim();
        if (msg.isEmpty()) msg = r.stdout.trim();
        if (msg.length() > 260) msg = msg.substring(0, 260) + "…";
        return "exit=" + r.exitCode + (msg.isEmpty() ? "" : (": " + msg));
    }

    private static ExecResult runBinaryCommand(
            String suBin,
            boolean mountMaster,
            boolean stdinScriptMode,
            String shellCmd,
            long timeoutMs
    ) {
        Process proc = null;
        try {
            List<String> argv = new ArrayList<>();
            argv.add(suBin);
            if (mountMaster) {
                argv.add("--mount-master");
            }
            if (!stdinScriptMode) {
                argv.add("-c");
                argv.add(shellCmd);
            }
            ProcessBuilder pb = new ProcessBuilder(argv);
            proc = pb.start();

            if (stdinScriptMode) {
                OutputStream os = proc.getOutputStream();
                String script = shellCmd + "\nexit $?\n";
                os.write(script.getBytes(StandardCharsets.UTF_8));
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
            }, "SimAir-RootOut");
            Thread tErr = new Thread(new Runnable() {
                @Override
                public void run() {
                    drainStream(stderrStream, errBuf);
                }
            }, "SimAir-RootErr");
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
            if (line.startsWith("KSU:")) {
                String tag = line.substring(4).trim();
                return tag.isEmpty() ? "KernelSU" : ("KernelSU (" + trimTag(tag) + ")");
            }
            if (line.startsWith("AP:")) {
                String tag = line.substring(3).trim();
                return tag.isEmpty() ? "APatch" : ("APatch (" + trimTag(tag) + ")");
            }
            if (line.startsWith("MGK:")) {
                String tag = line.substring(4).trim();
                return tag.isEmpty() ? "Magisk" : ("Magisk (" + trimTag(tag) + ")");
            }
            String low = line.toLowerCase(Locale.ROOT);
            if (low.contains("magisk")) return "Magisk (" + trimTag(line) + ")";
            if (low.contains("kernelsu") || low.contains("ksu")) return "KernelSU (" + trimTag(line) + ")";
            if (low.contains("sukisu")) return "SukiSU (" + trimTag(line) + ")";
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
