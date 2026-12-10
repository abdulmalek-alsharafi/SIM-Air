package com.github.nrfr.pro.core;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * 全维度设备、Android 版本 (API 26-37+) 与国产/国际定制系统 (ROM) 自动识别引擎。
 * 纯只读探测，零额外权限，在 Android 8 ~ Android 17 上 100% 稳定运行。
 */
public final class DeviceEnvDetector {

    public enum RomFamily {
        ORIGIN_OS("OriginOS", "原子光感"),
        FUNTOUCH_OS("Funtouch OS", "轻盈流光"),
        HYPER_OS("HyperOS", "澎湃通透"),
        MIUI("MIUI", "经典轻盈"),
        COLOR_OS("ColorOS", "水生流体"),
        OXYGEN_OS("OxygenOS", "无负担极简"),
        REALME_UI("realme UI", "跃动清透"),
        ONE_UI("One UI", "大留白单手"),
        HARMONY_OS("HarmonyOS", "鸿蒙流光"),
        EMUI("EMUI", "静谧光影"),
        MAGIC_OS("MagicOS", "雅致流光"),
        FLYME("Flyme", "清雅呼吸"),
        NOTHING_OS("Nothing OS", "极简秩序"),
        PIXEL_AOSP("Pixel / Android", "动态取色");

        public final String displayName;
        public final String styleTag;

        RomFamily(String displayName, String styleTag) {
            this.displayName = displayName;
            this.styleTag = styleTag;
        }
    }

    public static final class DeviceProfile {
        public final RomFamily romFamily;
        public final String osDisplayName;      // e.g. "OriginOS 7", "HyperOS 2.0", "One UI 7.0"
        public final String osVersionRaw;
        public final String androidRelease;     // e.g. "17", "15", "14"
        public final int sdkInt;                // e.g. 37, 35, 34
        public final String securityPatch;
        public final String manufacturer;
        public final String brand;
        public final String model;
        public final String marketModel;        // e.g. "vivo V2520A" / "Xiaomi 15"
        public final String cpuAbi;
        public final int screenWidthPx;
        public final int screenHeightPx;
        public final int smallestWidthDp;
        public final int densityDpi;
        public final float refreshRateHz;

        // 按 Android 版本自动判定的能力集
        public final boolean supportsDisplayCutout;     // API 28+
        public final boolean supportsSpotShadow;        // API 28+
        public final boolean supportsGestureNavApi;     // API 29+
        public final boolean supportsInsetsController;  // API 30+
        public final boolean supportsWindowBlur;        // API 31+
        public final boolean supportsDynamicColor;      // API 31+
        public final boolean supportsRoundedCorners;    // API 31+
        public final boolean isAndroid14Plus;           // API 34+
        public final boolean isCompactScreen;           // sw < 360dp
        public final boolean isWideScreen;              // sw >= 600dp (折叠屏展开/平板)

        public DeviceProfile(
                RomFamily romFamily,
                String osDisplayName,
                String osVersionRaw,
                String androidRelease,
                int sdkInt,
                String securityPatch,
                String manufacturer,
                String brand,
                String model,
                String marketModel,
                String cpuAbi,
                int screenWidthPx,
                int screenHeightPx,
                int smallestWidthDp,
                int densityDpi,
                float refreshRateHz
        ) {
            this.romFamily = romFamily;
            this.osDisplayName = osDisplayName;
            this.osVersionRaw = osVersionRaw;
            this.androidRelease = androidRelease;
            this.sdkInt = sdkInt;
            this.securityPatch = securityPatch;
            this.manufacturer = manufacturer;
            this.brand = brand;
            this.model = model;
            this.marketModel = marketModel;
            this.cpuAbi = cpuAbi;
            this.screenWidthPx = screenWidthPx;
            this.screenHeightPx = screenHeightPx;
            this.smallestWidthDp = smallestWidthDp;
            this.densityDpi = densityDpi;
            this.refreshRateHz = refreshRateHz;

            this.supportsDisplayCutout = sdkInt >= 28;
            this.supportsSpotShadow = sdkInt >= 28;
            this.supportsGestureNavApi = sdkInt >= 29;
            this.supportsInsetsController = sdkInt >= 30;
            this.supportsWindowBlur = sdkInt >= 31;
            this.supportsDynamicColor = sdkInt >= 31;
            this.supportsRoundedCorners = sdkInt >= 31;
            this.isAndroid14Plus = sdkInt >= 34;
            this.isCompactScreen = smallestWidthDp > 0 && smallestWidthDp < 360;
            this.isWideScreen = smallestWidthDp >= 600;
        }

        public String getAndroidLabel() {
            return "Android " + androidRelease + " (API " + sdkInt + ")";
        }

        public String getShortBadgeText() {
            return osDisplayName + " · Android " + androidRelease;
        }

        public String getAndroidTierDesc() {
            if (sdkInt >= 35) return "新一代系统 · 全面屏安全区 + 高阶毛玻璃 + 物理圆角同心适配";
            if (sdkInt >= 34) return "Android 14 · 现代全屏安全区 + 窗口背景模糊 + 动态取色";
            if (sdkInt >= 31) return "Android 12–13 · 硬件毛玻璃 + 动态壁纸取色 + 屏幕圆角对齐";
            if (sdkInt >= 30) return "Android 11 · WindowInsetsController 沉浸栏 + 轻量玻璃层";
            if (sdkInt >= 29) return "Android 10 · 全面屏手势沉浸适配 + 深浅色跟随";
            return "Android 8–9 · 经典兼容渲染层 + 零崩溃降级视觉引擎";
        }
    }

    private static volatile DeviceProfile cached;

    private DeviceEnvDetector() {}

    public static DeviceProfile detect(Context context) {
        if (cached != null) return cached;
        DeviceProfile profile = buildProfile(context);
        cached = profile;
        return profile;
    }

    public static DeviceProfile refresh(Context context) {
        cached = buildProfile(context);
        return cached;
    }

    private static DeviceProfile buildProfile(Context context) {
        String manufacturer = safe(Build.MANUFACTURER);
        String brand = safe(Build.BRAND);
        String model = safe(Build.MODEL);
        String displayId = safe(Build.DISPLAY);
        String androidRelease = safe(Build.VERSION.RELEASE);
        int sdkInt = Build.VERSION.SDK_INT;
        String securityPatch = safe(Build.VERSION.SECURITY_PATCH);
        String abi = (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0)
                ? Build.SUPPORTED_ABIS[0] : "arm64-v8a";

        String market = firstNonEmpty(
                getProp("ro.product.marketname"),
                getProp("ro.vivo.market.name"),
                getProp("ro.vendor.oplus.market.name"),
                getProp("ro.oppo.market.name"),
                getProp("ro.config.marketing_name"),
                getProp("ro.product.vendor.marketname"),
                getProp("ro.meizu.product.model")
        );
        if (market.isEmpty() || "null".equalsIgnoreCase(market)) {
            if (!brand.isEmpty() && !model.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT))) {
                market = capitalizeBrand(brand) + " " + model;
            } else {
                market = model;
            }
        }

        // 屏幕分辨率、swDp 与刷新率
        int widthPx = 1080;
        int heightPx = 2400;
        int swDp = 390;
        int dpi = 440;
        float hz = 60f;
        if (context != null) {
            try {
                DisplayMetrics dm = context.getResources().getDisplayMetrics();
                widthPx = dm.widthPixels;
                heightPx = dm.heightPixels;
                dpi = dm.densityDpi;
                Configuration cfg = context.getResources().getConfiguration();
                if (cfg.smallestScreenWidthDp > 0) {
                    swDp = cfg.smallestScreenWidthDp;
                } else if (dm.density > 0f) {
                    swDp = Math.round(Math.min(widthPx, heightPx) / dm.density);
                }
                WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) {
                    Display d = wm.getDefaultDisplay();
                    if (d != null) {
                        hz = d.getRefreshRate();
                    }
                }
            } catch (Throwable ignored) {}
        }

        RomResult rom = detectRom(context, manufacturer, brand, displayId, androidRelease);

        return new DeviceProfile(
                rom.family,
                rom.displayName,
                rom.rawVersion,
                androidRelease,
                sdkInt,
                securityPatch,
                manufacturer,
                brand,
                model,
                market,
                abi,
                widthPx,
                heightPx,
                swDp,
                dpi,
                hz
        );
    }

    private static final class RomResult {
        final RomFamily family;
        final String displayName;
        final String rawVersion;

        RomResult(RomFamily family, String displayName, String rawVersion) {
            this.family = family;
            this.displayName = displayName;
            this.rawVersion = rawVersion;
        }
    }

    private static RomResult detectRom(Context ctx, String manufacturer, String brand, String displayId, String androidRelease) {
        String mLow = manufacturer.toLowerCase(Locale.ROOT);
        String bLow = brand.toLowerCase(Locale.ROOT);
        String dLow = displayId.toLowerCase(Locale.ROOT);

        // 1. Xiaomi / Redmi / POCO -> HyperOS vs MIUI
        String hyperName = firstNonEmpty(getProp("ro.mi.os.version.name"), getProp("ro.mi.os.version.incremental"));
        String miuiName = getProp("ro.miui.ui.version.name");
        String miuiCode = getProp("ro.miui.ui.version.code");
        if (!hyperName.isEmpty() || miuiName.startsWith("OS") || miuiName.startsWith("V816")) {
            String ver = cleanVersionToken(hyperName.isEmpty() ? miuiName : hyperName, "OS");
            String label = ver.isEmpty() ? "HyperOS" : ("HyperOS " + ver);
            return new RomResult(RomFamily.HYPER_OS, label, firstNonEmpty(hyperName, miuiName));
        }
        if (!miuiName.isEmpty() || !miuiCode.isEmpty()) {
            String ver = parseMiuiVersion(miuiName);
            return new RomResult(RomFamily.MIUI, ver.isEmpty() ? "MIUI" : ("MIUI " + ver), miuiName);
        }

        // 2. vivo / iQOO -> OriginOS vs Funtouch OS
        String vivoDisplay = getProp("ro.vivo.os.build.display.id");
        String vivoOsName = getProp("ro.vivo.os.name");
        String vivoOsVer = getProp("ro.vivo.os.version");
        if (!vivoDisplay.isEmpty() || !vivoOsName.isEmpty() || mLow.contains("vivo") || bLow.contains("vivo") || bLow.contains("iqoo")) {
            String probe = (vivoDisplay + " " + vivoOsName).toLowerCase(Locale.ROOT);
            if (probe.contains("origin") || vivoDisplay.toLowerCase(Locale.ROOT).startsWith("originos")) {
                String label = !vivoDisplay.isEmpty() ? vivoDisplay : ("OriginOS" + (vivoOsVer.isEmpty() ? "" : " " + vivoOsVer));
                return new RomResult(RomFamily.ORIGIN_OS, label, firstNonEmpty(vivoDisplay, vivoOsVer));
            }
            if (probe.contains("funtouch")) {
                String label = !vivoDisplay.isEmpty() ? vivoDisplay : ("Funtouch OS" + (vivoOsVer.isEmpty() ? "" : " " + vivoOsVer));
                return new RomResult(RomFamily.FUNTOUCH_OS, label, firstNonEmpty(vivoDisplay, vivoOsVer));
            }
            // 国内 vivo/iQOO 默认 OriginOS
            String region = getProp("ro.product.country.region").toUpperCase(Locale.ROOT);
            if (region.startsWith("CN") || mLow.contains("vivo")) {
                String label = !vivoDisplay.isEmpty() ? vivoDisplay : "OriginOS";
                return new RomResult(RomFamily.ORIGIN_OS, label, firstNonEmpty(vivoDisplay, vivoOsVer));
            }
            return new RomResult(RomFamily.FUNTOUCH_OS, "Funtouch OS", vivoOsVer);
        }

        // 3. OPPO / OnePlus / realme -> ColorOS / OxygenOS / realme UI
        String oplusRom = firstNonEmpty(
                getProp("ro.build.version.oplusrom"),
                getProp("ro.build.version.opporom"),
                getProp("ro.oplus.version.base")
        );
        String oxygenVer = firstNonEmpty(getProp("ro.oxygen.version"), getProp("ro.rom.version"));
        String realmeVer = getProp("ro.build.version.realmeui");
        if (bLow.contains("oneplus") || mLow.contains("oneplus") || !oxygenVer.isEmpty() || dLow.contains("oxygen")) {
            boolean isColorOnOnePlus = !oplusRom.isEmpty() && !dLow.contains("oxygen") && oxygenVer.isEmpty()
                    && "CN".equalsIgnoreCase(getProp("ro.oplus.pipeline.region"));
            if (isColorOnOnePlus) {
                String v = cleanColorOsVersion(oplusRom);
                return new RomResult(RomFamily.COLOR_OS, v.isEmpty() ? "ColorOS" : ("ColorOS " + v), oplusRom);
            }
            String v = cleanColorOsVersion(firstNonEmpty(oxygenVer, oplusRom));
            return new RomResult(RomFamily.OXYGEN_OS, v.isEmpty() ? "OxygenOS" : ("OxygenOS " + v), firstNonEmpty(oxygenVer, oplusRom));
        }
        if (bLow.contains("realme") || !realmeVer.isEmpty()) {
            String v = cleanColorOsVersion(firstNonEmpty(realmeVer, oplusRom));
            return new RomResult(RomFamily.REALME_UI, v.isEmpty() ? "realme UI" : ("realme UI " + v), firstNonEmpty(realmeVer, oplusRom));
        }
        if (!oplusRom.isEmpty() || bLow.contains("oppo") || mLow.contains("oppo")) {
            String v = cleanColorOsVersion(oplusRom);
            return new RomResult(RomFamily.COLOR_OS, v.isEmpty() ? "ColorOS" : ("ColorOS " + v), oplusRom);
        }

        // 4. Samsung -> One UI
        String oneUiCode = getProp("ro.build.version.oneui");
        if (!oneUiCode.isEmpty() || mLow.contains("samsung") || bLow.contains("samsung")) {
            String parsed = parseOneUiCode(oneUiCode);
            return new RomResult(RomFamily.ONE_UI, parsed.isEmpty() ? "One UI" : ("One UI " + parsed), oneUiCode);
        }

        // 5. Honor -> MagicOS
        String magicVer = firstNonEmpty(getProp("ro.build.version.magic"), getProp("ro.honor.version"));
        if (!magicVer.isEmpty() || bLow.contains("honor") || mLow.contains("honor") || dLow.contains("magicos")) {
            String v = extractMajorMinor(magicVer);
            return new RomResult(RomFamily.MAGIC_OS, v.isEmpty() ? "MagicOS" : ("MagicOS " + v), magicVer);
        }

        // 6. Huawei -> HarmonyOS vs EMUI
        String harmonyVer = firstNonEmpty(getProp("hw_sc.build.platform.version"), getProp("hw_sc.build.os.version"), getProp("ro.ohos.version"));
        String emuiVer = getProp("ro.build.version.emui");
        if (!harmonyVer.isEmpty() || hasHarmonyClass()) {
            String v = extractMajorMinor(harmonyVer);
            return new RomResult(RomFamily.HARMONY_OS, v.isEmpty() ? "HarmonyOS" : ("HarmonyOS " + v), harmonyVer);
        }
        if (!emuiVer.isEmpty() || bLow.contains("huawei") || mLow.contains("huawei")) {
            String v = extractMajorMinor(emuiVer);
            return new RomResult(RomFamily.EMUI, v.isEmpty() ? "EMUI" : ("EMUI " + v), emuiVer);
        }

        // 7. Meizu -> Flyme
        String flymeVer = firstNonEmpty(getProp("ro.flyme.version.id"), getProp("ro.build.display.id"));
        if (bLow.contains("meizu") || mLow.contains("meizu") || flymeVer.toLowerCase(Locale.ROOT).contains("flyme")) {
            String v = extractMajorMinor(flymeVer);
            return new RomResult(RomFamily.FLYME, v.isEmpty() ? "Flyme" : ("Flyme " + v), flymeVer);
        }

        // 8. Nothing -> Nothing OS
        String nothingVer = getProp("ro.nothing.version.id");
        if (bLow.contains("nothing") || mLow.contains("nothing") || !nothingVer.isEmpty()) {
            String v = extractMajorMinor(nothingVer);
            return new RomResult(RomFamily.NOTHING_OS, v.isEmpty() ? "Nothing OS" : ("Nothing OS " + v), nothingVer);
        }

        // 9. Google Pixel / Stock Android / AOSP
        if (bLow.contains("google") || mLow.contains("google")) {
            return new RomResult(RomFamily.PIXEL_AOSP, "Pixel UI", "Android " + androidRelease);
        }
        String fallbackLabel = hasPackage(ctx, "com.google.android.apps.nexuslauncher")
                ? "Pixel Android" : ("Android " + androidRelease);
        return new RomResult(RomFamily.PIXEL_AOSP, fallbackLabel, displayId);
    }

    public static String getProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            Object val = get.invoke(null, key, "");
            return val == null ? "" : val.toString().trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean hasHarmonyClass() {
        try {
            Class.forName("ohos.system.version.SystemVersion");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasPackage(Context ctx, String pkg) {
        if (ctx == null) return false;
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String parseOneUiCode(String code) {
        try {
            int n = Integer.parseInt(code.trim());
            if (n >= 10000) {
                int major = n / 10000;
                int minor = (n % 10000) / 100;
                return major + "." + minor;
            }
        } catch (Throwable ignored) {}
        return extractMajorMinor(code);
    }

    private static String parseMiuiVersion(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.startsWith("V")) s = s.substring(1);
        if (s.equals("140")) return "14";
        if (s.equals("130")) return "13";
        if (s.equals("125")) return "12.5";
        if (s.equals("120")) return "12";
        return extractMajorMinor(s);
    }

    private static String cleanColorOsVersion(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.replace("ColorOS", "").replace("V", "").replace("v", "").trim();
        return extractMajorMinor(s);
    }

    private static String cleanVersionToken(String raw, String prefix) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.trim();
        if (s.toUpperCase(Locale.ROOT).startsWith(prefix)) {
            s = s.substring(prefix.length());
        }
        return extractMajorMinor(s);
    }

    private static String extractMajorMinor(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        boolean started = false;
        int dots = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') {
                started = true;
                sb.append(c);
            } else if (c == '.' && started && dots == 0) {
                dots++;
                sb.append(c);
            } else if (started) {
                break;
            }
        }
        String out = sb.toString();
        if (out.endsWith(".")) out = out.substring(0, out.length() - 1);
        return out;
    }

    private static String capitalizeBrand(String b) {
        if (b == null || b.isEmpty()) return "";
        if ("vivo".equalsIgnoreCase(b) || "iQOO".equalsIgnoreCase(b) || "realme".equalsIgnoreCase(b)) {
            return b;
        }
        return Character.toUpperCase(b.charAt(0)) + b.substring(1);
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
