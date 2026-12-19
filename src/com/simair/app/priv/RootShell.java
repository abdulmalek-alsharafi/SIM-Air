package com.simair.app.priv;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Base64;
import com.simair.app.core.LogStore;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.i18n.L;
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
 * Native Root (Magisk / Kitsune / KernelSU / KernelSU Next / SukiSU /
 * APatch / SuperSU) channel manager:
 * 1) Handles KernelSU / APatch kernel-hidden su: jointly detects su paths,
 *    /debug_ramdisk/su and installed Root manager packages;
 * 2) Multi-strategy fault-tolerant elevation: switches automatically
 *    between "su -c", the "su stdin interactive pipe" and
 *    "su --mount-master", caching the working strategy, fixing su -c
 *    argument truncation, stdin EOF races and namespace isolation issues
 *    on some Root setups;
 * 3) The request payload is passed to RootMain via the SIMAIR_REQ_B64
 *    environment variable (so the su daemon closing stdin early cannot
 *    lose it), auto-matching 64/32-bit app_process with no --nice-name /
 *    custom ANDROID_DATA fallbacks.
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
     * Only checks whether su exists on the filesystem PATH and common paths
     * (never runs su, so no grant prompt appears).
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
     * Detects installed common Root managers (specifically solving KernelSU /
     * APatch hiding the su file from regular apps before a grant).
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
     * Overall check for a Root environment on the device (su binary, Magisk
     * markers, or an installed Root manager).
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
     * Checks (or actively requests) the Root grant state.
     * @param forceRefresh ignore the short-lived cache and re-run the check
     * @param interactiveRequest triggered by the user (longer timeout while
     *        waiting for a tap on the Magisk grant prompt)
     */
    public static boolean checkRootAccess(Context context, boolean forceRefresh, boolean interactiveRequest) {
        L.init(context);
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
            // Probe the manager type and version directly inside the UID 0 shell;
            // no nested su -v call, avoiding hangs or a second prompt on some su builds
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
                LogStore.info(L.f("Root grant check passed (%1$s, bin=%2$s%3$s%4$s)",
                        "نجح فحص منح Root ‏(%1$s، bin=%2$s%3$s%4$s)",
                        cachedSuLabel.isEmpty() ? "uid=0" : cachedSuLabel,
                        cachedSuBin == null ? "su" : cachedSuBin,
                        cachedUseStdinMode ? ", stdin" : ", -c",
                        cachedUseMountMaster ? ", -mm" : ""));
            } else {
                String errReason = idRes.timedOut
                        ? L.t("Timed out waiting for the Root grant", "انتهت مهلة انتظار منح Root")
                        : ("exit=" + idRes.exitCode + (idRes.stderr.isEmpty() ? "" : (" " + idRes.stderr.trim())));
                lastErrorDetail = errReason;
                LogStore.info(L.f("Root grant not ready: %1$s", "منح Root غير جاهز: %1$s", errReason));
            }
            return ok;
        }
    }

    /**
     * Decides whether Root should be probed silently in a non-interactive state:
     * - when the user explicitly selected ROOT mode;
     * - or in AUTO mode when Root was granted at some point before.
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
     * Runs RootMain via su + app_process and returns the structured JSON result.
     * The Base64 request is passed via the SIMAIR_REQ_B64 environment variable,
     * fully avoiding stdin close/truncation issues on some su implementations.
     */
    public static JSONObject callRootMain(Context context, JSONObject request, long timeoutMs) {
        if (context == null || request == null) return null;
        L.init(context);
        // Pass the active UI language to the privileged process, which has no
        // access to app prefs. Optional field: older RootMain builds ignore it,
        // and requests without it fall back to the device locale there.
        try {
            if (!request.has("lang")) {
                request.put("lang", L.isArabic() ? "ar" : "en");
            }
        } catch (Throwable ignored) {}
        String apkPath = null;
        try {
            apkPath = context.getApplicationInfo().sourceDir;
        } catch (Throwable ignored) {}
        if (apkPath == null || apkPath.isEmpty()) {
            lastErrorDetail = L.t("Could not obtain the app APK path",
                    "تعذّر الحصول على مسار APK للتطبيق");
            LogStore.err(L.t("RootShell could not obtain the app APK path",
                    "تعذّر على RootShell الحصول على مسار APK للتطبيق"), null);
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

            // If the first app_process launch fails (common on ROMs rejecting
            // --nice-name, a read-only /data/dalvik-cache, or mount-namespace
            // isolation), degrade automatically: no --nice-name + /data/local/tmp
            // ANDROID_DATA + try --mount-master
            String firstErr = summarizeExecErr(res);
            boolean looksDenied = isPermissionDeniedOutput(res);
            if (!res.timedOut && !looksDenied) {
                LogStore.warn(L.f("RootMain first run returned nothing; retrying in compatibility mode: %1$s",
                        "لم تُرجع أول عملية RootMain شيئاً؛ تتم إعادة المحاولة في وضع التوافق: %1$s", firstErr));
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
                // Try --mount-master once more (for Magisk isolated namespaces that
                // cannot see /data/app)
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
                            LogStore.info(L.t("RootMain recovered via the --mount-master compatibility channel",
                                    "استعادت RootMain عملها عبر قناة توافق --mount-master"));
                            return parsed3;
                        }
                    }
                    firstErr = summarizeExecErr(retry.exitCode != -2 ? retry : mmRes);
                } else {
                    firstErr = summarizeExecErr(retry);
                }
            }

            lastErrorDetail = res.timedOut
                    ? L.f("Timed out (%1$dms)", "انتهت المهلة (%1$dms)", timeoutMs)
                    : firstErr;
            LogStore.err(L.f("RootMain returned no valid response: %1$s",
                    "لم تُرجع RootMain استجابة صالحة: %1$s", lastErrorDetail), null);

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
            LogStore.err(L.t("Failed to parse the RootMain response JSON",
                    "فشل تحليل JSON استجابة RootMain"), t);
            return null;
        }
    }

    private static ExecResult runSuCommandWithFallback(String shellCmd, long timeoutMs, boolean isIdProbe) {
        List<String> candidates = collectSuCandidates();
        ExecResult bestErr = new ExecResult(-2, "",
                L.t("No executable su found", "لم يتم العثور على su قابل للتنفيذ"), false);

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

            // If the binary did start but the mode is incompatible (e.g. some su
            // builds do not support -c or truncate arguments), switch to the stdin
            // interactive pipe and try once more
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
        // Always prefer "su" first: compatible with the Magisk PATH and the
        // KernelSU / APatch kernel execve("su") interception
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
        if (r == null) return L.t("no output", "لا يوجد إخراج");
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
