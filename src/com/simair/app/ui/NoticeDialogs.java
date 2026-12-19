package com.simair.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.simair.app.core.AppMeta;

/**
 * Apple HIG 风格场景化提示弹窗合集：
 * 1) 网络显示名无法更改弹窗（明确给出解决方法 + 有无对应影响）；
 * 2) 中国广电用户启用深度覆写时的 5G 降级为 4G 提醒弹窗；
 * 3) 未检测到 Shizuku 权限时的 Shevery 仓库引导弹窗。
 */
public final class NoticeDialogs {

    private NoticeDialogs() {}

    /**
     * 当更改/应用掩埋后，网络显示名 (getNetworkOperatorName) 未能成功变更时弹出。
     */
    public static void showNetworkNameUnchangedDialog(
            final Context context,
            String currentNetName,
            String targetCarrier,
            boolean deepModeEnabled,
            String brandOverrideErr,
            final Runnable onEnableDeepAndRetry
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = createScrim(context, pal);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = createCard(context, pal);

        // 顶部图标与标题
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = AppleIcons.squircleBadge(context, pal.warn, AppleIcons.Kind.WARN_TRIANGLE, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        bLp.rightMargin = UiKit.dp(context, 12);
        header.addView(badge, bLp);

        LinearLayout hTexts = new LinearLayout(context);
        hTexts.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText("网络显示名未能更改");
        titleTv.setTextSize(18.5f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        hTexts.addView(titleTv);

        String curShow = (currentNetName == null || currentNetName.trim().isEmpty()) ? "原运营商" : currentNetName.trim();
        String tgtShow = (targetCarrier == null || targetCarrier.trim().isEmpty()) ? "目标运营商" : targetCarrier.trim();
        TextView subTv = new TextView(context);
        subTv.setText("当前仍显示「" + curShow + "」 · 目标「" + tgtShow + "」");
        subTv.setTextSize(12f);
        subTv.setTextColor(pal.warn);
        subTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(context, 2.5f);
        hTexts.addView(subTv, sLp);

        header.addView(hTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        // 原因简述
        TextView reasonTv = new TextView(context);
        String reason = "部分定制系统（HyperOS / ColorOS / OriginOS / HarmonyOS 等）或基带驱动会直接展示物理蜂窝基站下发的 PLMN/NITZ 名称，绕过 CarrierConfig 或拒绝品牌层覆写。";
        if (brandOverrideErr != null && !brandOverrideErr.trim().isEmpty()) {
            reason += "\n系统反馈：" + brandOverrideErr.trim();
        }
        reasonTv.setText(reason);
        reasonTv.setTextSize(12.2f);
        reasonTv.setLineSpacing(UiKit.dp(context, 2.5f), 1f);
        reasonTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = UiKit.dp(context, 12);
        card.addView(reasonTv, rLp);

        // 中部可滚动内容区（模块 1：解决方法 + 模块 2：有没有对应的影响）
        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        // 区块 1：解决方法
        LinearLayout fixBox = createSectionBox(context, pal, pal.surfaceAlt, 0);
        fixBox.addView(makeBlockHeader(context, pal, "解决方法", pal.accentText, pal.accentSoft, "可依次尝试"));
        addNumberedPoint(context, pal, fixBox, "1", "开关飞行模式 3～5 秒",
                "强制基带与系统运营商显示解析器重新加载，部分机型恢复信号后即可同步为目标名称。", pal.accentText, pal.accentSoft);
        addNumberedPoint(context, pal, fixBox, "2", "启用「深度无痕模式」并重新应用",
                "同步覆写 SIM 底层 MCC/MNC 与 CarrierId，部分系统仅在底层编码一致时才放行显示名覆写。", pal.accentText, pal.accentSoft);
        addNumberedPoint(context, pal, fixBox, "3", "开启「飞行模式 + Wi-Fi」彻底清零",
                "断开物理蜂窝塔广播，网络显示名与基站国家码将瞬间清空，达到最高隐蔽度。", pal.accentText, pal.accentSoft);
        addNumberedPoint(context, pal, fixBox, "4", "已 Root 设备切换「原生 Root 模式」",
                "UID 0 直连比 Shizuku 拥有更高的 Telephony 接口权限，部分机型在 Root 下可成功写入品牌层。", pal.accentText, pal.accentSoft);
        content.addView(fixBox);

        // 区块 2：有没有对应的影响
        LinearLayout impactBox = createSectionBox(context, pal,
                UiKit.withAlpha(pal.ok, pal.dark ? 0x1A : 0x10),
                UiKit.withAlpha(pal.ok, pal.dark ? 0x45 : 0x2A));
        LinearLayout.LayoutParams impLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        impLp.topMargin = UiKit.dp(context, 10);
        impactBox.addView(makeBlockHeader(context, pal, "有没有对应的影响？", pal.ok, pal.okSoft, "核心功能不受影响"));

        addBulletPoint(context, pal, impactBox, pal.ok, "对绝大多数应用（95%+）无实质影响",
                "TikTok、ChatGPT、Gemini、Claude、Play 商店等海外应用判定地区时，主要读取「SIM 国家码」「MCC/MNC」「SIM 运营商名」与「Carrier ID」。只要雷达卡片上这些核心项已变绿，即可正常使用。");
        addBulletPoint(context, pal, impactBox, pal.warn, "仅存在以下轻微情况",
                "手机状态栏 / 锁屏界面可能仍显示原运营商名称；极少数会额外校验网络显示名（getNetworkOperatorName）的严格风控应用，建议配合「飞行模式 + Wi-Fi」使用即可完全规避。");
        content.addView(impactBox, impLp);

        sv.addView(content);
        final int maxScrollH = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.46f);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.topMargin = UiKit.dp(context, 12);
        svLp.bottomMargin = UiKit.dp(context, 14);
        card.addView(sv, svLp);
        clampScrollHeight(sv, maxScrollH);

        // 底部按钮行
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        if (!deepModeEnabled && onEnableDeepAndRetry != null) {
            TextView retryBtn = makeActionButton(context, pal, "开启深度并重试", pal.accentText,
                    UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 16, 0, 0));
            retryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    safeDismiss(dialog);
                    onEnableDeepAndRetry.run();
                }
            });
            LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rtLp.rightMargin = UiKit.dp(context, 10);
            btnRow.addView(retryBtn, rtLp);
        }

        TextView okBtn = makeActionButton(context, pal, "我知道了", 0xFFFFFFFF,
                UiKit.primaryGradientPill(context, pal));
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
            }
        });
        btnRow.addView(okBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(btnRow);

        presentCenteredDialog(context, dialog, root, scrim, card, 386);
    }

    /**
     * 中国广电用户启用「深度无痕模式」或以深度模式应用时的 5G 降级为 4G 提醒弹窗。
     */
    public static void showBroadnet5gWarningDialog(
            final Context context,
            boolean fromApply,
            final Runnable onUseCompatMode,
            final Runnable onConfirmDeep
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = createScrim(context, pal);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = createCard(context, pal);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = AppleIcons.squircleBadge(context, pal.warn, AppleIcons.Kind.SIGNAL, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        bLp.rightMargin = UiKit.dp(context, 12);
        header.addView(badge, bLp);

        LinearLayout hTexts = new LinearLayout(context);
        hTexts.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText("广电卡深度覆写提醒");
        titleTv.setTextSize(18.5f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        hTexts.addView(titleTv);

        TextView pill = new TextView(context);
        pill.setText("中国广电 (46015) · 5G 将降级为 4G");
        pill.setTextSize(11.5f);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        pill.setTextColor(pal.warn);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = UiKit.dp(context, 2.5f);
        hTexts.addView(pill, pLp);

        header.addView(hTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        // 核心警示框
        LinearLayout warnBox = createSectionBox(context, pal,
                UiKit.withAlpha(pal.warn, pal.dark ? 0x22 : 0x14),
                UiKit.withAlpha(pal.warn, pal.dark ? 0x55 : 0x36));
        LinearLayout.LayoutParams wbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wbLp.topMargin = UiKit.dp(context, 14);

        TextView warnText = new TextView(context);
        warnText.setText("检测到当前为中国广电 SIM 卡。启用「深度无痕模式」同步覆写底层 MCC/MNC 与 CarrierId 后，中国广电的 5G 网络将会降级为 4G。");
        warnText.setTextSize(13.2f);
        warnText.setLineSpacing(UiKit.dp(context, 3), 1f);
        warnText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        warnText.setTextColor(pal.textPrimary);
        warnBox.addView(warnText);
        card.addView(warnBox, wbLp);

        // 补充说明与恢复方案
        LinearLayout detailBox = createSectionBox(context, pal, pal.surfaceAlt, 0);
        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbLp.topMargin = UiKit.dp(context, 10);
        dbLp.bottomMargin = UiKit.dp(context, 16);

        addBulletPoint(context, pal, detailBox, pal.ok, "通话与 4G 流量正常",
                "仅 5G 降为 4G，日常语音通话、短信与 4G 移动数据不受影响。");
        addBulletPoint(context, pal, detailBox, pal.accentText, "如何保留或恢复广电 5G",
                "若希望保持广电 5G，可改用「兼容模式」（关闭深度覆写，保留原 MCC/MNC）；使用深度模式后，点击底部「还原」即可恢复 5G。");
        card.addView(detailBox, dbLp);

        // 底部双按钮
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView compatBtn = makeActionButton(context, pal,
                fromApply ? "改用兼容模式" : "保持兼容模式",
                pal.accentText,
                UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 16, 0, 0));
        final boolean[] decided = {false};
        compatBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                decided[0] = true;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onUseCompatMode != null) onUseCompatMode.run();
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.rightMargin = UiKit.dp(context, 10);
        btnRow.addView(compatBtn, cLp);

        TextView deepBtn = makeActionButton(context, pal,
                fromApply ? "继续深度覆写" : "仍要启用",
                0xFFFFFFFF,
                UiKit.rippleRoundRect(context, pal.warn, 0x33FFFFFF, 16, 0, 0));
        deepBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                decided[0] = true;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onConfirmDeep != null) onConfirmDeep.run();
            }
        });
        btnRow.addView(deepBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(btnRow);

        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                if (!decided[0] && onUseCompatMode != null) {
                    onUseCompatMode.run();
                }
            }
        });

        presentCenteredDialog(context, dialog, root, scrim, card, 380);
    }

    /**
     * 未检测到 Shizuku 权限时，引导前往 Shevery 仓库的弹窗。
     */
    public static void showShizukuMissingDialog(
            final Context context,
            boolean hasRootEnv,
            final Runnable onOpenShevery,
            final Runnable onCopyShevery,
            final Runnable onSwitchRoot
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = createScrim(context, pal);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = createCard(context, pal);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = AppleIcons.squircleBadge(context, 0xFF5856D6, AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        bLp.rightMargin = UiKit.dp(context, 12);
        header.addView(badge, bLp);

        LinearLayout hTexts = new LinearLayout(context);
        hTexts.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText("未检测到 Shizuku 权限");
        titleTv.setTextSize(18.5f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        hTexts.addView(titleTv);

        TextView subTv = new TextView(context);
        subTv.setText("可使用 Shevery（Shizuku 增强替代）免 Root 运行");
        subTv.setTextSize(12f);
        subTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(context, 2);
        hTexts.addView(subTv, sLp);

        header.addView(hTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        LinearLayout repoBox = createSectionBox(context, pal, pal.surfaceAlt, 0);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = UiKit.dp(context, 14);
        rbLp.bottomMargin = UiKit.dp(context, 14);

        TextView repoTitle = new TextView(context);
        repoTitle.setText("Shevery 开源仓库（GitHub）");
        repoTitle.setTextSize(13f);
        repoTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        repoTitle.setTextColor(pal.textPrimary);
        repoBox.addView(repoTitle);

        TextView repoUrl = new TextView(context);
        repoUrl.setText(AppMeta.SHEVERY_REPO_URL);
        repoUrl.setTextSize(12.2f);
        repoUrl.setTypeface(Typeface.MONOSPACE);
        repoUrl.setTextColor(pal.accentText);
        repoUrl.setTextIsSelectable(true);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.topMargin = UiKit.dp(context, 4);
        repoBox.addView(repoUrl, uLp);

        TextView repoDesc = new TextView(context);
        repoDesc.setText("Shevery 完整兼容 Shizuku 协议并深度适配 Android 16/17 无线调试，安装启动后授权 SIM Air 即可无痕修改 SIM。");
        repoDesc.setTextSize(12f);
        repoDesc.setLineSpacing(UiKit.dp(context, 2.5f), 1f);
        repoDesc.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = UiKit.dp(context, 6);
        repoBox.addView(repoDesc, dLp);
        card.addView(repoBox, rbLp);

        // 主按钮：打开 Shevery 仓库
        TextView openBtn = makeActionButton(context, pal, "前往 Shevery GitHub 仓库", 0xFFFFFFFF,
                UiKit.primaryGradientPill(context, pal));
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onOpenShevery != null) onOpenShevery.run();
            }
        });
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        oLp.bottomMargin = UiKit.dp(context, 9);
        card.addView(openBtn, oLp);

        // 次级按钮行：复制链接 + （改用 Root / 关闭）
        LinearLayout subRow = new LinearLayout(context);
        subRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView copyBtn = makeActionButton(context, pal, "复制仓库链接", pal.textPrimary,
                UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 14, 0, 0));
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onCopyShevery != null) onCopyShevery.run();
            }
        });
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cpLp.rightMargin = UiKit.dp(context, 8);
        subRow.addView(copyBtn, cpLp);

        if (hasRootEnv && onSwitchRoot != null) {
            TextView rootBtn = makeActionButton(context, pal, "改用原生 Root", pal.ok,
                    UiKit.rippleRoundRect(context, pal.okSoft, pal.ripple, 14, 0, 0));
            rootBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    safeDismiss(dialog);
                    onSwitchRoot.run();
                }
            });
            subRow.addView(rootBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            TextView closeBtn = makeActionButton(context, pal, "稍后再说", pal.textSecondary,
                    UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 14, 0, 0));
            closeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) { safeDismiss(dialog); }
            });
            subRow.addView(closeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(subRow);

        presentCenteredDialog(context, dialog, root, scrim, card, 380);
    }

    // =========================================================================
    //  内部通用苹果风组件辅助
    // =========================================================================

    private static View createScrim(Context ctx, UiKit.Palette pal) {
        View scrim = new View(ctx);
        scrim.setBackgroundColor(pal.dark ? 0xA6000000 : 0x5E000000);
        scrim.setAlpha(0f);
        return scrim;
    }

    private static LinearLayout createCard(Context ctx, UiKit.Palette pal) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(ctx, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.7f));
        card.setPadding(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), UiKit.dp(ctx, 18));
        UiKit.applySoftElevation(card, ctx, pal, 24f);
        return card;
    }

    private static LinearLayout createSectionBox(Context ctx, UiKit.Palette pal, int bgColor, int strokeColor) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
        box.setBackground(UiKit.roundRect(ctx, bgColor, 16, strokeColor, strokeColor != 0 ? 0.75f : 0f));
        return box;
    }

    private static LinearLayout makeBlockHeader(
            Context ctx, UiKit.Palette pal, String title, int accentColor, int pillBg, String tag
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(ctx, 8);
        row.setLayoutParams(lp);

        TextView tTv = new TextView(ctx);
        tTv.setText(title);
        tTv.setTextSize(14f);
        tTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tTv.setTextColor(pal.textPrimary);
        row.addView(tTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (tag != null && !tag.isEmpty()) {
            TextView pill = new TextView(ctx);
            pill.setText(tag);
            pill.setTextSize(10.5f);
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pill.setTextColor(accentColor);
            pill.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f), UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f));
            pill.setBackground(UiKit.roundRect(ctx, pillBg, 999, 0, 0));
            row.addView(pill);
        }
        return row;
    }

    private static void addNumberedPoint(
            Context ctx, UiKit.Palette pal, LinearLayout parent,
            String num, String head, String desc, int numColor, int numBg
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 1) {
            rLp.topMargin = UiKit.dp(ctx, 8);
        }

        TextView nTv = new TextView(ctx);
        nTv.setText(num);
        nTv.setTextSize(10.5f);
        nTv.setGravity(Gravity.CENTER);
        nTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nTv.setTextColor(numColor);
        nTv.setBackground(UiKit.roundRect(ctx, numBg, 999, 0, 0));
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 19), UiKit.dp(ctx, 19));
        nLp.rightMargin = UiKit.dp(ctx, 9);
        nLp.topMargin = UiKit.dp(ctx, 1);
        row.addView(nTv, nLp);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView hTv = new TextView(ctx);
        hTv.setText(head);
        hTv.setTextSize(13f);
        hTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hTv.setTextColor(pal.textPrimary);
        texts.addView(hTv);

        TextView dTv = new TextView(ctx);
        dTv.setText(desc);
        dTv.setTextSize(12f);
        dTv.setLineSpacing(UiKit.dp(ctx, 2.2f), 1f);
        dTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = UiKit.dp(ctx, 2);
        texts.addView(dTv, dLp);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, rLp);
    }

    private static void addBulletPoint(
            Context ctx, UiKit.Palette pal, LinearLayout parent,
            int dotColor, String head, String desc
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 0) {
            rLp.topMargin = UiKit.dp(ctx, 7);
        }

        View dot = new View(ctx);
        dot.setBackground(UiKit.circle(dotColor));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 6.5f), UiKit.dp(ctx, 6.5f));
        dLp.rightMargin = UiKit.dp(ctx, 9);
        dLp.topMargin = UiKit.dp(ctx, 6);
        row.addView(dot, dLp);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView hTv = new TextView(ctx);
        hTv.setText(head);
        hTv.setTextSize(13f);
        hTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hTv.setTextColor(pal.textPrimary);
        texts.addView(hTv);

        TextView dTv = new TextView(ctx);
        dTv.setText(desc);
        dTv.setTextSize(12f);
        dTv.setLineSpacing(UiKit.dp(ctx, 2.2f), 1f);
        dTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = UiKit.dp(ctx, 2);
        texts.addView(dTv, tLp);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, rLp);
    }

    private static TextView makeActionButton(
            Context ctx, UiKit.Palette pal, String label, int textColor, android.graphics.drawable.Drawable bg
    ) {
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextSize(14f);
        btn.setSingleLine(true);
        btn.setGravity(Gravity.CENTER);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setTextColor(textColor);
        btn.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 11.5f), UiKit.dp(ctx, 12), UiKit.dp(ctx, 11.5f));
        btn.setBackground(bg);
        UiKit.attachPressBounce(btn, 0.96f);
        return btn;
    }

    private static void clampScrollHeight(final ScrollView sv, final int maxHeightPx) {
        sv.post(new Runnable() {
            @Override
            public void run() {
                if (sv.getHeight() > maxHeightPx) {
                    ViewGroup.LayoutParams lp = sv.getLayoutParams();
                    lp.height = maxHeightPx;
                    sv.setLayoutParams(lp);
                }
            }
        });
    }

    private static void presentCenteredDialog(
            Context ctx, final Dialog dialog, FrameLayout root, View scrim, LinearLayout card, int maxWidthDp
    ) {
        int maxW = Math.min(UiKit.dp(ctx, maxWidthDp),
                ctx.getResources().getDisplayMetrics().widthPixels - UiKit.dp(ctx, 32));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { safeDismiss(dialog); }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, ctx, 22);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(190).start();
        card.setScaleX(0.91f);
        card.setScaleY(0.91f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260)
                .setInterpolator(new PathInterpolator(0.22f, 1.07f, 0.36f, 1f)).start();
    }

    private static void safeDismiss(Dialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable ignored) {}
    }
}
