package com.github.nrfr.pro.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.github.nrfr.pro.core.DeviceEnvDetector;
import com.github.nrfr.pro.core.OriginBackupStore;
import java.lang.reflect.Method;

/**
 * Apple HIG × 全品牌 Android 系统自适应视觉引擎：
 * 1) 以 Apple Human Interface Guidelines (Liquid Glass / Inset Grouped / Concentricity / Semantic Color) 为核心骨架；
 * 2) 自动识别当前设备 ROM（OriginOS / HyperOS / ColorOS / One UI / HarmonyOS / MagicOS / OxygenOS / Flyme / Pixel）
 *    与 Android 版本 (API 26–37+)，动态融合对应系统的几何圆角、色彩韵律、玻璃质感与人机留白；
 * 3) 内置纯矢量自绘 Apple 组件：iOS 弹簧开关 (AppleSwitchView)、环形隐蔽度仪表盘 (StealthRingView)、
 *    iOS 滑块分段控制器 (SegmentedControlView)、顶部柔和环境光晕背景 (AmbientHeaderBg)。
 */
public final class UiKit {

    public enum UiStyleMode {
        AUTO("自动适配", "按识别到的系统自动匹配"),
        APPLE_GLASS("Apple Liquid Glass", "纯净苹果液态玻璃与 iOS 留白"),
        ORIGIN_OS("OriginOS 原子光感", "蓝河青蓝通透 · 24dp 原子连续圆角"),
        HYPER_OS("HyperOS 澎湃极简", "澎湃蓝调 · 高对比轻盈留白"),
        COLOR_OS("ColorOS 水生流体", "温润流体色板 · 柔和通透卡片"),
        ONE_UI("One UI 舒适大留白", "大视区下拉友好 · 26dp 极润圆角"),
        HARMONY_MAGIC("Harmony / MagicOS", "鸿蒙雅致钴蓝 · 细腻高光描边"),
        OXYGEN_OS("OxygenOS 无负担", "高对比秩序感 · 利落精准圆角"),
        FLYME("Flyme 清雅呼吸", "清雅翠蓝 · 纤细呼吸感分隔"),
        PIXEL_AOSP("Pixel 动态取色", "Android 12+ 壁纸莫奈取色融合");

        public final String title;
        public final String desc;

        UiStyleMode(String title, String desc) {
            this.title = title;
            this.desc = desc;
        }

        public static UiStyleMode parse(String raw) {
            if (raw == null || raw.isEmpty()) return AUTO;
            for (UiStyleMode m : values()) {
                if (m.name().equalsIgnoreCase(raw)) return m;
            }
            return AUTO;
        }
    }

    /**
     * 完整视觉设计令牌（语义颜色 + 同心圆角几何 + 系统专属人机参数）。
     */
    public static final class Palette {
        public final boolean dark;
        public final DeviceEnvDetector.DeviceProfile device;
        public final UiStyleMode selectedMode;
        public final UiStyleMode resolvedStyle;
        public final String activeStyleName;

        // 语义颜色
        public final int bg;
        public final int surface;
        public final int surfaceAlt;
        public final int surfaceGlass;
        public final int navGlass;
        public final int sheetBg;
        public final int hairline;
        public final int stroke;
        public final int glassRim;
        public final int textPrimary;
        public final int textSecondary;
        public final int textHint;
        public final int accent;
        public final int accentEnd;
        public final int accentSoft;
        public final int accentText;
        public final int ok;
        public final int okSoft;
        public final int warn;
        public final int warnSoft;
        public final int err;
        public final int errSoft;
        public final int ripple;
        public final int ambientGlow;
        public final int shadowTint;

        // 同心圆角与版式几何参数（按系统 + 屏幕宽度自动适配）
        public final float cardRadiusDp;
        public final float innerRadiusDp;
        public final float pillRadiusDp;
        public final float sheetRadiusDp;
        public final int pagePaddingDp;
        public final int headerExtraTopDp;
        public final int maxContentWidthDp;

        public Palette(Context ctx, boolean dark, DeviceEnvDetector.DeviceProfile device, UiStyleMode selectedMode) {
            this.dark = dark;
            this.device = device;
            this.selectedMode = selectedMode;
            this.resolvedStyle = resolveStyle(selectedMode, device);
            this.activeStyleName = selectedMode == UiStyleMode.AUTO
                    ? (device.osDisplayName + " 自动适配")
                    : resolvedStyle.title;

            // 默认 Apple HIG 基准几何
            float cRad = 22f;
            float iRad = 13f;
            float sRad = 28f;
            int padH = device.isCompactScreen ? 14 : 18;
            int extraTop = 0;

            // 默认 Apple HIG 语义色板
            int cBg = dark ? 0xFF000000 : 0xFFF2F2F7;
            int cSurface = dark ? 0xFF1C1C1E : 0xFFFFFFFF;
            int cSurfaceAlt = dark ? 0xFF2C2C2E : 0xFFF5F5F8;
            int cGlass = dark ? 0xD81C1C1E : 0xE6FFFFFF;
            int cNavGlass = dark ? 0xD4121214 : 0xE8F5F5FA;
            int cSheetBg = dark ? 0xFF161618 : 0xFFF7F7FA;
            int cHairline = dark ? 0x3D545458 : 0x1F3C3C43;
            int cStroke = dark ? 0x26FFFFFF : 0x12000000;
            int cGlassRim = dark ? 0x2EFFFFFF : 0xCCFFFFFF;
            int cText1 = dark ? 0xFFFFFFFF : 0xFF111114;
            int cText2 = dark ? 0xFFA1A1AA : 0xFF63636A;
            int cText3 = dark ? 0xFF6E6E77 : 0xFF8E8E93;
            int cAccent = dark ? 0xFF0A84FF : 0xFF007AFF;
            int cAccentEnd = dark ? 0xFF409CFF : 0xFF2E95FF;
            int cOk = dark ? 0xFF30D158 : 0xFF34C759;
            int cWarn = dark ? 0xFFFF9F0A : 0xFFFF9500;
            int cErr = dark ? 0xFFFF453A : 0xFFFF3B30;
            int cGlow = dark ? 0x220A84FF : 0x18007AFF;

            switch (resolvedStyle) {
                case ORIGIN_OS:
                    // OriginOS 原子流体 + 蓝河通透光感
                    cRad = 24f;
                    iRad = 14f;
                    sRad = 30f;
                    cBg = dark ? 0xFF07090E : 0xFFF3F5FA;
                    cSurface = dark ? 0xFF161922 : 0xFFFFFFFF;
                    cSurfaceAlt = dark ? 0xFF212633 : 0xFFF4F6FB;
                    cGlass = dark ? 0xDC161A24 : 0xEAFFFFFF;
                    cNavGlass = dark ? 0xD80D1018 : 0xECF3F5FA;
                    cSheetBg = dark ? 0xFF13161E : 0xFFF6F8FC;
                    cAccent = dark ? 0xFF4B84FF : 0xFF2662FF;
                    cAccentEnd = dark ? 0xFF70A1FF : 0xFF4B89FF;
                    cOk = dark ? 0xFF2DD87E : 0xFF1EC46E;
                    cGlow = dark ? 0x283672FF : 0x1E2662FF;
                    break;

                case HYPER_OS:
                    // HyperOS 澎湃清透留白
                    cRad = 24f;
                    iRad = 14f;
                    sRad = 28f;
                    cBg = dark ? 0xFF000000 : 0xFFF5F6FA;
                    cSurface = dark ? 0xFF191B20 : 0xFFFFFFFF;
                    cSurfaceAlt = dark ? 0xFF252830 : 0xFFF2F4F8;
                    cAccent = dark ? 0xFF2E96FF : 0xFF0D84FF;
                    cAccentEnd = dark ? 0xFF56ADFF : 0xFF38A0FF;
                    cGlow = dark ? 0x240D84FF : 0x1A0D84FF;
                    break;

                case COLOR_OS:
                    // ColorOS 水生柔和流体
                    cRad = 22f;
                    iRad = 13f;
                    sRad = 28f;
                    cBg = dark ? 0xFF0A0B0E : 0xFFF5F6F8;
                    cSurface = dark ? 0xFF1B1D22 : 0xFFFFFFFF;
                    cSurfaceAlt = dark ? 0xFF272A31 : 0xFFF2F4F7;
                    cAccent = dark ? 0xFF3388FF : 0xFF0F6EFF;
                    cAccentEnd = dark ? 0xFF29B8A6 : 0xFF14A89B;
                    cGlow = dark ? 0x2414A89B : 0x180F6EFF;
                    break;

                case ONE_UI:
                    // Samsung One UI 大留白单手视区 + 26dp 极润圆角
                    cRad = 26f;
                    iRad = 16f;
                    sRad = 32f;
                    extraTop = 26; // 顶部额外呼吸留白，符合 One UI 单手触达工学
                    cBg = dark ? 0xFF000000 : 0xFFF2F2F5;
                    cSurface = dark ? 0xFF17171A : 0xFFFFFFFF;
                    cSurfaceAlt = dark ? 0xFF242429 : 0xFFF4F4F8;
                    cAccent = dark ? 0xFF3E9BFF : 0xFF0381FE;
                    cAccentEnd = dark ? 0xFF66B2FF : 0xFF2F9BFF;
                    cGlow = dark ? 0x220381FE : 0x160381FE;
                    break;

                case HARMONY_MAGIC:
                    // HarmonyOS / MagicOS 雅致珍珠雾面 + 鸿蒙钴蓝
                    cRad = 22f;
                    iRad = 13f;
                    sRad = 28f;
                    cBg = dark ? 0xFF000000 : 0xFFF1F3F5;
                    cSurface = dark ? 0xFF1A1B1E : 0xFFFFFFFF;
                    cSurfaceAlt = dark ? 0xFF27292E : 0xFFF3F5F8;
                    cAccent = dark ? 0xFF317AF7 : 0xFF0A59F7;
                    cAccentEnd = dark ? 0xFF5B96FF : 0xFF3B7BFF;
                    cGlow = dark ? 0x260A59F7 : 0x1A0A59F7;
                    break;

                case OXYGEN_OS:
                    // OxygenOS 无负担极简 + 精准 18dp 几何
                    cRad = 18f;
                    iRad = 11f;
                    sRad = 24f;
                    cBg = dark ? 0xFF000000 : 0xFFF4F4F6;
                    cSurface = dark ? 0xFF18181A : 0xFFFFFFFF;
                    cSurfaceAlt = dark ? 0xFF262629 : 0xFFF1F2F4;
                    cAccent = dark ? 0xFFFF4F5E : 0xFFE51937;
                    cAccentEnd = dark ? 0xFFFF7A85 : 0xFFFF3B54;
                    cGlow = dark ? 0x20FF4F5E : 0x14E51937;
                    break;

                case FLYME:
                    // Flyme 清雅通透
                    cRad = 20f;
                    iRad = 12f;
                    sRad = 26f;
                    cBg = dark ? 0xFF080A0D : 0xFFF4F6F9;
                    cSurface = dark ? 0xFF171B22 : 0xFFFFFFFF;
                    cSurfaceAlt = dark ? 0xFF222833 : 0xFFF2F5FA;
                    cAccent = dark ? 0xFF3E8CFF : 0xFF1F75FE;
                    cAccentEnd = dark ? 0xFF66A6FF : 0xFF4791FF;
                    cGlow = dark ? 0x241F75FE : 0x181F75FE;
                    break;

                case PIXEL_AOSP:
                    // Pixel / Android 12+ 真实系统莫奈动态取色（自动降级 Apple 蓝）
                    cRad = 24f;
                    iRad = 14f;
                    sRad = 28f;
                    int dyn = readDynamicAccentColor(ctx, dark);
                    if (dyn != 0) {
                        cAccent = dyn;
                        cAccentEnd = shiftLuminance(dyn, dark ? 1.15f : 1.18f);
                        cGlow = withAlpha(dyn, dark ? 0x26 : 0x1A);
                    } else {
                        cAccent = dark ? 0xFF8AB4F8 : 0xFF1A73E8;
                        cAccentEnd = dark ? 0xFFAECBFB : 0xFF4285F4;
                        cGlow = dark ? 0x248AB4F8 : 0x181A73E8;
                    }
                    break;

                case APPLE_GLASS:
                default:
                    // 保持纯正 Apple HIG Liquid Glass 色板
                    break;
            }

            this.bg = cBg;
            this.surface = cSurface;
            this.surfaceAlt = cSurfaceAlt;
            this.surfaceGlass = cGlass;
            this.navGlass = cNavGlass;
            this.sheetBg = cSheetBg;
            this.hairline = cHairline;
            this.stroke = cStroke;
            this.glassRim = cGlassRim;
            this.textPrimary = cText1;
            this.textSecondary = cText2;
            this.textHint = cText3;
            this.accent = cAccent;
            this.accentEnd = cAccentEnd;
            this.accentSoft = withAlpha(cAccent, dark ? 0x2E : 0x17);
            this.accentText = cAccent;
            this.ok = cOk;
            this.okSoft = withAlpha(cOk, dark ? 0x2B : 0x18);
            this.warn = cWarn;
            this.warnSoft = withAlpha(cWarn, dark ? 0x2E : 0x1A);
            this.err = cErr;
            this.errSoft = withAlpha(cErr, dark ? 0x2B : 0x18);
            this.ripple = dark ? 0x20FFFFFF : 0x14000000;
            this.ambientGlow = cGlow;
            this.shadowTint = dark ? 0x80000000 : 0x28111827;

            this.cardRadiusDp = cRad;
            this.innerRadiusDp = iRad;
            this.pillRadiusDp = 999f;
            this.sheetRadiusDp = sRad;
            this.pagePaddingDp = padH;
            this.headerExtraTopDp = extraTop;
            this.maxContentWidthDp = device.isWideScreen ? 560 : 0;
        }
    }

    private UiKit() {}

    public static UiStyleMode resolveStyle(UiStyleMode mode, DeviceEnvDetector.DeviceProfile dev) {
        if (mode != null && mode != UiStyleMode.AUTO) {
            return mode;
        }
        if (dev == null) return UiStyleMode.APPLE_GLASS;
        switch (dev.romFamily) {
            case ORIGIN_OS:
            case FUNTOUCH_OS:
                return UiStyleMode.ORIGIN_OS;
            case HYPER_OS:
            case MIUI:
                return UiStyleMode.HYPER_OS;
            case COLOR_OS:
            case REALME_UI:
                return UiStyleMode.COLOR_OS;
            case ONE_UI:
                return UiStyleMode.ONE_UI;
            case HARMONY_OS:
            case EMUI:
            case MAGIC_OS:
                return UiStyleMode.HARMONY_MAGIC;
            case OXYGEN_OS:
            case NOTHING_OS:
                return UiStyleMode.OXYGEN_OS;
            case FLYME:
                return UiStyleMode.FLYME;
            case PIXEL_AOSP:
                return dev.supportsDynamicColor ? UiStyleMode.PIXEL_AOSP : UiStyleMode.APPLE_GLASS;
            default:
                return UiStyleMode.APPLE_GLASS;
        }
    }

    public static boolean isDark(Context ctx) {
        int mode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static Palette palette(Context ctx) {
        DeviceEnvDetector.DeviceProfile dev = DeviceEnvDetector.detect(ctx);
        UiStyleMode mode = UiStyleMode.parse(OriginBackupStore.getUiStyleMode(ctx));
        return new Palette(ctx, isDark(ctx), dev, mode);
    }

    public static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static int shiftLuminance(int color, float factor) {
        int a = Color.alpha(color);
        int r = Math.min(255, Math.round(Color.red(color) * factor));
        int g = Math.min(255, Math.round(Color.green(color) * factor));
        int b = Math.min(255, Math.round(Color.blue(color) * factor));
        return Color.argb(a, r, g, b);
    }

    private static int readDynamicAccentColor(Context ctx, boolean dark) {
        if (ctx == null || Build.VERSION.SDK_INT < 31) return 0;
        try {
            int resId = dark ? android.R.color.system_accent1_300 : android.R.color.system_accent1_600;
            return ctx.getColor(resId);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 兼容 Android 8 ~ Android 17 的全版本沉浸式边缘到边缘窗口适配 */
    public static void setupAdaptiveEdgeToEdge(Window w, Palette pal) {
        if (w == null || pal == null) return;
        try {
            w.getDecorView();
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                w.setNavigationBarContrastEnforced(false);
                w.setStatusBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                        ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
                WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(pal.dark ? 0 : mask, mask);
                }
            } else {
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (!pal.dark) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= 26) {
                        flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                }
                w.getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
    }

    /** Android 12+ (API 31+) 硬件级弹窗背景毛玻璃，低版本自动优雅跳过 */
    public static void applyWindowBlurIfSupported(Window w, Context ctx, int blurRadiusDp) {
        if (w == null || ctx == null || Build.VERSION.SDK_INT < 31) return;
        try {
            int px = dp(ctx, blurRadiusDp);
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams attrs = w.getAttributes();
            Method setBlurBehind = attrs.getClass().getMethod("setBlurBehindRadius", int.class);
            setBlurBehind.invoke(attrs, px);
            w.setAttributes(attrs);
        } catch (Throwable ignored) {}
    }

    /** 苹果风柔和弥散阴影（API 28+ 自动柔化投影色，杜绝 Android 默认黑脏阴影） */
    public static void applySoftElevation(View v, Context ctx, Palette pal, float elevDp) {
        if (v == null) return;
        v.setElevation(dp(ctx, elevDp));
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                v.setOutlineAmbientShadowColor(pal.shadowTint);
                v.setOutlineSpotShadowColor(pal.shadowTint);
            } catch (Throwable ignored) {}
        }
    }

    public static GradientDrawable roundRect(Context ctx, int fillColor, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0 && strokeColor != 0) {
            gd.setStroke(Math.max(1, dp(ctx, strokeDp)), strokeColor);
        }
        return gd;
    }

    public static GradientDrawable topRoundRect(Context ctx, int fillColor, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        float r = dp(ctx, radiusDp);
        gd.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return gd;
    }

    /** 带 Liquid Glass 微高光描边的液态玻璃卡片/悬浮胶囊背景 */
    public static Drawable glassSurface(Context ctx, Palette pal, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(pal.surfaceGlass);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(1, dp(ctx, 0.7f)), pal.dark ? 0x26FFFFFF : 0x22000000);
        return gd;
    }

    /** 苹果标准分组白卡片（浅色纯净无黑框，深色带 1px 细腻玻璃高光） */
    public static Drawable appleCard(Context ctx, Palette pal) {
        return roundRect(ctx, pal.surface, pal.cardRadiusDp,
                pal.dark ? 0x1EFFFFFF : 0x0A000000, pal.dark ? 0.65f : 0.5f);
    }

    /** 苹果风主按钮：丝滑纵向渐变 + 胶囊全圆角 + 按压涟漪 */
    public static Drawable primaryGradientPill(Context ctx, Palette pal) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{pal.accentEnd, pal.accent});
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dp(ctx, 26));
        gd.setStroke(Math.max(1, dp(ctx, 0.6f)), 0x2EFFFFFF);
        GradientDrawable mask = roundRect(ctx, 0xFFFFFFFF, 26, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(0x36FFFFFF), gd, mask);
    }

    public static RippleDrawable rippleRoundRect(Context ctx, int fillColor, int rippleColor, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable content = roundRect(ctx, fillColor, radiusDp, strokeColor, strokeDp);
        GradientDrawable mask = roundRect(ctx, 0xFFFFFFFF, radiusDp, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /** 透明背景按压高亮（专用于 Apple Inset Grouped 列表行） */
    public static RippleDrawable rippleInsetRow(Context ctx, Palette pal, float topRadDp, float botRadDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setColor(0xFFFFFFFF);
        float t = dp(ctx, topRadDp);
        float b = dp(ctx, botRadDp);
        mask.setCornerRadii(new float[]{t, t, t, t, b, b, b, b});
        return new RippleDrawable(ColorStateList.valueOf(pal.ripple), null, mask);
    }

    public static GradientDrawable circle(int fillColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(fillColor);
        return gd;
    }

    /** Apple 极细发丝分隔线 (1px ~ 0.6dp)，支持左侧图标缩进 */
    public static View makeHairline(Context ctx, Palette pal, int startMarginDp) {
        View v = new View(ctx);
        v.setBackgroundColor(pal.hairline);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.55f)));
        lp.leftMargin = dp(ctx, startMarginDp);
        v.setLayoutParams(lp);
        return v;
    }

    /** 轻量苹果触感按压回弹 */
    public static void attachPressBounce(final View v) {
        attachPressBounce(v, 0.968f);
    }

    public static void attachPressBounce(final View v, final float pressedScale) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (!view.isEnabled()) return false;
                int act = event.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    view.animate().cancel();
                    view.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(85)
                            .setInterpolator(new DecelerateInterpolator()).start();
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(260)
                            .setInterpolator(new OvershootInterpolator(1.35f))
                            .start();
                }
                return false;
            }
        });
    }

    /** 顶部极淡苹果环境氛围光晕背景 */
    public static Drawable ambientCanvasBackground(final Palette pal) {
        return new Drawable() {
            private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private int lastW = -1;
            private int lastH = -1;

            @Override
            public void draw(Canvas canvas) {
                Rect b = getBounds();
                int w = b.width();
                int h = b.height();
                if (w <= 0 || h <= 0) return;
                bgPaint.setColor(pal.bg);
                canvas.drawRect(b, bgPaint);

                if (w != lastW || h != lastH) {
                    lastW = w;
                    lastH = h;
                    float radius = Math.max(w * 0.92f, 400f);
                    glowPaint.setShader(new RadialGradient(
                            w * 0.72f, -h * 0.04f, radius,
                            new int[]{pal.ambientGlow, 0x00000000},
                            new float[]{0f, 1f},
                            Shader.TileMode.CLAMP));
                }
                canvas.drawRect(b, glowPaint);
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter colorFilter) {}
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }

    /**
     * iOS 26 风格顶部渐进雾化遮罩（Progressive Feather Scrim）：
     * - 顶部状态栏与导航栏区近乎纯色承托（彻底防止文字透底干扰时间/信号栏）；
     * - 下沿通过 8 段余弦平滑衰减至 0% 透明，杜绝生硬横切线，让卡片如薄雾般自然融入顶栏。
     */
    public static Drawable topProgressiveScrim(final Palette pal) {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private int lastH = -1;
            private int alphaFactor = 255;

            @Override
            public void draw(Canvas canvas) {
                if (alphaFactor <= 0) return;
                Rect b = getBounds();
                int h = b.height();
                if (h <= 0 || b.width() <= 0) return;
                if (h != lastH) {
                    lastH = h;
                    int base = pal.bg;
                    int[] colors = new int[]{
                            withAlpha(base, 0xFF), // 0.00 状态栏顶：100% 洁净不透底
                            withAlpha(base, 0xFD), // 0.42 状态栏底 + 标题核心：99%
                            withAlpha(base, 0xF2), // 0.56 导航按钮中部：95%
                            withAlpha(base, 0xD8), // 0.68 按钮下沿开始柔和雾化：85%
                            withAlpha(base, 0xA3), // 0.78 余弦中段：64%
                            withAlpha(base, 0x5E), // 0.87 余弦柔光：37%
                            withAlpha(base, 0x24), // 0.94 极淡微雾：14%
                            withAlpha(base, 0x00)  // 1.00 完全透明无缝衔接：0%
                    };
                    float[] stops = new float[]{
                            0.00f, 0.42f, 0.56f, 0.68f, 0.78f, 0.87f, 0.94f, 1.00f
                    };
                    paint.setShader(new LinearGradient(
                            0f, 0f, 0f, h, colors, stops, Shader.TileMode.CLAMP));
                }
                paint.setAlpha(alphaFactor);
                canvas.drawRect(b, paint);
            }

            @Override
            public void setAlpha(int alpha) {
                if (this.alphaFactor != alpha) {
                    this.alphaFactor = alpha;
                    invalidateSelf();
                }
            }

            @Override public void setColorFilter(ColorFilter colorFilter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    /** 底部悬浮液态玻璃渐隐遮罩（平滑 5 段余弦衰减） */
    public static Drawable bottomFadeScrim(Palette pal) {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        0x00000000,
                        withAlpha(pal.bg, 0x40),
                        withAlpha(pal.bg, 0xB8),
                        withAlpha(pal.bg, 0xF0),
                        withAlpha(pal.bg, 0xFC)
                });
    }

    // =========================================================================
    //  自绘苹果旗舰组件 1：iOS 18/26 物理弹簧开关 (AppleSwitchView)
    // =========================================================================
    public static final class AppleSwitchView extends View {
        public interface OnCheckedChangeListener {
            void onCheckedChanged(AppleSwitchView view, boolean isChecked);
        }

        private final Palette pal;
        private boolean checked;
        private float progress; // 0f = off, 1f = on
        private float pressStretch = 0f;
        private ValueAnimator slideAnim;
        private OnCheckedChangeListener listener;

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF thumbRect = new RectF();

        public AppleSwitchView(Context ctx, Palette pal) {
            super(ctx);
            this.pal = pal;
            setClickable(true);
            setFocusable(true);
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        public void setChecked(boolean value, boolean animate) {
            if (this.checked == value && !animate) {
                progress = value ? 1f : 0f;
                invalidate();
                return;
            }
            this.checked = value;
            if (slideAnim != null) slideAnim.cancel();
            if (!animate) {
                progress = value ? 1f : 0f;
                invalidate();
            } else {
                slideAnim = ValueAnimator.ofFloat(progress, value ? 1f : 0f);
                slideAnim.setDuration(240);
                slideAnim.setInterpolator(new PathInterpolator(0.22f, 1.15f, 0.36f, 1f));
                slideAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override
                    public void onAnimationUpdate(ValueAnimator animation) {
                        progress = (Float) animation.getAnimatedValue();
                        invalidate();
                    }
                });
                slideAnim.start();
            }
        }

        public boolean isChecked() {
            return checked;
        }

        public void setOnCheckedChangeListener(OnCheckedChangeListener l) {
            this.listener = l;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(dp(getContext(), 51), dp(getContext(), 31));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (!isEnabled()) return false;
            int act = event.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                pressStretch = 1f;
                invalidate();
                return true;
            } else if (act == MotionEvent.ACTION_UP) {
                pressStretch = 0f;
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                setChecked(!checked, true);
                if (listener != null) {
                    listener.onCheckedChanged(this, checked);
                }
                return true;
            } else if (act == MotionEvent.ACTION_CANCEL) {
                pressStretch = 0f;
                invalidate();
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;

            int offColor = pal.dark ? 0xFF39393D : 0xFFE5E5EA;
            int onColor = pal.ok;
            trackPaint.setColor(blendColor(offColor, onColor, Math.max(0f, Math.min(1f, progress))));
            trackRect.set(0, 0, w, h);
            canvas.drawRoundRect(trackRect, r, r, trackPaint);

            float pad = dp(getContext(), 2.2f);
            float baseSize = h - pad * 2f;
            float extraW = pressStretch * dp(getContext(), 4.5f);
            float thumbW = baseSize + extraW;
            float travel = w - pad * 2f - thumbW;
            float left = pad + travel * Math.max(0f, Math.min(1f, progress));
            thumbRect.set(left, pad, left + thumbW, pad + baseSize);

            // 精致白球柔光投影
            shadowPaint.setColor(0x00000000);
            shadowPaint.setShadowLayer(dp(getContext(), 3.2f), 0f, dp(getContext(), 1.4f), 0x36000000);
            canvas.drawRoundRect(thumbRect, baseSize * 0.5f, baseSize * 0.5f, shadowPaint);

            thumbPaint.setColor(0xFFFFFFFF);
            canvas.drawRoundRect(thumbRect, baseSize * 0.5f, baseSize * 0.5f, thumbPaint);
        }

        private static int blendColor(int c1, int c2, float t) {
            int a = Math.round(Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * t);
            int r = Math.round(Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t);
            int g = Math.round(Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t);
            int b = Math.round(Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t);
            return Color.argb(a, r, g, b);
        }
    }

    // =========================================================================
    //  自绘苹果旗舰组件 2：Apple Health 风格环形隐蔽度仪表盘 (StealthRingView)
    // =========================================================================
    public static final class StealthRingView extends View {
        private final Palette pal;
        private float targetFraction = 0f;
        private float animFraction = 0f;
        private int ringColor;
        private int ringEndColor;
        private String centerTitle = "0/6";
        private String centerSub = "隐蔽度";
        private ValueAnimator animator;

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcRect = new RectF();

        public StealthRingView(Context ctx, Palette pal) {
            super(ctx);
            this.pal = pal;
            this.ringColor = pal.ok;
            this.ringEndColor = pal.ok;

            float stroke = dp(ctx, 6.2f);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setStrokeCap(Paint.Cap.ROUND);
            trackPaint.setColor(pal.dark ? 0xFF2C2C2E : 0xFFEAEAF0);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);

            titlePaint.setColor(pal.textPrimary);
            titlePaint.setTextAlign(Paint.Align.CENTER);
            titlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            titlePaint.setTextSize(dp(ctx, 16.5f));

            subPaint.setColor(pal.textHint);
            subPaint.setTextAlign(Paint.Align.CENTER);
            subPaint.setTextSize(dp(ctx, 9.5f));
        }

        public void setScore(int score, int maxScore) {
            float frac = maxScore > 0 ? Math.max(0.04f, Math.min(1f, (float) score / maxScore)) : 0f;
            this.centerTitle = score + "/" + maxScore;
            if (score >= maxScore) {
                ringColor = pal.ok;
                ringEndColor = pal.dark ? 0xFF5EE888 : 0xFF20B552;
                centerSub = "纯净";
            } else if (score >= 4) {
                ringColor = pal.warn;
                ringEndColor = 0xFFFFB84D;
                centerSub = "部分";
            } else {
                ringColor = pal.err;
                ringEndColor = 0xFFFF6961;
                centerSub = "暴露";
            }
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(animFraction, frac);
            animator.setDuration(580);
            animator.setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f));
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    animFraction = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
            this.targetFraction = frac;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int size = dp(getContext(), 68);
            setMeasuredDimension(size, size);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float pad = dp(getContext(), 5.5f);
            arcRect.set(pad, pad, w - pad, h - pad);

            canvas.drawArc(arcRect, 0, 360, false, trackPaint);

            arcPaint.setShader(new LinearGradient(0, 0, w, h, ringColor, ringEndColor, Shader.TileMode.CLAMP));
            float sweep = 360f * animFraction;
            canvas.drawArc(arcRect, -90f, sweep, false, arcPaint);

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            canvas.drawText(centerTitle, cx, cy + dp(getContext(), 2.5f), titlePaint);
            canvas.drawText(centerSub, cx, cy + dp(getContext(), 14.5f), subPaint);
        }
    }

    // =========================================================================
    //  自绘苹果旗舰组件 3：iOS 26 液态玻璃可拖动滑块分段控制器 (SegmentedControlView)
    //  - 滑块直接在背景 Canvas 绘制，物理上永不遮挡文字（彻底根除 Elevation Z-Order Bug）
    //  - 支持点击平滑切换 + 手指按住跟手拖动 + 速度感知轻甩切换 + 中点触感震动反馈
    // =========================================================================
    public static final class SegmentedControlView extends FrameLayout {
        public interface OnSegmentSelected {
            void onSelected(int index);
        }

        private final Palette pal;
        private final LinearLayout row;
        private final java.util.List<TextView> titleViews = new java.util.ArrayList<>();
        private final java.util.List<TextView> subViews = new java.util.ArrayList<>();

        private int selectedIndex = 0;
        private int count = 0;
        private float thumbPos = 0f;       // 连续浮点位置 [0, count - 1]
        private float pressScale = 1f;     // 按住拖动时微微放大（Liquid Glass 阻尼质感）
        private boolean isDragging = false;
        private boolean dragMoved = false;
        private float downX = 0f;
        private float downY = 0f;
        private float dragStartThumbPos = 0f;
        private float lastTouchX = 0f;
        private long lastTouchTime = 0L;
        private float velocityPxPerSec = 0f;
        private int lastHapticSlot = 0;
        private final int touchSlop;
        private ValueAnimator snapAnim;
        private ValueAnimator scaleAnim;
        private OnSegmentSelected listener;

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF thumbRect = new RectF();

        public SegmentedControlView(Context ctx, Palette pal) {
            super(ctx);
            this.pal = pal;
            this.touchSlop = android.view.ViewConfiguration.get(ctx).getScaledTouchSlop();
            int pad = dp(ctx, 4.5f);
            setPadding(pad, pad, pad, pad);
            setWillNotDraw(false);
            setLayerType(LAYER_TYPE_SOFTWARE, null); // 保障柔和阴影在全版本 Android 细腻呈现

            trackPaint.setStyle(Paint.Style.FILL);
            trackPaint.setColor(pal.dark ? 0xFF1A1A20 : 0x110E172A);

            trackRimPaint.setStyle(Paint.Style.STROKE);
            trackRimPaint.setStrokeWidth(Math.max(1f, dp(ctx, 0.6f)));
            trackRimPaint.setColor(pal.dark ? 0x16FFFFFF : 0x0A000000);

            thumbPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(pal.dark ? 0xFF34343C : 0xFFFFFFFF);

            thumbShadowPaint.setStyle(Paint.Style.FILL);
            thumbShadowPaint.setColor(0x00000000);
            thumbShadowPaint.setShadowLayer(
                    dp(ctx, pal.dark ? 4.5f : 6.5f),
                    0f,
                    dp(ctx, 2.0f),
                    pal.dark ? 0x58000000 : 0x20000000);

            thumbRimPaint.setStyle(Paint.Style.STROKE);
            thumbRimPaint.setStrokeWidth(Math.max(1f, dp(ctx, 0.7f)));
            thumbRimPaint.setColor(pal.dark ? 0x2CFFFFFF : 0x99FFFFFF);

            row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        public void setSegments(String[] titles, String[] subtitles, int[] dotColors, int activeIdx, final OnSegmentSelected cb) {
            this.listener = cb;
            row.removeAllViews();
            titleViews.clear();
            subViews.clear();
            count = titles.length;
            selectedIndex = Math.max(0, Math.min(activeIdx, Math.max(0, count - 1)));
            thumbPos = selectedIndex;
            lastHapticSlot = selectedIndex;

            for (int i = 0; i < count; i++) {
                LinearLayout cell = new LinearLayout(getContext());
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(getContext(), 16), dp(getContext(), 10.5f), dp(getContext(), 16), dp(getContext(), 10.5f));

                LinearLayout top = new LinearLayout(getContext());
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER);

                View dot = new View(getContext());
                dot.setBackground(circle(dotColors[i]));
                LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(getContext(), 7), dp(getContext(), 7));
                dLp.rightMargin = dp(getContext(), 6);
                top.addView(dot, dLp);

                TextView tTv = new TextView(getContext());
                tTv.setText(titles[i]);
                tTv.setTextSize(14f);
                tTv.setSingleLine(true);
                tTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                top.addView(tTv);
                cell.addView(top);

                TextView sTv = new TextView(getContext());
                sTv.setText(subtitles[i]);
                sTv.setTextSize(11.2f);
                sTv.setSingleLine(true);
                sTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = dp(getContext(), 2f);
                cell.addView(sTv, sLp);

                titleViews.add(tTv);
                subViews.add(sTv);

                row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            updateLabelStyles();
            invalidate();
        }

        private void updateLabelStyles() {
            int nearest = Math.max(0, Math.min(count - 1, Math.round(thumbPos)));
            for (int i = 0; i < titleViews.size(); i++) {
                float dist = Math.min(1f, Math.abs(thumbPos - i));
                float focus = 1f - dist; // 1 = 选中态, 0 = 未选中态
                TextView t = titleViews.get(i);
                TextView s = subViews.get(i);
                t.setTextColor(blendArgb(pal.textSecondary, pal.textPrimary, focus));
                t.setTypeface(boldTypeface(i == nearest ? 650 : 450));
                s.setTextColor(blendArgb(pal.textHint, pal.textSecondary, focus));
            }
        }

        private static int blendArgb(int c1, int c2, float t) {
            float f = Math.max(0f, Math.min(1f, t));
            int a = Math.round(Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * f);
            int r = Math.round(Color.red(c1) + (Color.red(c2) - Color.red(c1)) * f);
            int g = Math.round(Color.green(c1) + (Color.green(c2) - Color.green(c1)) * f);
            int b = Math.round(Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * f);
            return Color.argb(a, r, g, b);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            // 1. 全胶囊温润底轨（Apple Concentric Capsule：r = h / 2）
            float rimInset = Math.max(0.5f, trackRimPaint.getStrokeWidth() * 0.5f);
            float trackR = h * 0.5f;
            trackRect.set(rimInset, rimInset, w - rimInset, h - rimInset);
            canvas.drawRoundRect(trackRect, trackR, trackR, trackPaint);
            canvas.drawRoundRect(trackRect, trackR, trackR, trackRimPaint);

            // 2. 同心全圆润胶囊滑块（严格绘制在文字下方，绝不遮挡文字！）
            if (count > 0) {
                float padL = getPaddingLeft();
                float padT = getPaddingTop();
                float padR = getPaddingRight();
                float padB = getPaddingBottom();
                float innerW = w - padL - padR;
                float innerH = h - padT - padB;
                float segW = innerW / count;

                float clampedPos = thumbPos;
                // 边缘轻微橡皮筋过冲阻尼
                if (clampedPos < 0f) {
                    clampedPos = clampedPos * 0.22f;
                } else if (clampedPos > count - 1) {
                    clampedPos = (count - 1) + (clampedPos - (count - 1)) * 0.22f;
                }

                float baseLeft = padL + clampedPos * segW;
                float cx = baseLeft + segW * 0.5f;
                float cy = padT + innerH * 0.5f;
                float halfW = (segW * 0.5f) * pressScale;
                float halfH = (innerH * 0.5f) * (1f + (pressScale - 1f) * 0.55f);
                thumbRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH);

                // 同心饱满全胶囊圆角：r = thumbHeight / 2，彻底圆润饱满！
                float thumbR = thumbRect.height() * 0.5f;
                thumbPaint.setShader(new LinearGradient(
                        0f, thumbRect.top, 0f, thumbRect.bottom,
                        pal.dark ? 0xFF3A3A44 : 0xFFFFFFFF,
                        pal.dark ? 0xFF2D2D35 : 0xFFF8FAFE,
                        Shader.TileMode.CLAMP));
                canvas.drawRoundRect(thumbRect, thumbR, thumbR, thumbShadowPaint);
                canvas.drawRoundRect(thumbRect, thumbR, thumbR, thumbPaint);
                canvas.drawRoundRect(thumbRect, thumbR, thumbR, thumbRimPaint);
            }
            super.onDraw(canvas);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            return true; // 统一由分段控制器接管点击与横向拖动手势
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (count <= 1) return false;
            float innerW = getWidth() - getPaddingLeft() - getPaddingRight();
            if (innerW <= 0) return false;
            float segW = innerW / count;

            int act = ev.getActionMasked();
            switch (act) {
                case MotionEvent.ACTION_DOWN:
                    if (snapAnim != null && snapAnim.isRunning()) snapAnim.cancel();
                    downX = ev.getX();
                    downY = ev.getY();
                    lastTouchX = downX;
                    lastTouchTime = ev.getEventTime();
                    velocityPxPerSec = 0f;
                    isDragging = false;
                    dragMoved = false;
                    dragStartThumbPos = thumbPos;

                    // 手指按在当前滑块上时给予液态玻璃微抬升反馈，同时不阻断纵向滚动
                    int touchedIdx = Math.max(0, Math.min(count - 1, (int) ((downX - getPaddingLeft()) / segW)));
                    if (touchedIdx == selectedIndex) {
                        animatePressScale(1.028f);
                    }
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;

                    if (!isDragging) {
                        if (Math.abs(dx) > touchSlop * 0.55f && Math.abs(dx) >= Math.abs(dy) * 0.7f) {
                            isDragging = true;
                            dragMoved = true;
                            animatePressScale(1.032f);
                            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        } else if (Math.abs(dy) > touchSlop && Math.abs(dy) > Math.abs(dx)) {
                            // 纵向滚动优先交还 ScrollView，避免卡顿
                            animatePressScale(1f);
                            return false;
                        }
                    }

                    if (isDragging) {
                        if (Math.abs(dx) > dp(getContext(), 4)) {
                            dragMoved = true;
                        }
                        long now = ev.getEventTime();
                        long dt = now - lastTouchTime;
                        if (dt > 0) {
                            velocityPxPerSec = (ev.getX() - lastTouchX) * 1000f / dt;
                        }
                        lastTouchX = ev.getX();
                        lastTouchTime = now;

                        float rawPos = dragStartThumbPos + dx / segW;
                        thumbPos = Math.max(-0.35f, Math.min((count - 1) + 0.35f, rawPos));

                        // 滑过槽位中点时给一次清脆触感震动反馈
                        int crossed = Math.max(0, Math.min(count - 1, Math.round(thumbPos)));
                        if (crossed != lastHapticSlot) {
                            lastHapticSlot = crossed;
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                        updateLabelStyles();
                        invalidate();
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    animatePressScale(1f);

                    int target;
                    if (!dragMoved) {
                        // 纯点击：直接切到点击的 SIM 槽
                        target = Math.max(0, Math.min(count - 1, (int) ((ev.getX() - getPaddingLeft()) / segW)));
                    } else {
                        // 拖动释放：结合松手速度预测目标槽（轻甩即可切卡）
                        float projected = thumbPos + (velocityPxPerSec / Math.max(1f, segW)) * 0.14f;
                        target = Math.max(0, Math.min(count - 1, Math.round(projected)));
                    }

                    boolean changed = (target != selectedIndex);
                    selectedIndex = target;
                    lastHapticSlot = target;
                    if (changed) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    }
                    animateThumbTo(target);
                    if (changed && listener != null) {
                        listener.onSelected(target);
                    }
                    isDragging = false;
                    dragMoved = false;
                    return true;

                case MotionEvent.ACTION_CANCEL:
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    animatePressScale(1f);
                    animateThumbTo(selectedIndex);
                    isDragging = false;
                    dragMoved = false;
                    return true;
            }
            return super.onTouchEvent(ev);
        }

        private void animateThumbTo(final int target) {
            if (snapAnim != null) snapAnim.cancel();
            snapAnim = ValueAnimator.ofFloat(thumbPos, (float) target);
            snapAnim.setDuration(280);
            snapAnim.setInterpolator(new PathInterpolator(0.22f, 1.14f, 0.36f, 1f));
            snapAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    thumbPos = (Float) animation.getAnimatedValue();
                    updateLabelStyles();
                    invalidate();
                }
            });
            snapAnim.start();
        }

        private void animatePressScale(float targetScale) {
            if (scaleAnim != null) scaleAnim.cancel();
            scaleAnim = ValueAnimator.ofFloat(pressScale, targetScale);
            scaleAnim.setDuration(150);
            scaleAnim.setInterpolator(new DecelerateInterpolator());
            scaleAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    pressScale = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            scaleAnim.start();
        }
    }

    /** API 28+ 精准字重（还原 Apple SF Pro 600/700/800 字重层次），旧版本自动回退 */
    public static Typeface boldTypeface(int weight) {
        if (Build.VERSION.SDK_INT >= 28) {
            return Typeface.create(Typeface.SANS_SERIF, weight, false);
        }
        return weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }
}
