package com.simair.app.core;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import com.simair.app.i18n.L;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Full device, Android version (API 26-37+) and vendor/international custom
 * ROM auto-detection engine. Purely read-only probing, zero extra
 * permissions, stable across Android 8 to Android 17.
 */
public final class DeviceEnvDetector {

    public enum RomFamily {
        ORIGIN_OS("OriginOS", "Atomic glow", "توهّج ذرّي"),
        FUNTOUCH_OS("Funtouch OS", "Light and flowing", "خفيف وانسيابي"),
        HYPER_OS("HyperOS", "Bold translucency", "شفافية جريئة"),
        MIUI("MIUI", "Classic lightness", "خفة كلاسيكية"),
        COLOR_OS("ColorOS", "Aquatic fluidity", "انسيابية مائية"),
        OXYGEN_OS("OxygenOS", "Burden-free minimalism", "بساطة بلا أعباء"),
        REALME_UI("realme UI", "Vibrant clarity", "صفاء نابض"),
        ONE_UI("One UI", "Spacious, one-handed", "مساحة واسعة بيد واحدة"),
        HARMONY_OS("HarmonyOS", "Harmony glow", "توهّج متناغم"),
        EMUI("EMUI", "Serene light and shadow", "ضوء وظل هادئان"),
        MAGIC_OS("MagicOS", "Elegant glow", "توهّج أنيق"),
        FLYME("Flyme", "Elegant breathing space", "مساحة تنفّس أنيقة"),
        NOTHING_OS("Nothing OS", "Minimal order", "نظام بسيط"),
        PIXEL_AOSP("Pixel / Android", "Dynamic color", "ألوان ديناميكية");

        public final String displayName;
        /** English base style tag; kept for existing callers. Prefer {@link #getStyleTag()}. */
        public final String styleTag;
        public final String styleTagAr;

        RomFamily(String displayName, String styleTag, String styleTagAr) {
            this.displayName = displayName;
            this.styleTag = styleTag;
            this.styleTagAr = styleTagAr;
        }

        /** Brand display name (not localized). */
        public String getDisplayName() {
            return displayName;
        }

        /** Localized style tag for display. */
        public String getStyleTag() {
            return L.t(styleTag, styleTagAr);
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

        // Capability set derived automatically from the Android version
        public final boolean supportsDisplayCutout;     // API 28+
        public final boolean supportsSpotShadow;        // API 28+
        public final boolean supportsGestureNavApi;     // API 29+
        public final boolean supportsInsetsController;  // API 30+
        public final boolean supportsWindowBlur;        // API 31+
        public final boolean supportsDynamicColor;      // API 31+
        public final boolean supportsRoundedCorners;    // API 31+
        public final boolean isAndroid14Plus;           // API 34+
        public final boolean isCompactScreen;           // sw < 360dp
        public final boolean isWideScreen;              // sw >= 600dp (unfolded foldable / tablet)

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
            if (sdkInt >= 35) return L.t("Next-generation system \u00b7 full-screen safe areas + advanced frosted glass + concentric physical-corner adaptation",
                    "نظام من الجيل الجديد \u00b7 مناطق آمنة بملء الشاشة + زجاج مصنفر متقدم + تكيّف متّحد المركز مع الزوايا الفعلية");
            if (sdkInt >= 34) return L.t("Android 14 \u00b7 modern full-screen safe areas + window background blur + dynamic color",
                    "Android 14 \u00b7 مناطق آمنة حديثة بملء الشاشة + تمويه خلفية النوافذ + ألوان ديناميكية");
            if (sdkInt >= 31) return L.t("Android 12-13 \u00b7 hardware frosted glass + wallpaper dynamic color + screen-corner alignment",
                    "Android 12-13 \u00b7 زجاج مصنفر بالعتاد + ألوان ديناميكية من الخلفية + محاذاة زوايا الشاشة");
            if (sdkInt >= 30) return L.t("Android 11 \u00b7 WindowInsetsController immersive bars + lightweight glass layer",
                    "Android 11 \u00b7 أشرطة غامرة عبر WindowInsetsController + طبقة زجاجية خفيفة");
            if (sdkInt >= 29) return L.t("Android 10 \u00b7 full-screen gesture immersion + light/dark theme following",
                    "Android 10 \u00b7 انغماس بإيماءات ملء الشاشة + تتبّع المظهر الفاتح والداكن");
            return L.t("Android 8-9 \u00b7 classic compatibility rendering layer + zero-crash degraded visual engine",
                    "Android 8-9 \u00b7 طبقة عرض توافقية كلاسيكية + محرك بصري مخفّض دون أعطال");
        }
    }

    private static volatile DeviceProfile cached;

    private DeviceEnvDetector() {}

    public static DeviceProfile detect(Context context) {
        L.init(context);
        if (cached != null) return cached;
        DeviceProfile profile = buildProfile(context);
        cached = profile;
        return profile;
    }

    public static DeviceProfile refresh(Context context) {
        L.init(context);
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

        // Screen resolution, smallest-width dp and refresh rate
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
            // Domestic (CN) vivo/iQOO defaults to OriginOS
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
