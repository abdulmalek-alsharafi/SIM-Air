package com.simair.app.core;

import android.content.Context;
import android.util.Log;
import com.simair.app.i18n.L;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;

/**
 * Dual-path persistent log system:
 * 1) app-specific external storage (no permission needed, reliably writable
 *    on Android 8-17);
 * 2) mirrored to /sdcard/Download/SIM_Air/sim_air.log (legacy viewing path);
 * 3) also written to Android Logcat (TAG = "SIM_Air") and an in-memory ring
 *    buffer for live in-app viewing.
 */
public final class LogStore {
    public static final String TAG = "SIM_Air";
    private static final String MIRROR_PATH = "/sdcard/Download/SIM_Air/sim_air.log";
    private static final long MAX_FILE_BYTES = 512 * 1024;
    private static final int MAX_MEMORY_ENTRIES = 300;

    public static final class Entry {
        public final String time;
        public final String level; // INFO, OK, WARN, ERR, AUDIT
        public final String message;

        public Entry(String time, String level, String message) {
            this.time = time;
            this.level = level;
            this.message = message;
        }

        public String toLine() {
            return time + " [" + level + "] " + message;
        }
    }

    private static volatile File primaryFile;
    private static final LinkedList<Entry> MEMORY = new LinkedList<>();
    private static final Object LOCK = new Object();

    private LogStore() {}

    public static void init(Context context) {
        if (context == null) return;
        L.init(context);
        synchronized (LOCK) {
            if (primaryFile == null) {
                File dir = context.getExternalFilesDir(null);
                if (dir == null) {
                    dir = context.getFilesDir();
                }
                if (dir != null && !dir.exists()) {
                    dir.mkdirs();
                }
                primaryFile = new File(dir, "sim_air.log");
                loadTailIntoMemoryLocked();
            }
        }
    }

    public static String getPrimaryLogPath(Context context) {
        init(context);
        return primaryFile != null ? primaryFile.getAbsolutePath() : MIRROR_PATH;
    }

    public static void info(String msg) {
        write("INFO", msg, null);
    }

    public static void ok(String msg) {
        write("OK", msg, null);
    }

    public static void warn(String msg) {
        write("WARN", msg, null);
    }

    public static void audit(String msg) {
        write("AUDIT", msg, null);
    }

    public static void err(String msg, Throwable t) {
        write("ERR", msg, t);
    }

    private static void write(String level, String msg, Throwable t) {
        String safeMsg = msg == null ? "" : msg;
        if (t != null) {
            String tMsg = t.getMessage();
            safeMsg = safeMsg + " | " + t.getClass().getSimpleName()
                    + (tMsg != null && !tMsg.isEmpty() ? (": " + tMsg) : "");
        }
        String ts = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        Entry entry = new Entry(ts, level, safeMsg);
        String line = entry.toLine() + "\n";

        try {
            if ("ERR".equals(level)) {
                Log.e(TAG, safeMsg, t);
            } else if ("WARN".equals(level)) {
                Log.w(TAG, safeMsg);
            } else {
                Log.i(TAG, "[" + level + "] " + safeMsg);
            }
        } catch (Throwable ignored) {}

        synchronized (LOCK) {
            MEMORY.addLast(entry);
            while (MEMORY.size() > MAX_MEMORY_ENTRIES) {
                MEMORY.removeFirst();
            }
            if (primaryFile != null) {
                appendFile(primaryFile, line);
            }
            appendFile(new File(MIRROR_PATH), line);
        }
    }

    private static void appendFile(File file, String line) {
        FileOutputStream fos = null;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            if (file.exists() && file.length() > MAX_FILE_BYTES) {
                trimFile(file);
            }
            fos = new FileOutputStream(file, true);
            fos.write(line.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Throwable ignored) {
            // Silently skip the mirror path when Scoped Storage denies access;
            // the primary path is always reliable
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static void trimFile(File file) {
        try {
            List<String> lines = readLinesFromFile(file, 180);
            try (FileOutputStream fos = new FileOutputStream(file, false)) {
                for (String l : lines) {
                    fos.write((l + "\n").getBytes(StandardCharsets.UTF_8));
                }
                fos.flush();
            }
        } catch (Throwable ignored) {}
    }

    private static void loadTailIntoMemoryLocked() {
        if (primaryFile == null || !primaryFile.exists()) return;
        List<String> lines = readLinesFromFile(primaryFile, MAX_MEMORY_ENTRIES);
        MEMORY.clear();
        for (String l : lines) {
            Entry parsed = parseLine(l);
            if (parsed != null) MEMORY.addLast(parsed);
        }
    }

    private static List<String> readLinesFromFile(File file, int maxLines) {
        LinkedList<String> buf = new LinkedList<>();
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                buf.addLast(line);
                if (buf.size() > maxLines) {
                    buf.removeFirst();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
        return new ArrayList<>(buf);
    }

    private static Entry parseLine(String line) {
        if (line == null || line.trim().isEmpty()) return null;
        int lb = line.indexOf('[');
        int rb = line.indexOf(']');
        if (lb > 0 && rb > lb) {
            String time = line.substring(0, lb).trim();
            String level = line.substring(lb + 1, rb).trim();
            String msg = rb + 1 < line.length() ? line.substring(rb + 1).trim() : "";
            return new Entry(time, level, msg);
        }
        return new Entry("", "INFO", line);
    }

    public static List<Entry> getEntries(Context context) {
        init(context);
        synchronized (LOCK) {
            return new ArrayList<>(MEMORY);
        }
    }

    public static String getAllText(Context context) {
        List<Entry> entries = getEntries(context);
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            sb.append(e.toLine()).append('\n');
        }
        return sb.toString();
    }

    public static void clear(Context context) {
        init(context);
        synchronized (LOCK) {
            MEMORY.clear();
            if (primaryFile != null) {
                try {
                    new FileOutputStream(primaryFile, false).close();
                } catch (Throwable ignored) {}
            }
            try {
                File mirror = new File(MIRROR_PATH);
                if (mirror.exists()) {
                    new FileOutputStream(mirror, false).close();
                }
            } catch (Throwable ignored) {}
        }
        info(L.t("Log cleared", "تم مسح السجل"));
    }
}
