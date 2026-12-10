package com.github.nrfr.pro.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.github.nrfr.pro.core.DeviceEnvDetector;
import com.github.nrfr.pro.core.OriginBackupStore;
import java.util.Locale;

/**
 * 苹果风「设备识别与系统界面适配」抽屉：
 * 1) 完整展示自动识别到的设备硬件、ROM 系统名称与 Android 版本 (API 26–37+)；
 * 2) 透明列出当前 Android 版本已启用的视觉适配能力矩阵；
 * 3) 支持在「自动按系统适配」与「Apple Liquid Glass / 各品牌系统专属风格」间实时热切换。
 */
public final class DeviceAdaptSheet {

    private DeviceAdaptSheet() {}

    public static void show(final Context context, final Runnable onStyleChanged) {
        final UiKit.Palette pal = UiKit.palette(context);
        final DeviceEnvDetector.DeviceProfile dev = pal.device;

        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final FrameLayout root = new FrameLayout(context);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x5A000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        final int sheetH = (int) (screenH * 0.84f);

        final LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(UiKit.topRoundRect(context, pal.sheetBg, pal.sheetRadiusDp));
        UiKit.applySoftElevation(sheet, context, pal, 20f);
        root.addView(sheet, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, sheetH, Gravity.BOTTOM));

        final boolean[] closing = {false};
        final Runnable dismiss = new Runnable() {
            @Override
            public void run() {
                if (closing[0]) return;
                closing[0] = true;
                scrim.animate().alpha(0f).setDuration(180).start();
                sheet.animate().translationY(sheetH + UiKit.dp(context, 40)).setDuration(240)
                        .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                        .setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                try { dialog.dismiss(); } catch (Throwable ignored) {}
                            }
                        }).start();
            }
        };
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dismiss.run(); }
        });

        // 顶部抓手与标题区
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        header.setPadding(UiKit.dp(context, 20), UiKit.dp(context, 10), UiKit.dp(context, 20), UiKit.dp(context, 10));

        View handle = new View(context);
        handle.setBackground(UiKit.roundRect(context, pal.hairline, 3, 0, 0));
        header.addView(handle, new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 4.5f)));

        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = UiKit.dp(context, 14);
        header.addView(titleRow, trLp);

        TextView titleTv = new TextView(context);
        titleTv.setText("设备识别与界面适配");
        titleTv.setTextSize(20f);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setTextColor(pal.textPrimary);
        titleRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout closeBtn = makeCircleClose(context, pal);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dismiss.run(); }
        });
        titleRow.addView(closeBtn);
        sheet.addView(header);

        // 下拉手势关闭
        header.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    downY = ev.getRawY();
                    return true;
                } else if (act == MotionEvent.ACTION_MOVE) {
                    float dy = ev.getRawY() - downY;
                    if (dy > 0) {
                        sheet.setTranslationY(dy);
                        scrim.setAlpha(Math.max(0f, 1f - dy / (sheetH * 0.9f)));
                    }
                    return true;
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    float dy = ev.getRawY() - downY;
                    if (dy > UiKit.dp(context, 110)) {
                        dismiss.run();
                    } else {
                        sheet.animate().translationY(0f).setDuration(260)
                                .setInterpolator(new OvershootInterpolator(0.9f)).start();
                        scrim.animate().alpha(1f).setDuration(180).start();
                    }
                    return true;
                }
                return false;
            }
        });

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(UiKit.dp(context, 18), UiKit.dp(context, 4), UiKit.dp(context, 18), UiKit.dp(context, 28));
        sv.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. 本机系统识别总览卡片
        body.addView(makeSectionLabel(context, pal, "自动识别到的设备信息", 4));

        LinearLayout infoCard = new LinearLayout(context);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackground(UiKit.appleCard(context, pal));

        addSpecRow(context, pal, infoCard, "系统名称", dev.osDisplayName + " (" + dev.romFamily.styleTag + ")", pal.accentText, true);
        infoCard.addView(UiKit.makeHairline(context, pal, 16));
        addSpecRow(context, pal, infoCard, "Android 版本", dev.getAndroidLabel(), pal.textPrimary, false);
        infoCard.addView(UiKit.makeHairline(context, pal, 16));
        addSpecRow(context, pal, infoCard, "设备型号", dev.marketModel + " (" + dev.manufacturer + ")", pal.textPrimary, false);
        infoCard.addView(UiKit.makeHairline(context, pal, 16));
        String screenStr = dev.screenWidthPx + "×" + dev.screenHeightPx + " · "
                + Math.round(dev.refreshRateHz) + "Hz · sw" + dev.smallestWidthDp + "dp";
        addSpecRow(context, pal, infoCard, "显示与架构", screenStr + " · " + dev.cpuAbi, pal.textSecondary, false);
        infoCard.addView(UiKit.makeHairline(context, pal, 16));
        addSpecRow(context, pal, infoCard, "当前生效界面", pal.activeStyleName, pal.ok, true);
        body.addView(infoCard);

        // 版本适配能力说明脚标
        TextView tierFooter = new TextView(context);
        tierFooter.setText(dev.getAndroidTierDesc());
        tierFooter.setTextSize(12f);
        tierFooter.setTextColor(pal.textHint);
        tierFooter.setLineSpacing(UiKit.dp(context, 2), 1f);
        tierFooter.setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 4));
        body.addView(tierFooter);

        // 2. Android 版本适配能力标签组
        LinearLayout capsRow1 = new LinearLayout(context);
        capsRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams cr1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cr1Lp.topMargin = UiKit.dp(context, 6);
        capsRow1.addView(makeCapChip(context, pal, "沉浸全屏", true), weightLp(context, true));
        capsRow1.addView(makeCapChip(context, pal, "窗口毛玻璃", dev.supportsWindowBlur), weightLp(context, true));
        capsRow1.addView(makeCapChip(context, pal, "动态取色", dev.supportsDynamicColor), weightLp(context, false));
        body.addView(capsRow1, cr1Lp);

        LinearLayout capsRow2 = new LinearLayout(context);
        capsRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams cr2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cr2Lp.topMargin = UiKit.dp(context, 6);
        capsRow2.addView(makeCapChip(context, pal, "挖孔安全区", dev.supportsDisplayCutout), weightLp(context, true));
        capsRow2.addView(makeCapChip(context, pal, "圆角同心", dev.supportsRoundedCorners), weightLp(context, true));
        capsRow2.addView(makeCapChip(context, pal, Math.round(dev.refreshRateHz) + "Hz 动效", dev.refreshRateHz >= 89f), weightLp(context, false));
        body.addView(capsRow2, cr2Lp);

        // 3. 系统界面风格适配器（默认 AUTO，也可随时切换体验其它系统风格或纯 Apple Liquid Glass）
        body.addView(makeSectionLabel(context, pal, "系统视觉适配方案（点击实时切换）", 18));

        LinearLayout styleCard = new LinearLayout(context);
        styleCard.setOrientation(LinearLayout.VERTICAL);
        styleCard.setBackground(UiKit.appleCard(context, pal));

        UiKit.UiStyleMode[] modes = UiKit.UiStyleMode.values();
        for (int i = 0; i < modes.length; i++) {
            final UiKit.UiStyleMode mode = modes[i];
            if (i > 0) {
                styleCard.addView(UiKit.makeHairline(context, pal, 52));
            }
            boolean isSelected = (mode == pal.selectedMode);
            UiKit.Palette previewPal = new UiKit.Palette(context, pal.dark, dev, mode);

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(context, 54));
            row.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 11), UiKit.dp(context, 16), UiKit.dp(context, 11));
            float topR = (i == 0) ? pal.cardRadiusDp : 0f;
            float botR = (i == modes.length - 1) ? pal.cardRadiusDp : 0f;
            row.setBackground(UiKit.rippleInsetRow(context, pal, topR, botR));

            // 左侧双色主题色点
            View swatch = new View(context);
            swatch.setBackground(UiKit.roundRect(context, previewPal.accent, 11,
                    pal.dark ? 0x33FFFFFF : 0x1A000000, 1f));
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(UiKit.dp(context, 22), UiKit.dp(context, 22));
            swLp.rightMargin = UiKit.dp(context, 14);
            row.addView(swatch, swLp);

            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView nameTv = new TextView(context);
            String title = mode == UiKit.UiStyleMode.AUTO
                    ? ("自动适配 · " + dev.osDisplayName + "（推荐）")
                    : mode.title;
            nameTv.setText(title);
            nameTv.setTextSize(15f);
            nameTv.setTypeface(Typeface.create("sans-serif-medium", isSelected ? Typeface.BOLD : Typeface.NORMAL));
            nameTv.setTextColor(isSelected ? pal.accentText : pal.textPrimary);
            texts.addView(nameTv);

            TextView subTv = new TextView(context);
            String sub = mode == UiKit.UiStyleMode.AUTO
                    ? ("识别到 " + dev.osDisplayName + "，自动融合 Apple 质感与本机圆角/色板")
                    : mode.desc;
            subTv.setText(sub);
            subTv.setTextSize(12f);
            subTv.setTextColor(pal.textSecondary);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = UiKit.dp(context, 1.5f);
            texts.addView(subTv, sLp);

            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (isSelected) {
                ImageView checkIv = new ImageView(context);
                checkIv.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.CHECK, pal.accent, 19, 2.2f));
                row.addView(checkIv, new LinearLayout.LayoutParams(UiKit.dp(context, 22), UiKit.dp(context, 22)));
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    OriginBackupStore.setUiStyleMode(context, mode.name());
                    dismiss.run();
                    if (onStyleChanged != null) {
                        v.postDelayed(onStyleChanged, 180);
                    }
                }
            });

            styleCard.addView(row);
        }
        body.addView(styleCard);

        sheet.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, context, 24);
        }
        dialog.show();

        sheet.setTranslationY(sheetH);
        scrim.animate().alpha(1f).setDuration(220).start();
        sheet.animate().translationY(0f).setDuration(340)
                .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
    }

    private static TextView makeSectionLabel(Context ctx, UiKit.Palette pal, String text, int topMarginDp) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(pal.textHint);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, topMarginDp);
        lp.bottomMargin = UiKit.dp(ctx, 8);
        lp.leftMargin = UiKit.dp(ctx, 10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static void addSpecRow(Context ctx, UiKit.Palette pal, LinearLayout card,
                                   String key, String value, int valueColor, boolean boldVal) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 12.5f), UiKit.dp(ctx, 16), UiKit.dp(ctx, 12.5f));

        TextView kTv = new TextView(ctx);
        kTv.setText(key);
        kTv.setTextSize(14f);
        kTv.setTextColor(pal.textSecondary);
        row.addView(kTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView vTv = new TextView(ctx);
        vTv.setText(value);
        vTv.setTextSize(14f);
        vTv.setGravity(Gravity.END);
        vTv.setTypeface(boldVal ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.DEFAULT);
        vTv.setTextColor(valueColor);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vLp.leftMargin = UiKit.dp(ctx, 12);
        row.addView(vTv, vLp);

        card.addView(row);
    }

    private static TextView makeCapChip(Context ctx, UiKit.Palette pal, String label, boolean enabled) {
        TextView tv = new TextView(ctx);
        tv.setText((enabled ? "● " : "○ ") + label);
        tv.setTextSize(11.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(enabled ? pal.ok : pal.textHint);
        tv.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 7), UiKit.dp(ctx, 8), UiKit.dp(ctx, 7));
        tv.setBackground(UiKit.roundRect(ctx, enabled ? pal.okSoft : pal.surface, 12, 0, 0));
        return tv;
    }

    private static LinearLayout.LayoutParams weightLp(Context ctx, boolean rightGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (rightGap) lp.rightMargin = UiKit.dp(ctx, 6);
        return lp;
    }

    private static FrameLayout makeCircleClose(Context ctx, UiKit.Palette pal) {
        int sz = UiKit.dp(ctx, 32);
        FrameLayout box = new FrameLayout(ctx);
        box.setBackground(UiKit.rippleRoundRect(ctx, pal.surfaceAlt, pal.ripple, 16, 0, 0));
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(AppleIcons.make(ctx, AppleIcons.Kind.CLOSE, pal.textSecondary, 15, 2.0f));
        box.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        box.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        UiKit.attachPressBounce(box, 0.92f);
        return box;
    }
}
