package com.simair.app.core;

import android.content.Context;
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
 * GitHub Releases 自动检查更新引擎 + 本地完整版本更新日志库：
 * 1) 主通道：GitHub Releases Latest API（获取版本号、更新说明、APK 直链与体积）；
 * 2) 降级通道：GitHub Web /releases/latest 302 重定向解析（彻底规避匿名 API 60次/小时限流）；
 * 3) 语义版本号严格比对（SemVer），支持启动静默冷却检查与忽略指定版本。
 */
public final class UpdateChecker {
    // 静默自动检查最小冷却间隔：6 小时
    public static final long AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;

    public static final class ChangelogEntry {
        public final String version;
        public final String date;
        public final String tag;
        public final List<String> items;

        public ChangelogEntry(String version, String date, String tag, List<String> items) {
            this.version = version;
            this.date = date;
            this.tag = tag;
            this.items = items;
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

    /**
     * 判断本次冷启动是否应该执行静默自动检查。
     */
    public static boolean shouldAutoCheckNow(Context context) {
        if (context == null) return false;
        if (!OriginBackupStore.isAutoCheckUpdateEnabled(context)) return false;
        long last = OriginBackupStore.getLastUpdateCheckTime(context);
        if (last <= 0L) return true;
        long diff = System.currentTimeMillis() - last;
        return diff < 0 || diff >= AUTO_CHECK_INTERVAL_MS;
    }

    /**
     * 执行一次远端最新版本检查（必须在后台线程调用）。
     */
    public static CheckResult checkLatest(Context context, boolean manual) {
        long now = System.currentTimeMillis();
        String current = AppMeta.VERSION_NAME;
        LogStore.info("开始检查更新 (current=v" + current + ", manual=" + manual + ")");

        // 1. 优先尝试 GitHub Releases API（信息最完整：含更新日志与 APK 精确直链）
        CheckResult apiRes = fetchViaGitHubApi(current, now);
        if (apiRes != null && apiRes.ok) {
            lastResult = apiRes;
            if (context != null) {
                OriginBackupStore.setLastUpdateCheckTime(context, now);
            }
            LogStore.ok("检查更新完成(API): latest=v" + apiRes.latestVersion + " hasUpdate=" + apiRes.hasUpdate);
            return apiRes;
        }

        // 2. API 不可达或触发限流时，降级解析 Web /releases/latest 302 重定向
        CheckResult webRes = fetchViaWebRedirect(current, now);
        if (webRes != null && webRes.ok) {
            lastResult = webRes;
            if (context != null) {
                OriginBackupStore.setLastUpdateCheckTime(context, now);
            }
            LogStore.ok("检查更新完成(Web): latest=v" + webRes.latestVersion + " hasUpdate=" + webRes.hasUpdate);
            return webRes;
        }

        String errMsg;
        if (webRes != null && !webRes.errorMsg.isEmpty()
                && (apiRes == null || apiRes.errorMsg.isEmpty() || apiRes.errorMsg.contains("备用通道"))) {
            errMsg = webRes.errorMsg;
        } else if (apiRes != null && !apiRes.errorMsg.isEmpty()) {
            errMsg = apiRes.errorMsg;
        } else if (webRes != null && !webRes.errorMsg.isEmpty()) {
            errMsg = webRes.errorMsg;
        } else {
            errMsg = "网络连接失败，请稍后重试";
        }
        LogStore.warn("检查更新失败: " + errMsg);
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
                        code == 403 ? "GitHub API 访问受限，正在尝试备用通道" : ("HTTP " + code),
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
                            "检测到 GitHub 新版本 v" + cleanVer + "，点击下方按钮前往下载安装或查看完整发布说明。",
                            apkUrl, 0L, resolvedLoc, "", "GitHub Web", now
                    );
                }
            }
            return new CheckResult(
                    false, false, currentVersion, "", "", "", "", "", 0L,
                    AppMeta.GITHUB_RELEASES_URL, "备用通道返回 HTTP " + code, "web", now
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

    /**
     * 规范化版本号（去前缀 v/V 与后缀元数据）。
     */
    public static String normalizeVersion(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1).trim();
        }
        return s;
    }

    /**
     * 语义化版本号比对：
     * > 0 表示 a 比 b 新；0 表示相同；< 0 表示 a 比 b 旧。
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
                t = "【" + t.substring(4).trim() + "】";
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
        if (t == null) return "网络连接失败";
        String name = t.getClass().getSimpleName();
        if (name.contains("UnknownHost")) return "无法解析 GitHub 域名，请检查网络或代理";
        if (name.contains("Timeout")) return "连接 GitHub 超时，请稍后重试";
        if (name.contains("SSL") || name.contains("Cert")) return "HTTPS 安全连接异常";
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
     * 内置离线可读的完整版本演进更新日志（无网络也可随时查阅）。
     */
    public static List<ChangelogEntry> getLocalChangelog() {
        List<ChangelogEntry> list = new ArrayList<>();
        list.add(new ChangelogEntry(
                "3.0.0",
                "2026-12-19",
                "全新品牌",
                Arrays.asList(
                        "全新独立品牌正式升级为「SIM Air 3.0」，启用独立应用包名 com.simair.app 与全套独立配置、日志与自动更新通道。",
                        "启用全新原创浅蓝色双星环 SIM 图标（清透晴空蓝渐变 + 雾白切角 SIM + 悬浮双星环），同步适配 Android 13+ 莫奈单色主题图标与状态栏通知矢量小图标。",
                        "全面重构并加固核心界面交互、生命周期安全、弹窗滚动适配与全系统深浅色对比度体验。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.5.1",
                "2026-12-15",
                "还原专修",
                Arrays.asList(
                        "彻底修复一加 Ace 5 / ColorOS 15（Android 15 QPR2+）在 KernelSU / Magisk 原生 Root 及 Shizuku 模式下点击「还原」后国家码与运营商名仍卡在伪装值（如 ovIso=jp / simName=NTT docomo）的顽固 Bug。",
                        "根治 Android 15 QPR2+ secureOverrideConfig 拦截 UID 0 执行 persistent=true 导致的残留问题：Root 还原新增 IPhoneSubInfo 直读真实 ICCID + 无条件扫描清理 com.android.phone / carrierconfig 跨 CarrierId 持久化 override XML，同步预防新写入时在 Android 15–17 落盘持久化 XML。",
                        "修复还原阶段的异步 mHandler.post() 竞态与重载顺序缺陷：先同步轮询排空回写脉冲，并将非小米机型的 LOADED 刷新移至终态核验之前，杜绝核验后盲目重载把磁盘旧覆写重新拉回内存。",
                        "升级两阶段运行时对冲引擎（先写回真实国家码与运营商名，再以 AOSP 默认空值对冲清零 ovIso/ovCar 并自检防回弹），同时修正还原未完全生效时的日志级别与状态提示。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.5.0",
                "2026-12-14",
                "体验升级",
                Arrays.asList(
                        "新增「网络显示名未变更」智能提示弹窗：当修改时部分 ROM 或基带限制导致网络显示名未能更改时，自动弹出卡片式说明，清晰给出解决方法（开关飞行模式、开启深度模式、飞行模式+Wi-Fi、原生 Root）以及对各类 App 是否存在实际影响。",
                        "全面重构原始 SIM 名称备份与还原：进入应用即自动记录每张 SIM 卡的真实原始运营商名、卡槽显示名与网络名（完整兼容非四大运营商 / 虚拟运营商 / 自定义卡槽名），彻底修复还原后错误变成 China Unicom 的问题。",
                        "全面增强原生 Root 权限获取与兼容性：新增 /debug_ramdisk/su 与 Magisk / KernelSU / KernelSU Next / SukiSU / APatch 管理器识别，新增 su -c / stdin 交互管道 / --mount-master 多策略自动回退，改用环境变量传参杜绝 stdin 截断，修复部分已 Root 设备无法授权或无响应的问题。",
                        "未检测到 Shizuku 权限时在顶部通道卡、提权抽屉与操作提示中直接提供 Shevery（Shizuku 增强分支）GitHub 仓库链接，并支持一键拉起已安装的 Shevery。",
                        "新增中国广电（46015）专属提醒：检测到广电用户启用「深度无痕模式」或以深度模式应用时，主动弹出提醒告知 5G 将降级为 4G，并支持一键切回兼容模式保留 5G。",
                        "重新梳理与优化主界面 Apple HIG 分组排版：将原 6 行混合配置拆分为「掩埋目标」与「引擎与防护」两大清晰分组，优化间距、对齐、雷达瓷砖信息层次与弹窗视觉节奏。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.6",
                "2026-12-13",
                "紧急修复",
                Arrays.asList(
                        "紧急修复小米澎湃OS 3（HyperOS 3 / Android 16）在 v2.4.5 上可能触发黑屏关机/硬重启的严重问题：彻底移除单次写入中重复叠写 3 次 overrideConfig 与强制连续调用 2 次 updateConfigForPhoneId(\"LOADED\") 的高危刷新，Android 15–17 直接采用单次 persistent=false 安全运行时覆写，避免冲击 com.android.phone 与基带重载保护。",
                        "彻底封死 SIM_STATE_CHANGED 自动恢复无限死循环风暴：废除 2.5 秒短冷却，改为写入完成后持久化计时 30 秒冷却，手动应用/还原同步增加 45 秒防反噬冷却，移除重复触发的 SIM READY 广播监听，并新增「本轮开机单卡槽熔断保护 + 次数上限」——若系统未回读到目标值立即熔断停写。",
                        "精简委派态 IPC 探测：移除委派上下文下伪造系统包名探测 ICarrierConfigLoader / ISub 的多余尝试，写入后等待刷新改用零额外 IPC 轻量轮询。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.5",
                "2026-12-13",
                "已由2.4.6替代",
                Arrays.asList(
                        "专项适配小米澎湃OS 3（HyperOS 3 / Android 16）：修复审计读取被 MIUI 隐私保护/空白通行证或 Shell 限制拦截导致全字段显示为空的问题，新增底层 SystemProperties 直读兜底与委派权限直读 SubscriptionInfo / CarrierConfig。",
                        "新增 SIM 未就绪保护与未就绪 SIM 0/6 计分修正，并在日志中新增 ovIso / SIM 状态诊断字段。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.4",
                "2026-12-13",
                "状态栏修复",
                Arrays.asList(
                        "彻底修复一加 13 / ColorOS 15–16 等机型自定义「运营商 SPN」后状态栏与锁屏运营商名称直接消失的问题：修正 AOSP CarrierConfigEfData 的 spn_display_condition_override_int 位掩码（由错误的 0 改为 3，杜绝 showSpn=false && showPlmn=false 导致显示为空）。",
                        "修复 AOSP CarrierDisplayNameResolver 在 OPL 非空时落入未实现 TODO 分支导致 PNN 自定义运营商名被忽略的缺陷：改为下发空 OPL 覆盖数组以强制启用 PNN 首项，并同步处理自定义名称中的逗号与留空 SPN 保护。",
                        "移除兼容模式下会导致 Wi-Fi 通话状态栏变空的 wfc_carrier_name_override_by_pnn_bool 强覆写，并同步加固还原阶段对旧版 spn_display_condition_override_int=0 的彻底中和。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.3",
                "2026-12-13",
                "精准还原",
                Arrays.asList(
                        "彻底根治「还原后国家码自动跳回/卡在 JP」的问题：将永不被伪装污染的物理 SIM 真实 IMSI 提升为还原第一权威来源（并支持通过委派 TelephonyManager 直读），彻底拦截旧版被 44010/JP/NTT docomo 污染的本地脏备份与 SubscriptionInfo 缓存。",
                        "修复美/加/墨等 6 位 PLMN 实体卡（如 T-Mobile US 310260）在国内漫游时反推 MCC/MNC 被误截为 5 位的问题，并增强跨国家脏备份自愈与还原成功后真实快照强制锁定。",
                        "优化 Shizuku / Root 双通道还原时序：恢复 MCC/MNC 后改为轮询确认 simOperator 与 CarrierId 切回后再清空 CarrierConfig，扩大残留持久化覆写检测范围，并消除后台自动恢复与手动还原的竞态。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.2",
                "2026-12-13",
                "还原修复",
                Arrays.asList(
                        "彻底修复 Android 14–17（含红米/小米 HyperOS 等机型）点击「还原」提示成功但 SIM 国家码/运营商名未恢复的问题：新增双步原值回写脉冲引擎，先驱动 UiccProfile 写回真实国家码与运营商名，再彻底清空全部 CarrierConfig 覆盖。",
                        "修复 Shizuku 审计查询 CarrierConfig 时包名与 UID 不匹配导致的覆盖态漏检与原始备份污染，新增物理 SubscriptionInfo MCC/MNC 与真实 IMSI 多源反推，即使升级前已处于伪装态也能一键真还原。",
                        "修正还原顺序（先清伪装 CarrierId 持久化缓存 → 恢复 MCC/MNC → 回写国家码 → 彻底清空 → 恢复卡槽名），并新增还原后国家码实值核验，杜绝假成功提示。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.1",
                "2026-12-13",
                "自动更新",
                Arrays.asList(
                        "新增「更新后首次启动更新日志弹窗」：每次版本更新后首次打开应用自动弹出新特性说明，后续进入不再打扰。",
                        "新增「GitHub 自动检查更新」：启动即自动检测 GitHub 最新 Release（API + Web 重定向双通道防限流），发现新版本主动提醒并提供 APK 直链下载。",
                        "新增「更新日志与检查更新」抽屉：可随时手动检查更新、开关自动检查并回看全版本更新历程。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.4.0",
                "2026-12-13",
                "原生 Root",
                Arrays.asList(
                        "新增原生 Root 模式：兼容 Magisk / KernelSU / APatch，通过独立 UID 0 特权进程直连系统 Telephony 服务，免装 Shizuku、免重启零闪退。",
                        "新增 Apple HIG「提权引擎与 Root 模式」切换抽屉，支持智能自动 / 原生 Root / Shizuku 免 Root 一键切换与端到端自检。",
                        "Root 模式支持单次批量 SIM 实时审计与开机零依赖全自动批处理恢复。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.3.0",
                "2026-12-13",
                "自动恢复",
                Arrays.asList(
                        "新增三通道重启自动恢复引擎（Shizuku Binder 唤醒直连 + 开机/Wi-Fi JobScheduler 补检 + 打开自愈），解决 Android 14–17 重启清空痛点。",
                        "新增双卡单次批处理恢复与原始 SIM 参数防污染自愈备份。"
                )
        ));
        list.add(new ChangelogEntry(
                "2.2.0",
                "2026-12-10",
                "旗舰重塑",
                Arrays.asList(
                        "全面重构为 Apple HIG 液态玻璃质感界面，支持 OriginOS / HyperOS / ColorOS / One UI / HarmonyOS / Pixel 等全系统自动识别适配。",
                        "采用 INSTR_FLAG_NO_RESTART 免重启提权与 4 层协同无痕掩埋，实机验证覆盖 Android 8–17（API 26–37+）。"
                )
        ));
        return list;
    }
}
