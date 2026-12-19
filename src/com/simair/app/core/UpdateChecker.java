package com.simair.app.core;

import android.content.Context;
import com.simair.app.i18n.L;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * GitHub Releases update checker + built-in full changelog:
 * 1) primary channel: GitHub Releases Latest API (version, release notes,
 *    direct APK link and size);
 * 2) fallback channel: GitHub Web /releases/latest 302 redirect parsing
 *    (avoids the anonymous API limit of 60 requests/hour);
 * 3) strict SemVer comparison, silent launch checks with a cooldown, and
 *    ignoring a specific version.
 *
 * All endpoints come from AppMeta and point at this fork
 * (abdulmalek-alsharafi/SIM-Air); no upstream API URL is hardcoded here.
 * Fetched release notes are shown as published; only the surrounding
 * strings are localized.
 */
public final class UpdateChecker {
    // Minimum cooldown between silent auto-checks: 6 hours
    public static final long AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;

    public static final class ChangelogEntry {
        public final String version;
        public final String date;
        /** Tag resolved in the language active when the entry was built. */
        public final String tag;
        /** Items resolved in the language active when the entry was built. */
        public final List<String> items;
        public final String tagEn;
        public final String tagAr;
        public final List<String> itemsEn;
        public final List<String> itemsAr;

        public ChangelogEntry(String version, String date, String tag, List<String> items) {
            this(version, date, tag, tag, items, items);
        }

        public ChangelogEntry(String version, String date,
                              String tagEn, String tagAr,
                              List<String> itemsEn, List<String> itemsAr) {
            this.version = version;
            this.date = date;
            this.tagEn = tagEn;
            this.tagAr = tagAr;
            this.itemsEn = itemsEn;
            this.itemsAr = itemsAr;
            this.tag = L.t(tagEn, tagAr);
            this.items = L.isArabic() ? itemsAr : itemsEn;
        }

        /** Tag in the currently active language (follows a language switch). */
        public String getTag() {
            return L.t(tagEn, tagAr);
        }

        /** Items in the currently active language (follows a language switch). */
        public List<String> getItems() {
            return L.isArabic() ? itemsAr : itemsEn;
        }
    }

    public static final class CheckResult {
        public final boolean ok;
        public final boolean hasUpdate;
        public final String currentVersion;
        public final String latestVersion;
        public final String releaseTitle;
        public final String publishedDate;
        public final String releaseNotes;
        public final String apkDownloadUrl;
        public final long apkSizeBytes;
        public final String releasePageUrl;
        public final String errorMsg;
        public final String sourceChannel;
        public final long checkedAtMs;

        public CheckResult(
                boolean ok,
                boolean hasUpdate,
                String currentVersion,
                String latestVersion,
                String releaseTitle,
                String publishedDate,
                String releaseNotes,
                String apkDownloadUrl,
                long apkSizeBytes,
                String releasePageUrl,
                String errorMsg,
                String sourceChannel,
                long checkedAtMs
        ) {
            this.ok = ok;
            this.hasUpdate = hasUpdate;
            this.currentVersion = safe(currentVersion);
            this.latestVersion = safe(latestVersion);
            this.releaseTitle = safe(releaseTitle);
            this.publishedDate = safe(publishedDate);
            this.releaseNotes = safe(releaseNotes);
            this.apkDownloadUrl = safe(apkDownloadUrl);
            this.apkSizeBytes = apkSizeBytes;
            this.releasePageUrl = safe(releasePageUrl);
            this.errorMsg = safe(errorMsg);
            this.sourceChannel = safe(sourceChannel);
            this.checkedAtMs = checkedAtMs;
        }

        public String preferredDownloadUrl() {
            if (!apkDownloadUrl.isEmpty()) return apkDownloadUrl;
            if (!releasePageUrl.isEmpty()) return releasePageUrl;
            return AppMeta.GITHUB_RELEASES_URL;
        }
    }

    private static volatile CheckResult lastResult = null;

    private UpdateChecker() {}

    public static CheckResult getLastResult() {
        return lastResult;
    }

    /** Whether this cold start should run a silent auto-check. */
    public static boolean shouldAutoCheckNow(Context context) {
        if (context == null) return false;
        if (!OriginBackupStore.isAutoCheckUpdateEnabled(context)) return false;
        long last = OriginBackupStore.getLastUpdateCheckTime(context);
        if (last <= 0L) return true;
        long diff = System.currentTimeMillis() - last;
        return diff < 0 || diff >= AUTO_CHECK_INTERVAL_MS;
    }

    /** Runs one remote latest-version check (call from a background thread). */
    public static CheckResult checkLatest(Context context, boolean manual) {
        long now = System.currentTimeMillis();
        String current = AppMeta.VERSION_NAME;
        LogStore.info(L.t("Checking for updates", "جارٍ التحقق من التحديثات")
                + " (current=v" + current + ", manual=" + manual + ")");

        // 1. GitHub Releases API first (most complete: notes + exact APK link)
        CheckResult apiRes = fetchViaGitHubApi(current, now);
        if (apiRes != null && apiRes.ok) {
            lastResult = apiRes;
            if (context != null) {
                OriginBackupStore.setLastUpdateCheckTime(context, now);
            }
            LogStore.ok(L.t("Update check done (API)", "اكتمل التحقق من التحديثات (API)")
                    + ": latest=v" + apiRes.latestVersion + " hasUpdate=" + apiRes.hasUpdate);
            return apiRes;
        }

        // 2. API unreachable or rate-limited: fall back to the Web /releases/latest 302 redirect
        CheckResult webRes = fetchViaWebRedirect(current, now);
        if (webRes != null && webRes.ok) {
            lastResult = webRes;
            if (context != null) {
                OriginBackupStore.setLastUpdateCheckTime(context, now);
            }
            LogStore.ok(L.t("Update check done (Web)", "اكتمل التحقق من التحديثات (Web)")
                    + ": latest=v" + webRes.latestVersion + " hasUpdate=" + webRes.hasUpdate);
            return webRes;
        }

        String errMsg;
        if (webRes != null && !webRes.errorMsg.isEmpty()
                && (apiRes == null || apiRes.errorMsg.isEmpty()
                        || apiRes.errorMsg.contains("fallback channel")
                        || apiRes.errorMsg.contains("القناة الاحتياطية"))) {
            errMsg = webRes.errorMsg;
        } else if (apiRes != null && !apiRes.errorMsg.isEmpty()) {
            errMsg = apiRes.errorMsg;
        } else if (webRes != null && !webRes.errorMsg.isEmpty()) {
            errMsg = webRes.errorMsg;
        } else {
            errMsg = L.t("Network connection failed. Please try again later.",
                    "فشل الاتصال بالشبكة. حاول مرة أخرى لاحقًا.");
        }
        LogStore.warn(L.t("Update check failed: ", "فشل التحقق من التحديثات: ") + errMsg);
        CheckResult fail = new CheckResult(
                false, false, current, "", "", "", "", "", 0L,
                AppMeta.GITHUB_RELEASES_URL, errMsg, "none", now
        );
        if (manual || lastResult == null) {
            lastResult = fail;
        }
        return fail;
    }

    private static CheckResult fetchViaGitHubApi(String currentVersion, long now) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(AppMeta.GITHUB_API_LATEST_RELEASE);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "SIM-Air/" + currentVersion);

            int code = conn.getResponseCode();
            if (code != 200) {
                return new CheckResult(
                        false, false, currentVersion, "", "", "", "", "", 0L,
                        AppMeta.GITHUB_RELEASES_URL,
                        code == 403 ? L.t("GitHub API access is limited; trying the fallback channel",
                                "الوصول إلى GitHub API مقيّد؛ تتم تجربة القناة الاحتياطية")
                                : ("HTTP " + code),
                        "api", now
                );
            }

            String jsonText = readStreamText(conn.getInputStream());
            JSONObject obj = new JSONObject(jsonText);
            String rawTag = optNonNullString(obj, "tag_name", "");
            String cleanVer = normalizeVersion(rawTag);
            if (cleanVer.isEmpty()) {
                return null;
            }
            String title = optNonNullString(obj, "name", AppMeta.APP_NAME + " v" + cleanVer);
            String publishedAt = formatIsoDate(optNonNullString(obj, "published_at", ""));
            String body = formatReleaseNotes(optNonNullString(obj, "body", ""));
            String htmlUrl = optNonNullString(obj, "html_url", AppMeta.GITHUB_RELEASES_URL);

            String apkUrl = "";
            long apkSize = 0L;
            JSONArray assets = obj.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) continue;
                    String aName = optNonNullString(asset, "name", "");
                    String dl = optNonNullString(asset, "browser_download_url", "");
                    if (aName.toLowerCase().endsWith(".apk") && !dl.isEmpty()) {
                        apkUrl = dl;
                        apkSize = asset.optLong("size", 0L);
                        break;
                    }
                }
            }
            if (apkUrl.isEmpty()) {
                apkUrl = AppMeta.GITHUB_REPO_URL + "/releases/download/" + rawTag + "/SIM-Air-" + cleanVer + ".apk";
            }

            boolean hasUpdate = compareVersions(cleanVer, currentVersion) > 0;
            return new CheckResult(
                    true, hasUpdate, currentVersion, cleanVer, title,
                    publishedAt, body, apkUrl, apkSize, htmlUrl, "", "GitHub API", now
            );
        } catch (Throwable t) {
            return new CheckResult(
                    false, false, currentVersion, "", "", "", "", "", 0L,
                    AppMeta.GITHUB_RELEASES_URL, simplifyNetError(t), "api", now
            );
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    private static CheckResult fetchViaWebRedirect(String currentVersion, long now) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(AppMeta.GITHUB_WEB_LATEST_RELEASE);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "SIM-Air/" + currentVersion);

            int code = conn.getResponseCode();
            String loc = conn.getHeaderField("Location");
            if ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308)
                    && loc != null && loc.contains("/tag/")) {
                String resolvedLoc = new URL(url, loc).toString();
                int idx = resolvedLoc.lastIndexOf("/tag/");
                String rawTag = resolvedLoc.substring(idx + 5).trim();
                int q = rawTag.indexOf('?');
                if (q >= 0) rawTag = rawTag.substring(0, q);
                int h = rawTag.indexOf('#');
                if (h >= 0) rawTag = rawTag.substring(0, h);
                while (rawTag.endsWith("/")) rawTag = rawTag.substring(0, rawTag.length() - 1);
                String cleanVer = normalizeVersion(rawTag);
                if (!cleanVer.isEmpty()) {
                    boolean hasUpdate = compareVersions(cleanVer, currentVersion) > 0;
                    String apkUrl = AppMeta.GITHUB_REPO_URL + "/releases/download/" + rawTag + "/SIM-Air-" + cleanVer + ".apk";
                    return new CheckResult(
                            true, hasUpdate, currentVersion, cleanVer,
                            AppMeta.APP_NAME + " v" + cleanVer, "",
                            L.f("A new GitHub release v%1$s is available. Use the button below to download and install it, or view the full release notes.",
                                    "يتوفر إصدار جديد على GitHub برقم v%1$s. استخدم الزر أدناه لتنزيله وتثبيته، أو اعرض ملاحظات الإصدار الكاملة.",
                                    cleanVer),
                            apkUrl, 0L, resolvedLoc, "", "GitHub Web", now
                    );
                }
            }
            return new CheckResult(
                    false, false, currentVersion, "", "", "", "", "", 0L,
                    AppMeta.GITHUB_RELEASES_URL,
                    L.f("The fallback channel returned HTTP %1$d", "أعادت القناة الاحتياطية HTTP %1$d", code),
                    "web", now
            );
        } catch (Throwable t) {
            return new CheckResult(
                    false, false, currentVersion, "", "", "", "", "", 0L,
                    AppMeta.GITHUB_RELEASES_URL, simplifyNetError(t), "web", now
            );
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Normalizes a version string (strips the v/V prefix). */
    public static String normalizeVersion(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1).trim();
        }
        return s;
    }

    /**
     * Semantic version comparison:
     * > 0 when a is newer than b, 0 when equal, < 0 when a is older.
     */
    public static int compareVersions(String a, String b) {
        String na = stripPreRelease(normalizeVersion(a));
        String nb = stripPreRelease(normalizeVersion(b));
        String[] pa = na.isEmpty() ? new String[0] : na.split("\\.");
        String[] pb = nb.isEmpty() ? new String[0] : nb.split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? parseDigits(pa[i]) : 0;
            int vb = i < pb.length ? parseDigits(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private static String stripPreRelease(String v) {
        int dash = v.indexOf('-');
        if (dash >= 0) v = v.substring(0, dash);
        int plus = v.indexOf('+');
        if (plus >= 0) v = v.substring(0, plus);
        return v;
    }

    private static int parseDigits(String part) {
        if (part == null || part.isEmpty()) return 0;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < part.length(); i++) {
            char c = part.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
            else break;
        }
        if (sb.length() == 0) return 0;
        try {
            return Integer.parseInt(sb.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static String formatReleaseNotes(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append('\n');
                }
                continue;
            }
            if (t.startsWith("### ")) {
                t = t.substring(4).trim();
            } else if (t.startsWith("## ")) {
                t = t.substring(3).trim();
            } else if (t.startsWith("# ")) {
                t = t.substring(2).trim();
            } else if (t.startsWith("- ") || t.startsWith("* ")) {
                t = "• " + t.substring(2).trim();
            }
            t = t.replace("**", "").replace("`", "");
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        return sb.toString().trim();
    }

    private static String formatIsoDate(String iso) {
        if (iso == null || iso.length() < 10) return "";
        return iso.substring(0, 10);
    }

    private static String readStreamText(InputStream in) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        try {
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String simplifyNetError(Throwable t) {
        if (t == null) return L.t("Network connection failed", "فشل الاتصال بالشبكة");
        String name = t.getClass().getSimpleName();
        if (name.contains("UnknownHost")) return L.t(
                "Could not resolve the GitHub host. Check your network or proxy.",
                "تعذّر تحليل مضيف GitHub. تحقق من الشبكة أو الوكيل.");
        if (name.contains("Timeout")) return L.t(
                "Connecting to GitHub timed out. Please try again later.",
                "انتهت مهلة الاتصال بـ GitHub. حاول مرة أخرى لاحقًا.");
        if (name.contains("SSL") || name.contains("Cert")) return L.t(
                "HTTPS secure connection error", "خطأ في الاتصال الآمن HTTPS");
        String m = t.getMessage();
        return (m != null && !m.isEmpty()) ? (name + ": " + m) : name;
    }

    private static String optNonNullString(JSONObject obj, String key, String fallback) {
        if (obj == null || obj.isNull(key)) return safe(fallback);
        String v = obj.optString(key, "");
        if (v == null) return safe(fallback);
        v = v.trim();
        return (v.isEmpty() || "null".equalsIgnoreCase(v)) ? safe(fallback) : v;
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    /**
     * Built-in offline changelog of the full version history (readable
     * without a network connection), in English and Arabic. Entries are
     * built here, in a method, so L.t(...) never runs in a static
     * initializer and the language follows the current setting.
     */
    public static List<ChangelogEntry> getLocalChangelog() {
        List<ChangelogEntry> list = new ArrayList<>();
        list.add(new ChangelogEntry(
                "3.1.0", "2026-12-19",
                "Arabic + English", "العربية والإنجليزية",
                Arrays.asList(
                        "This fork of SIM Air: full Arabic localization with right-to-left layout throughout the app.",
                        "English is now the base language and Chinese has been removed completely.",
                        "The language follows the device by default, with an in-app switcher to force Arabic or English.",
                        "The donate sheet has been removed.",
                        "Update checks now point to this fork's GitHub releases. Based on the upstream SIM-Air project by ken-0819."
                ),
                Arrays.asList(
                        "هذه النسخة المفرّعة من SIM Air: تعريب كامل مع تخطيط من اليمين إلى اليسار في التطبيق كله.",
                        "أصبحت الإنجليزية هي اللغة الأساسية وأُزيلت الصينية بالكامل.",
                        "تتبع اللغة لغة الجهاز افتراضيًا، مع مبدّل داخل التطبيق لفرض العربية أو الإنجليزية.",
                        "أُزيلت ورقة التبرع.",
                        "أصبح التحقق من التحديثات يشير إلى إصدارات هذه النسخة على GitHub. مبني على مشروع SIM-Air الأصلي من ken-0819."
                )
        ));
        list.add(new ChangelogEntry(
                "3.0.0", "2026-12-19",
                "New brand", "هوية جديدة",
                Arrays.asList(
                        "Rebranded as the independent SIM Air 3.0, with its own package name com.simair.app and its own settings, logs and auto-update channel.",
                        "New original light-blue double-ring SIM icon (clear sky-blue gradient, frosted cut-corner SIM, floating double star ring), with Android 13+ themed monochrome icon and status-bar vector icon support.",
                        "Core UI interactions, lifecycle safety, dialog scrolling and system-wide light/dark contrast were rebuilt and hardened."
                ),
                Arrays.asList(
                        "أُعيد إطلاق التطبيق بهوية مستقلة باسم SIM Air 3.0، بحزمة خاصة com.simair.app وإعدادات وسجلات وقناة تحديث تلقائي خاصة به.",
                        "أيقونة شريحة جديدة أصلية بحلقتين باللون الأزرق الفاتح (تدرج أزرق سماوي صافٍ، شريحة بيضاء ضبابية بزاوية مقصوصة، وحلقة نجوم مزدوجة عائمة)، مع دعم أيقونة Android 13+ أحادية اللون وأيقونة شريط الحالة.",
                        "أُعيد بناء تفاعلات الواجهة الأساسية وسلامة دورة الحياة وتمرير الحوارات وتباين الوضعين الفاتح والداكن على مستوى النظام وتم تحصينها."
                )
        ));
        list.add(new ChangelogEntry(
                "2.5.1", "2026-12-15",
                "Restore fixes", "إصلاحات الاستعادة",
                Arrays.asList(
                        "Fixed the stubborn bug on OnePlus Ace 5 / ColorOS 15 (Android 15 QPR2+) where, under KernelSU / Magisk native Root or Shizuku, tapping Restore left the country code and carrier name stuck on spoofed values (e.g. ovIso=jp / simName=NTT docomo).",
                        "Root-caused the residue left when Android 15 QPR2+ secureOverrideConfig blocks UID 0 from persistent=true: Root restore now reads the real ICCID directly via IPhoneSubInfo and unconditionally scans and cleans cross-CarrierId persisted override XML under com.android.phone / carrierconfig, and prevents new writes from persisting XML on Android 15-17.",
                        "Fixed async mHandler.post() races and reload ordering during restore: write-back pulses are drained by synchronous polling first, and the non-Xiaomi LOADED refresh moved before final verification, so a blind reload after verification can no longer pull the old on-disk override back into memory.",
                        "Upgraded the two-stage runtime neutralization engine (write back the real country code and carrier name first, then zero ovIso/ovCar with AOSP default empty values and self-check against rebound), and corrected log levels and status hints when a restore does not fully take effect."
                ),
                Arrays.asList(
                        "أُصلح الخلل العنيد في OnePlus Ace 5 / ColorOS 15 (Android 15 QPR2+) حيث كان النقر على الاستعادة تحت KernelSU / Magisk Root الأصلي أو Shizuku يترك رمز الدولة واسم المشغّل عالقين على القيم المزيفة (مثل ovIso=jp / simName=NTT docomo).",
                        "عولج سبب البقايا عندما يمنع secureOverrideConfig في Android 15 QPR2+ المستخدم UID 0 من persistent=true: أصبحت الاستعادة عبر Root تقرأ ICCID الحقيقي مباشرة عبر IPhoneSubInfo وتمسح وتنظّف دون شرط ملفات XML للتجاوزات المحفوظة عبر CarrierId تحت com.android.phone / carrierconfig، وتمنع الكتابات الجديدة من حفظ XML على Android 15-17.",
                        "أُصلحت سباقات mHandler.post() غير المتزامنة وترتيب إعادة التحميل أثناء الاستعادة: تُفرّغ نبضات إعادة الكتابة بالاستطلاع المتزامن أولًا، ونُقل تحديث LOADED لغير أجهزة Xiaomi إلى ما قبل التحقق النهائي، فلا تعود إعادة تحميل عمياء بعد التحقق بسحب التجاوز القديم من القرص إلى الذاكرة.",
                        "طُوّر محرك التحييد ثنائي المراحل وقت التشغيل (إعادة كتابة رمز الدولة واسم المشغّل الحقيقيين أولًا، ثم تصفير ovIso/ovCar بقيم AOSP الافتراضية الفارغة والتحقق الذاتي من الارتداد)، وصُححت مستويات السجل وتلميحات الحالة عند عدم اكتمال الاستعادة."
                )
        ));
        list.add(new ChangelogEntry(
                "2.5.0", "2026-12-14",
                "Experience upgrade", "تحسين التجربة",
                Arrays.asList(
                        "New smart 'network display name unchanged' dialog: when some ROM or baseband limit prevents the network display name from changing, a card-style explanation appears with fixes (toggle airplane mode, enable deep mode, airplane mode + Wi-Fi, native Root) and whether it actually affects apps.",
                        "Original SIM name backup and restore were rebuilt: on entry, each SIM's real original carrier name, slot display name and network name are recorded automatically (fully compatible with non-big-four / virtual carriers / custom slot names), fixing restores that wrongly turned into China Unicom.",
                        "Native Root acquisition and compatibility were strengthened: /debug_ramdisk/su plus Magisk / KernelSU / KernelSU Next / SukiSU / APatch manager detection, su -c / stdin pipe / --mount-master multi-strategy fallback, and environment-variable parameters to eliminate stdin truncation, fixing rooted devices that could not authorize or did not respond.",
                        "When no Shizuku permission is detected, the top channel card, privilege drawer and action hints now link directly to the Shevery (enhanced Shizuku fork) GitHub repository and can launch an installed Shevery in one tap.",
                        "New China Broadnet (46015) notice: when a Broadnet user enables deep stealth mode or applies with it, a prompt warns that 5G will drop to 4G and offers one-tap return to compatibility mode to keep 5G.",
                        "Main screen Apple HIG grouping was reorganized: the mixed 6-row configuration split into clear 'Stealth target' and 'Engine & protection' groups, with better spacing, alignment, radar-tile hierarchy and dialog rhythm."
                ),
                Arrays.asList(
                        "حوار ذكي جديد «لم يتغير اسم عرض الشبكة»: عندما يمنع حدّ في بعض الأنظمة أو المودم تغيير اسم عرض الشبكة، تظهر بطاقة شرح بالحلول (تبديل وضع الطيران، تفعيل الوضع العميق، وضع الطيران + Wi-Fi، Root الأصلي) وما إذا كان يؤثر فعليًا في التطبيقات.",
                        "أُعيد بناء نسخ اسم الشريحة الأصلي واستعادته: عند الدخول تُسجّل تلقائيًا أسماء المشغّل الأصلية الحقيقية واسم عرض الفتحة واسم الشبكة لكل شريحة (متوافق بالكامل مع المشغّلين خارج الأربعة الكبار / الافتراضيين / أسماء الفتحات المخصصة)، ما أصلح الاستعادات التي كانت تتحول خطأً إلى China Unicom.",
                        "قُوّي الحصول على Root الأصلي وتوافقه: كشف /debug_ramdisk/su ومديري Magisk / KernelSU / KernelSU Next / SukiSU / APatch، وبدائل su -c / أنبوب stdin / --mount-master متعددة الاستراتيجيات، وتمرير المعاملات بمتغيرات البيئة لمنع اقتطاع stdin، ما أصلح الأجهزة المروّتة التي لم تستطع التفويض أو لم تستجب.",
                        "عند عدم اكتشاف إذن Shizuku، أصبحت بطاقة القناة العلوية ودرج الصلاحيات وتلميحات الإجراءات تربط مباشرة بمستودع Shevery (نسخة Shizuku المحسّنة) على GitHub وتستطيع تشغيل Shevery المثبت بنقرة واحدة.",
                        "تنبيه جديد لمستخدمي China Broadnet (46015): عند تفعيل وضع التخفّي العميق أو التطبيق به، يحذّر تنبيه من هبوط 5G إلى 4G ويعرض العودة بنقرة واحدة إلى وضع التوافق للحفاظ على 5G.",
                        "أُعيد تنظيم تجميع الشاشة الرئيسية بأسلوب Apple HIG: قُسّم الإعداد المختلط من 6 صفوف إلى مجموعتين واضحتين «هدف التخفّي» و«المحرك والحماية»، مع تباعد ومحاذاة وتسلسل لبلاطات الرادار وإيقاع حوارات أفضل."
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.6", "2026-12-13",
                "Emergency fix", "إصلاح عاجل",
                Arrays.asList(
                        "Emergency fix for Xiaomi HyperOS 3 (Android 16) possibly triggering a black-screen shutdown / hard reboot on v2.4.5: removed the dangerous refresh that stacked overrideConfig 3 times in one write and forced updateConfigForPhoneId(\"LOADED\") twice in a row; Android 15-17 now uses a single persistent=false safe runtime override, avoiding shocks to com.android.phone and baseband reload protection.",
                        "Sealed the SIM_STATE_CHANGED auto-restore infinite-loop storm: the 2.5-second short cooldown was replaced by a persisted 30-second cooldown after writes complete, manual apply/restore gained a 45-second anti-backlash cooldown, the duplicate SIM READY broadcast listener was removed, and a per-boot per-slot circuit breaker with an attempt cap was added - writing stops immediately if the system does not read back the target value.",
                        "Streamlined delegated IPC probing: removed the extra attempts that forged system package names to probe ICarrierConfigLoader / ISub in delegated context; post-write refresh waiting now uses lightweight polling with zero extra IPC."
                ),
                Arrays.asList(
                        "إصلاح عاجل لاحتمال تسبب Xiaomi HyperOS 3 (Android 16) في إطفاء بشاشة سوداء / إعادة تشغيل قسرية على v2.4.5: أُزيل التحديث الخطير الذي كان يكدّس overrideConfig ثلاث مرات في كتابة واحدة ويفرض updateConfigForPhoneId(\"LOADED\") مرتين متتاليتين؛ أصبح Android 15-17 يستخدم تجاوزًا آمنًا واحدًا وقت التشغيل بـ persistent=false، تجنبًا لصدمات com.android.phone وحماية إعادة تحميل المودم.",
                        "أُغلقت عاصفة الحلقة اللانهائية للاستعادة التلقائية عند SIM_STATE_CHANGED: استُبدلت فترة التهدئة القصيرة 2.5 ثانية بفترة محفوظة 30 ثانية بعد اكتمال الكتابات، وأُضيفت فترة 45 ثانية ضد الارتداد للتطبيق/الاستعادة اليدويين، وأُزيل مستمع بث SIM READY المكرر، وأُضيف قاطع دائرة لكل إقلاع ولكل فتحة مع حد للمحاولات - تتوقف الكتابة فورًا إن لم يقرأ النظام القيمة المستهدفة.",
                        "بُسّط فحص IPC المفوّض: أُزيلت المحاولات الإضافية التي زوّرت أسماء حزم النظام لفحص ICarrierConfigLoader / ISub في السياق المفوّض؛ أصبح انتظار التحديث بعد الكتابة استطلاعًا خفيفًا دون أي IPC إضافي."
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.5", "2026-12-13",
                "Superseded by 2.4.6", "حلّت محلها 2.4.6",
                Arrays.asList(
                        "Dedicated adaptation for Xiaomi HyperOS 3 (Android 16): fixed audit reads being blocked by MIUI privacy protection / blank pass or Shell limits leaving every field empty, adding direct SystemProperties fallback reads and delegated-permission reads of SubscriptionInfo / CarrierConfig.",
                        "Added not-ready SIM protection and corrected 0/6 scoring for not-ready SIMs, plus ovIso / SIM state diagnostic fields in the log."
                ),
                Arrays.asList(
                        "تكييف مخصص لـ Xiaomi HyperOS 3 (Android 16): أُصلح حظر قراءات التدقيق بواسطة حماية خصوصية MIUI / التصريح الفارغ أو حدود Shell الذي كان يترك كل الحقول فارغة، مع قراءات احتياطية مباشرة من SystemProperties وقراءات SubscriptionInfo / CarrierConfig بصلاحية مفوّضة.",
                        "أُضيفت حماية للشريحة غير الجاهزة وصُحح احتساب 0/6 للشرائح غير الجاهزة، مع حقول تشخيص ovIso / حالة الشريحة في السجل."
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.4", "2026-12-13",
                "Status bar fix", "إصلاح شريط الحالة",
                Arrays.asList(
                        "Fixed the carrier name vanishing from the status bar and lock screen after customizing the carrier SPN on OnePlus 13 / ColorOS 15-16 and similar devices: corrected the AOSP CarrierConfigEfData spn_display_condition_override_int bitmask (from the wrong 0 to 3, eliminating showSpn=false && showPlmn=false blanking the display).",
                        "Fixed AOSP CarrierDisplayNameResolver falling into an unimplemented TODO branch when OPL is non-empty, ignoring the custom PNN carrier name: an empty OPL override array is now sent to force the first PNN entry, with comma handling in custom names and empty-SPN protection.",
                        "Removed the wfc_carrier_name_override_by_pnn_bool force-override that blanked the Wi-Fi calling status bar in compatibility mode, and hardened restore to fully neutralize the legacy spn_display_condition_override_int=0."
                ),
                Arrays.asList(
                        "أُصلح اختفاء اسم المشغّل من شريط الحالة وشاشة القفل بعد تخصيص SPN المشغّل على OnePlus 13 / ColorOS 15-16 وأجهزة مشابهة: صُحح قناع بتات spn_display_condition_override_int في AOSP CarrierConfigEfData (من 0 الخاطئ إلى 3، ما يلغي إفراغ العرض بسبب showSpn=false && showPlmn=false).",
                        "أُصلح سقوط AOSP CarrierDisplayNameResolver في فرع TODO غير منفّذ عند عدم فراغ OPL وتجاهله اسم مشغّل PNN المخصص: تُرسل الآن مصفوفة تجاوز OPL فارغة لفرض أول عنصر PNN، مع معالجة الفواصل في الأسماء المخصصة وحماية SPN الفارغ.",
                        "أُزيل التجاوز القسري wfc_carrier_name_override_by_pnn_bool الذي كان يفرّغ شريط حالة مكالمات Wi-Fi في وضع التوافق، وحُصّنت الاستعادة لتحييد spn_display_condition_override_int=0 القديم بالكامل."
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.3", "2026-12-13",
                "Precise restore", "استعادة دقيقة",
                Arrays.asList(
                        "Root-fixed 'country code jumps back / sticks on JP after restore': the physical SIM's real IMSI, which spoofing never pollutes, is now the top authority for restore (also readable directly via a delegated TelephonyManager), blocking dirty local backups and SubscriptionInfo caches polluted by 44010/JP/NTT docomo.",
                        "Fixed 6-digit PLMN physical SIMs from the US/Canada/Mexico (e.g. T-Mobile US 310260) roaming domestically having their derived MCC/MNC truncated to 5 digits, and strengthened cross-country dirty-backup self-healing plus forced locking of the real snapshot after a successful restore.",
                        "Optimized Shizuku / Root dual-channel restore timing: after restoring MCC/MNC, polling now confirms simOperator and CarrierId switched back before clearing CarrierConfig, residual persisted-override detection was widened, and races between background auto-restore and manual restore were eliminated."
                ),
                Arrays.asList(
                        "عولج من الجذر «رجوع رمز الدولة / علوقه على JP بعد الاستعادة»: أصبح IMSI الحقيقي للشريحة الفعلية، الذي لا يلوثه التزييف أبدًا، المرجع الأعلى للاستعادة (ويُقرأ أيضًا مباشرة عبر TelephonyManager مفوّض)، ما يحظر النسخ الاحتياطية المحلية الملوثة وذواكر SubscriptionInfo الملوثة بـ 44010/JP/NTT docomo.",
                        "أُصلح اقتطاع MCC/MNC المشتق إلى 5 أرقام للشرائح الفعلية ذات PLMN من 6 أرقام من أمريكا/كندا/المكسيك (مثل T-Mobile US 310260) عند التجوال محليًا، وقُوّي الشفاء الذاتي للنسخ الملوثة عبر الدول وتثبيت اللقطة الحقيقية قسرًا بعد استعادة ناجحة.",
                        "حُسّن توقيت الاستعادة ثنائية القناة Shizuku / Root: بعد استعادة MCC/MNC يؤكد الاستطلاع الآن رجوع simOperator وCarrierId قبل مسح CarrierConfig، ووُسّع كشف التجاوزات المحفوظة المتبقية، وأُلغيت السباقات بين الاستعادة التلقائية في الخلفية واليدوية."
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.2", "2026-12-13",
                "Restore fix", "إصلاح الاستعادة",
                Arrays.asList(
                        "Fixed Android 14-17 (incl. Redmi/Xiaomi HyperOS) reporting restore success while the SIM country code / carrier name did not recover: added a two-step original-value write-back pulse engine that first drives UiccProfile to write back the real country code and carrier name, then clears every CarrierConfig override.",
                        "Fixed package-name/UID mismatch when Shizuku audit queries CarrierConfig causing missed override state and polluted origin backups; added multi-source derivation from physical SubscriptionInfo MCC/MNC and the real IMSI, so even a device already spoofed before upgrading can truly restore in one tap.",
                        "Corrected restore order (clear spoofed CarrierId persisted cache, restore MCC/MNC, write back country code, clear fully, restore slot name) and added post-restore country-code value verification, eliminating false-success prompts."
                ),
                Arrays.asList(
                        "أُصلح إبلاغ Android 14-17 (بما فيه Redmi/Xiaomi HyperOS) بنجاح الاستعادة بينما لم يسترجع رمز دولة الشريحة / اسم المشغّل: أُضيف محرك نبض إعادة كتابة القيمة الأصلية بخطوتين يدفع UiccProfile أولًا لإعادة كتابة رمز الدولة واسم المشغّل الحقيقيين، ثم يمسح كل تجاوزات CarrierConfig.",
                        "أُصلح عدم تطابق اسم الحزمة/UID عند استعلام تدقيق Shizuku عن CarrierConfig الذي سبب فوات حالة التجاوز وتلوث النسخ الأصلية؛ أُضيف اشتقاق متعدد المصادر من MCC/MNC الفعلي في SubscriptionInfo وIMSI الحقيقي، فحتى الجهاز المزيّف قبل الترقية يستطيع الاستعادة الحقيقية بنقرة واحدة.",
                        "صُحح ترتيب الاستعادة (مسح ذاكرة CarrierId المزيّفة المحفوظة، استعادة MCC/MNC، إعادة كتابة رمز الدولة، المسح الكامل، استعادة اسم الفتحة) وأُضيف التحقق من قيمة رمز الدولة بعد الاستعادة، ما يلغي تنبيهات النجاح الكاذب."
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.1", "2026-12-13",
                "Auto update", "التحديث التلقائي",
                Arrays.asList(
                        "New 'changelog popup on first launch after update': after each version update, the first app open shows the new-features notes automatically, then stays out of the way.",
                        "New GitHub auto update check: on launch it detects the latest GitHub Release automatically (API + Web redirect dual channel against rate limits), prompts when a new version appears and offers a direct APK download.",
                        "New 'Changelog & update check' drawer: check for updates manually anytime, toggle auto-check, and review the full version history."
                ),
                Arrays.asList(
                        "جديد «نافذة سجل التغييرات عند أول تشغيل بعد التحديث»: بعد كل تحديث للإصدار يعرض أول فتح للتطبيق ملاحظات الميزات الجديدة تلقائيًا، ثم لا يزعج بعدها.",
                        "جديد التحقق التلقائي من تحديثات GitHub: عند التشغيل يكتشف أحدث إصدار على GitHub تلقائيًا (قناة مزدوجة API + إعادة توجيه Web ضد حدود المعدل)، وينبّه عند ظهور إصدار جديد ويعرض تنزيل APK مباشرًا.",
                        "درج جديد «سجل التغييرات والتحقق من التحديثات»: تحقق يدويًا في أي وقت، بدّل التحقق التلقائي، وراجع سجل الإصدارات الكامل."
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.0", "2026-12-13",
                "Native Root", "Root الأصلي",
                Arrays.asList(
                        "New native Root mode: compatible with Magisk / KernelSU / APatch, connecting directly to system Telephony services through an independent UID 0 privileged process - no Shizuku install, no reboot, zero crashes.",
                        "New Apple HIG 'Privilege engine & Root mode' switcher drawer with smart auto / native Root / Shizuku no-Root one-tap switching and end-to-end self-check.",
                        "Root mode supports single-batch live SIM audit and zero-dependency fully automatic batch recovery on boot."
                ),
                Arrays.asList(
                        "وضع Root أصلي جديد: متوافق مع Magisk / KernelSU / APatch، يتصل مباشرة بخدمات الهاتف في النظام عبر عملية مميزة مستقلة UID 0 - دون تثبيت Shizuku ودون إعادة تشغيل ودون أي انهيار.",
                        "درج تبديل جديد بأسلوب Apple HIG «محرك الصلاحيات ووضع Root» مع تبديل بنقرة واحدة بين التلقائي الذكي / Root الأصلي / Shizuku دون Root وفحص ذاتي من الطرف إلى الطرف.",
                        "يدعم وضع Root تدقيقًا حيًا للشرائح بدفعة واحدة واستعادة جماعية تلقائية بالكامل دون أي اعتماديات عند الإقلاع."
                )
        ));
        list.add(new ChangelogEntry(
                "2.3.0", "2026-12-13",
                "Auto recovery", "الاسترداد التلقائي",
                Arrays.asList(
                        "New three-channel reboot auto-recovery engine (Shizuku Binder wake-up direct connect + boot/Wi-Fi JobScheduler recheck + open-to-heal), solving the Android 14-17 reboot-clears-everything pain point.",
                        "New dual-SIM single-batch recovery and pollution-proof self-healing backup of original SIM values."
                ),
                Arrays.asList(
                        "محرك استرداد تلقائي جديد بعد إعادة التشغيل بثلاث قنوات (اتصال مباشر بإيقاظ Shizuku Binder + إعادة فحص JobScheduler عند الإقلاع/Wi-Fi + الشفاء عند الفتح)، يحل مشكلة مسح Android 14-17 كل شيء عند إعادة التشغيل.",
                        "استرداد جديد للشريحتين بدفعة واحدة ونسخ احتياطي ذاتي الشفاء ومقاوم للتلوث لقيم الشريحة الأصلية."
                )
        ));
        list.add(new ChangelogEntry(
                "2.2.0", "2026-12-10",
                "Flagship redesign", "إعادة تصميم رائدة",
                Arrays.asList(
                        "Rebuilt as an Apple HIG liquid-glass interface with automatic adaptation detection for OriginOS / HyperOS / ColorOS / One UI / HarmonyOS / Pixel and other systems.",
                        "Uses INSTR_FLAG_NO_RESTART no-reboot privilege elevation and 4-layer coordinated stealth, verified on real devices across Android 8-17 (API 26-37+)."
                ),
                Arrays.asList(
                        "أُعيد بناؤه بواجهة زجاج سائل بأسلوب Apple HIG مع كشف تكيّف تلقائي لأنظمة OriginOS / HyperOS / ColorOS / One UI / HarmonyOS / Pixel وغيرها.",
                        "يستخدم رفع صلاحيات دون إعادة تشغيل بـ INSTR_FLAG_NO_RESTART وتخفّيًا منسقًا من 4 طبقات، تم التحقق منه على أجهزة حقيقية عبر Android 8-17 (API 26-37+)."
                )
        ));
        return list;
    }
}
