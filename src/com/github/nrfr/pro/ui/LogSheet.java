package com.github.nrfr.pro.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.github.nrfr.pro.core.AppMeta;
import com.github.nrfr.pro.core.AutoRestoreManager;
import com.github.nrfr.pro.core.DeviceEnvDetector;
import com.github.nrfr.pro.core.LogStore;
import com.github.nrfr.pro.core.OriginBackupStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Apple HIG 风格运行日志抽屉、精致居中诊断卡片与 iOS 风格二次确认弹窗。
 */
public final class LogSheet {

    private LogSheet() {}

    public static void showLogs(final Context context) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x56000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        final int sheetH = (int) (screenH * 0.82f);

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
                sheet.animate().translationY(sheetH + UiKit.dp(context, 36)).setDuration(220)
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

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(UiKit.dp(context, 20), UiKit.dp(context, 10), UiKit.dp(context, 20), UiKit.dp(context, 10));

        View handle = new View(context);
        handle.setBackground(UiKit.roundRect(context, pal.hairline, 3, 0, 0));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 4.5f));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        header.addView(handle, hLp);

        LinearLayout topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.topMargin = UiKit.dp(context, 14);
        header.addView(topBar, tbLp);

        TextView title = new TextView(context);
        title.setText("运行日志与审计");
        title.setTextSize(20f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(pal.textPrimary);
        topBar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout closeBtn = new FrameLayout(context);
        int cSz = UiKit.dp(context, 32);
        closeBtn.setBackground(UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 16, 0, 0));
        ImageView closeIv = new ImageView(context);
        closeIv.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.CLOSE, pal.textSecondary, 15, 2.0f));
        closeBtn.addView(closeIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        UiKit.attachPressBounce(closeBtn, 0.92f);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dismiss.run(); }
        });
        topBar.addView(closeBtn, new LinearLayout.LayoutParams(cSz, cSz));

        TextView pathTv = new TextView(context);
        pathTv.setText(LogStore.getPrimaryLogPath(context));
        pathTv.setTextSize(11f);
        pathTv.setTextColor(pal.textHint);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = UiKit.dp(context, 5);
        header.addView(pathTv, pLp);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.topMargin = UiKit.dp(context, 12);
        header.addView(actions, aLp);

        final ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout listBox = new LinearLayout(context);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 6), UiKit.dp(context, 16), UiKit.dp(context, 28));
        scroll.addView(listBox);

        final Runnable render = new Runnable() {
            @Override
            public void run() {
                listBox.removeAllViews();
                List<LogStore.Entry> entries = LogStore.getEntries(context);
                if (entries.isEmpty()) {
                    TextView empty = new TextView(context);
                    empty.setText("暂无运行记录");
                    empty.setTextSize(14f);
                    empty.setTextColor(pal.textHint);
                    empty.setGravity(Gravity.CENTER);
                    empty.setPadding(0, UiKit.dp(context, 56), 0, 0);
                    listBox.addView(empty);
                    return;
                }
                LinearLayout grouped = new LinearLayout(context);
                grouped.setOrientation(LinearLayout.VERTICAL);
                grouped.setBackground(UiKit.appleCard(context, pal));

                for (int i = entries.size() - 1; i >= 0; i--) {
                    if (i < entries.size() - 1) {
                        grouped.addView(UiKit.makeHairline(context, pal, 16));
                    }
                    LogStore.Entry e = entries.get(i);
                    LinearLayout row = new LinearLayout(context);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.TOP);
                    row.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 10), UiKit.dp(context, 14), UiKit.dp(context, 10));

                    int levelColor = pal.textSecondary;
                    int badgeBg = pal.surfaceAlt;
                    if ("OK".equals(e.level)) {
                        levelColor = pal.ok;
                        badgeBg = pal.okSoft;
                    } else if ("ERR".equals(e.level)) {
                        levelColor = pal.err;
                        badgeBg = pal.errSoft;
                    } else if ("WARN".equals(e.level)) {
                        levelColor = pal.warn;
                        badgeBg = pal.warnSoft;
                    } else if ("AUDIT".equals(e.level)) {
                        levelColor = pal.accentText;
                        badgeBg = pal.accentSoft;
                    }

                    TextView lvl = new TextView(context);
                    lvl.setText(e.level);
                    lvl.setTextSize(10f);
                    lvl.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                    lvl.setTextColor(levelColor);
                    lvl.setGravity(Gravity.CENTER);
                    lvl.setPadding(UiKit.dp(context, 6), UiKit.dp(context, 2.5f), UiKit.dp(context, 6), UiKit.dp(context, 2.5f));
                    lvl.setBackground(UiKit.roundRect(context, badgeBg, 7, 0, 0));
                    LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                            UiKit.dp(context, 48), ViewGroup.LayoutParams.WRAP_CONTENT);
                    lLp.rightMargin = UiKit.dp(context, 10);
                    lLp.topMargin = UiKit.dp(context, 1);
                    row.addView(lvl, lLp);

                    LinearLayout content = new LinearLayout(context);
                    content.setOrientation(LinearLayout.VERTICAL);
                    TextView msgTv = new TextView(context);
                    msgTv.setText(e.message);
                    msgTv.setTextSize(12.2f);
                    msgTv.setTypeface(Typeface.MONOSPACE);
                    msgTv.setLineSpacing(UiKit.dp(context, 2), 1f);
                    msgTv.setTextColor(pal.textPrimary);
                    content.addView(msgTv);

                    if (!e.time.isEmpty()) {
                        TextView tsTv = new TextView(context);
                        tsTv.setText(e.time);
                        tsTv.setTextSize(10.5f);
                        tsTv.setTextColor(pal.textHint);
                        LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        tsLp.topMargin = UiKit.dp(context, 2);
                        content.addView(tsTv, tsLp);
                    }
                    row.addView(content, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    grouped.addView(row);
                }
                listBox.addView(grouped);
            }
        };

        TextView copyBtn = makePill(context, pal, "复制全部", pal.accentText, pal.accentSoft);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("NRFR PRO Logs", LogStore.getAllText(context)));
                    Toast.makeText(context, "已复制全部日志", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b1Lp.rightMargin = UiKit.dp(context, 8);
        actions.addView(copyBtn, b1Lp);

        TextView refreshBtn = makePill(context, pal, "刷新", pal.textPrimary, pal.surface);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { render.run(); }
        });
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2Lp.rightMargin = UiKit.dp(context, 8);
        actions.addView(refreshBtn, b2Lp);

        TextView clearBtn = makePill(context, pal, "清空", pal.err, pal.errSoft);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LogStore.clear(context);
                render.run();
                Toast.makeText(context, "日志已清空", Toast.LENGTH_SHORT).show();
            }
        });
        actions.addView(clearBtn);

        sheet.addView(header);
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        render.run();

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
        sheet.animate().translationY(0f).setDuration(320)
                .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
    }

    /** 苹果风格居中警告确认框（彻底替换原生丑陋的 AlertDialog） */
    public static void showConfirmDialog(
            final Context context,
            String title,
            String message,
            String confirmText,
            boolean destructive,
            final Runnable onConfirm
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x56000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(context, pal.surface, 24,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.65f));
        UiKit.applySoftElevation(card, context, pal, 24f);

        LinearLayout textBox = new LinearLayout(context);
        textBox.setOrientation(LinearLayout.VERTICAL);
        textBox.setGravity(Gravity.CENTER_HORIZONTAL);
        textBox.setPadding(UiKit.dp(context, 22), UiKit.dp(context, 22), UiKit.dp(context, 22), UiKit.dp(context, 18));

        TextView titleTv = new TextView(context);
        titleTv.setText(title);
        titleTv.setTextSize(17.5f);
        titleTv.setGravity(Gravity.CENTER);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setTextColor(pal.textPrimary);
        textBox.addView(titleTv);

        TextView msgTv = new TextView(context);
        msgTv.setText(message);
        msgTv.setTextSize(13.5f);
        msgTv.setGravity(Gravity.CENTER);
        msgTv.setLineSpacing(UiKit.dp(context, 3), 1f);
        msgTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = UiKit.dp(context, 8);
        textBox.addView(msgTv, mLp);
        card.addView(textBox);

        // iOS 极细发丝分隔线
        card.addView(UiKit.makeHairline(context, pal, 0));

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        final Runnable close = new Runnable() {
            @Override
            public void run() {
                try { dialog.dismiss(); } catch (Throwable ignored) {}
            }
        };

        TextView cancelBtn = new TextView(context);
        cancelBtn.setText("取消");
        cancelBtn.setTextSize(16f);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cancelBtn.setTextColor(pal.accentText);
        cancelBtn.setMinimumHeight(UiKit.dp(context, 50));
        cancelBtn.setBackground(UiKit.rippleInsetRow(context, pal, 0f, 0f));
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { close.run(); }
        });
        btnRow.addView(cancelBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View vDiv = new View(context);
        vDiv.setBackgroundColor(pal.hairline);
        btnRow.addView(vDiv, new LinearLayout.LayoutParams(Math.max(1, UiKit.dp(context, 0.55f)), ViewGroup.LayoutParams.MATCH_PARENT));

        TextView okBtn = new TextView(context);
        okBtn.setText(confirmText);
        okBtn.setTextSize(16f);
        okBtn.setGravity(Gravity.CENTER);
        okBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        okBtn.setTextColor(destructive ? pal.err : pal.accentText);
        okBtn.setMinimumHeight(UiKit.dp(context, 50));
        okBtn.setBackground(UiKit.rippleInsetRow(context, pal, 0f, 0f));
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                close.run();
                if (onConfirm != null) onConfirm.run();
            }
        });
        btnRow.addView(okBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(btnRow);

        int maxW = Math.min(UiKit.dp(context, 316),
                context.getResources().getDisplayMetrics().widthPixels - UiKit.dp(context, 44));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { close.run(); }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, context, 20);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(180).start();
        card.setScaleX(0.90f);
        card.setScaleY(0.90f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240)
                .setInterpolator(new PathInterpolator(0.22f, 1.08f, 0.36f, 1f)).start();
    }

    public static void showDetailDialog(final Context context, String title, final String detailText, boolean ok, boolean partial) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x56000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(context, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.65f));
        card.setPadding(UiKit.dp(context, 22), UiKit.dp(context, 20), UiKit.dp(context, 22), UiKit.dp(context, 18));
        UiKit.applySoftElevation(card, context, pal, 24f);

        TextView titleTv = new TextView(context);
        titleTv.setText(title);
        titleTv.setTextSize(18f);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setTextColor(ok ? (partial ? pal.warn : pal.textPrimary) : pal.err);
        card.addView(titleTv);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.topMargin = UiKit.dp(context, 12);
        svLp.bottomMargin = UiKit.dp(context, 16);

        TextView bodyTv = new TextView(context);
        bodyTv.setText(detailText == null || detailText.isEmpty() ? "无更多详情" : detailText);
        bodyTv.setTextSize(13f);
        bodyTv.setLineSpacing(UiKit.dp(context, 3.5f), 1f);
        bodyTv.setTextColor(pal.textSecondary);
        bodyTv.setTextIsSelectable(true);
        sv.addView(bodyTv);
        card.addView(sv, svLp);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);

        TextView copyBtn = makePill(context, pal, "复制内容", pal.accentText, pal.accentSoft);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("NRFR PRO Report", detailText));
                    Toast.makeText(context, "内容已复制", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.rightMargin = UiKit.dp(context, 8);
        btnRow.addView(copyBtn, cLp);

        TextView okBtn = makePill(context, pal, "完成", 0xFFFFFFFF, pal.accent);
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dialog.dismiss(); }
        });
        btnRow.addView(okBtn);
        card.addView(btnRow);

        int maxW = Math.min(UiKit.dp(context, 380),
                context.getResources().getDisplayMetrics().widthPixels - UiKit.dp(context, 36));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dialog.dismiss(); }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, context, 20);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(180).start();
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240)
                .setInterpolator(new PathInterpolator(0.22f, 1.06f, 0.36f, 1f)).start();
    }

    public static void showAboutDialog(final Context context) {
        final UiKit.Palette pal = UiKit.palette(context);
        DeviceEnvDetector.DeviceProfile dev = pal.device;
        final String info = AppMeta.APP_NAME + " v" + AppMeta.VERSION_NAME + " · 无痕 SIM 运营商掩埋工具\n"
                + "包名：" + AppMeta.PACKAGE_NAME + " · 许可：" + AppMeta.LICENSE_NAME + "\n"
                + "性质：非官方社区衍生与深度重构版本（与原作者无官方隶属关系）\n\n"
                + "原开源项目与原作者标识：\n"
                + "· 原作者：" + AppMeta.ORIG_AUTHOR + "（GitHub @" + AppMeta.ORIG_AUTHOR_HANDLE + "）\n"
                + "· 原项目仓库：" + AppMeta.ORIG_REPO_URL + "\n"
                + "· 原包名与协议：" + AppMeta.ORIG_PACKAGE_NAME + " · " + AppMeta.LICENSE_NAME + "\n\n"
                + "本衍生版仓库与维护者：\n"
                + "· GitHub 仓库：" + AppMeta.GITHUB_REPO_URL + "\n"
                + "· 二开维护抖音：" + AppMeta.DOUYIN_ID + "\n\n"
                + "当前设备自动识别结果：\n"
                + "· 设备机型：" + dev.marketModel + "\n"
                + "· 识别系统：" + dev.osDisplayName + " (" + dev.romFamily.styleTag + ")\n"
                + "· 系统版本：" + dev.getAndroidLabel() + "\n"
                + "· 当前视觉：" + pal.activeStyleName + "\n\n"
                + "核心重构亮点：\n"
                + "1. 双引擎零闪退提权：同时支持原生 Root 直连（Magisk / KernelSU / APatch，UID 0 独立进程免 Shizuku）与 Shizuku 免 Root 通道，自由一键切换。\n"
                + "2. Apple HIG 旗舰重塑：渐变雾化顶栏、同心全圆润可拖动 SIM 滑块、自绘矢量图标、iOS 弹簧开关与悬浮液态玻璃底栏。\n"
                + "3. 全版本与全系统自适应：兼容 Android 8–17（API 26–37+），自动识别 OriginOS / HyperOS / ColorOS / One UI / HarmonyOS / MagicOS / OxygenOS / Flyme / Pixel 并匹配专属视觉。\n"
                + "4. 四层无痕掩埋与自动恢复：全维度 8 项 SIM 审计；Root 模式开机即零依赖直连恢复，免 Root 模式监听 Shizuku / Wi-Fi 自动补齐。\n"
                + "5. 更新日志与 GitHub 自动更新：每次更新后首次启动自动弹出新特性弹窗，启动自动检测 GitHub 新版本并提供 APK 直链下载。\n\n"
                + "开源许可与第三方致谢：\n"
                + "· 本项目遵循 Apache License 2.0 开源（详见仓库 LICENSE / NOTICE）。\n"
                + "· Ackites/Nrfr（原作者 Antkites）— Apache License 2.0\n"
                + "· RikkaApps/Shizuku-API（Copyright (c) 2021 RikkaW）— MIT License\n"
                + "· LSPosed/AndroidHiddenApiBypass — Apache License 2.0";

        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x56000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(context, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.65f));
        card.setPadding(UiKit.dp(context, 22), UiKit.dp(context, 20), UiKit.dp(context, 22), UiKit.dp(context, 18));
        UiKit.applySoftElevation(card, context, pal, 24f);

        TextView titleTv = new TextView(context);
        titleTv.setText("关于 " + AppMeta.APP_NAME);
        titleTv.setTextSize(19f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        card.addView(titleTv);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        int maxScrollH = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.56f);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxScrollH);
        svLp.topMargin = UiKit.dp(context, 12);
        svLp.bottomMargin = UiKit.dp(context, 14);

        TextView bodyTv = new TextView(context);
        bodyTv.setText(info);
        bodyTv.setTextSize(13f);
        bodyTv.setLineSpacing(UiKit.dp(context, 3.5f), 1f);
        bodyTv.setTextColor(pal.textSecondary);
        bodyTv.setTextIsSelectable(true);
        sv.addView(bodyTv);
        card.addView(sv, svLp);

        // 第一行快捷入口：原项目 Ackites/Nrfr & 复制二开抖音号
        LinearLayout linkRow = new LinearLayout(context);
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.bottomMargin = UiKit.dp(context, 10);

        TextView origBtn = makePill(context, pal, "原项目 · Ackites", pal.accentText, pal.accentSoft);
        origBtn.setGravity(Gravity.CENTER);
        origBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(AppMeta.ORIG_REPO_URL));
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(it);
                } catch (Throwable ignored) {
                    ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Ackites/Nrfr", AppMeta.ORIG_REPO_URL));
                        Toast.makeText(context, "已复制原项目链接", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });
        LinearLayout.LayoutParams obLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        obLp.rightMargin = UiKit.dp(context, 8);
        linkRow.addView(origBtn, obLp);

        TextView dyBtn = makePill(context, pal, "复制抖音号", pal.textPrimary, pal.surfaceAlt);
        dyBtn.setGravity(Gravity.CENTER);
        dyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Douyin ID", AppMeta.DOUYIN_ID));
                    Toast.makeText(context, "已复制二开维护者抖音号：" + AppMeta.DOUYIN_ID, Toast.LENGTH_SHORT).show();
                }
            }
        });
        linkRow.addView(dyBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(linkRow, lrLp);

        // 第二行主操作：本仓库 & 完成
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);

        TextView repoBtn = makePill(context, pal, "衍生仓库", pal.textPrimary, pal.surfaceAlt);
        repoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(AppMeta.GITHUB_REPO_URL));
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(it);
                } catch (Throwable ignored) {
                    ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("NRFR Pro GitHub", AppMeta.GITHUB_REPO_URL));
                        Toast.makeText(context, "已复制仓库链接", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.rightMargin = UiKit.dp(context, 8);
        btnRow.addView(repoBtn, rLp);

        TextView okBtn = makePill(context, pal, "完成", 0xFFFFFFFF, pal.accent);
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dialog.dismiss(); }
        });
        btnRow.addView(okBtn);
        card.addView(btnRow);

        int maxW = Math.min(UiKit.dp(context, 386),
                context.getResources().getDisplayMetrics().widthPixels - UiKit.dp(context, 34));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dialog.dismiss(); }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, context, 20);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(180).start();
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240)
                .setInterpolator(new PathInterpolator(0.22f, 1.06f, 0.36f, 1f)).start();
    }

    public static void showAutoRestoreGuideDialog(
            final Activity activity,
            final Runnable onRequestNotifPerm,
            final Runnable onTriggerNow
    ) {
        final UiKit.Palette pal = UiKit.palette(activity);
        List<OriginBackupStore.ActiveProfile> profiles = OriginBackupStore.getAllActiveProfiles(activity);
        StringBuilder guardedSb = new StringBuilder();
        if (profiles.isEmpty()) {
            guardedSb.append("暂无（点击底部「立即应用掩埋」后自动加入守护）");
        } else {
            for (OriginBackupStore.ActiveProfile p : profiles) {
                if (guardedSb.length() > 0) guardedSb.append("  ·  ");
                guardedSb.append(p.fullLabel());
            }
        }
        long lastTs = OriginBackupStore.getLastAutoRestoreTime(activity);
        String lastStr = lastTs > 0
                ? new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(lastTs))
                + " (" + OriginBackupStore.getLastAutoRestoreSummary(activity) + ")"
                : "尚未触发过自动恢复";
        boolean notifOk = AutoRestoreManager.hasNotificationPermission(activity);

        String body = "为什么 Android 14–17 重启后会失效？\n"
                + "· Android 14–17（尤其 API 36/37）在系统底层 TeleService 中强制拦截非系统应用写入持久化 CarrierConfig（persistent=true），且 MCC/MNC 深度层本身仅存内存；因此手机一重启，系统必然重置为原卡。\n\n"
                + "v2.4.0 双引擎自动无感恢复机制：\n"
                + "1. 原生 Root 开机直连（推荐已 Root 用户）：授权 Magisk / KernelSU / APatch 永久权限后，开机 SIM 就绪即直接走 UID 0 自动批量恢复，无需安装或启动 Shizuku，无需连 Wi-Fi。\n"
                + "2. Shizuku 唤醒直连（免 Root 用户）：只要 Shizuku 启动（无线调试自启 / 手动点启动），无需打开 NRFR PRO，后台即刻批量恢复全部已守护卡槽。\n"
                + "3. 开机 / Wi-Fi 补检与打开自愈：开机广播 + JobScheduler 延迟/Wi-Fi 补检，零常驻后台耗电；打开应用检测到漂移亦会立即补齐。\n\n"
                + "当前已守护卡槽：\n" + guardedSb + "\n\n"
                + "最近自动恢复：" + lastStr + "\n"
                + "通知提醒权限：" + (notifOk ? "已开启" : "未开启（建议授权以接收重启待恢复提醒）") + "\n\n"
                + "提示：在 OriginOS / HyperOS / ColorOS 等国产系统上，建议点下方「自启与电量」为 NRFR PRO 开启「允许自启动」与「无限制后台耗电」。";

        final Dialog dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(activity);
        final View scrim = new View(activity);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x56000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(activity, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.65f));
        card.setPadding(UiKit.dp(activity, 22), UiKit.dp(activity, 20), UiKit.dp(activity, 22), UiKit.dp(activity, 18));
        UiKit.applySoftElevation(card, activity, pal, 24f);

        TextView titleTv = new TextView(activity);
        titleTv.setText("重启自动恢复引擎");
        titleTv.setTextSize(19f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        card.addView(titleTv);

        ScrollView sv = new ScrollView(activity);
        sv.setVerticalScrollBarEnabled(false);
        int maxBodyH = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.44f);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxBodyH);
        svLp.topMargin = UiKit.dp(activity, 12);
        svLp.bottomMargin = UiKit.dp(activity, 14);

        TextView bodyTv = new TextView(activity);
        bodyTv.setText(body);
        bodyTv.setTextSize(13f);
        bodyTv.setLineSpacing(UiKit.dp(activity, 3.5f), 1f);
        bodyTv.setTextColor(pal.textSecondary);
        sv.addView(bodyTv);
        card.addView(sv, svLp);

        // 第一排快捷操作：自启设置 + 通知授权
        LinearLayout quickRow = new LinearLayout(activity);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrLp.bottomMargin = UiKit.dp(activity, 8);

        TextView appSettingsBtn = makePill(activity, pal, "自启与电量设置", pal.textPrimary, pal.surfaceAlt);
        appSettingsBtn.setGravity(Gravity.CENTER);
        appSettingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent it = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + activity.getPackageName()));
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(it);
                } catch (Throwable ignored) {}
            }
        });
        LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        asLp.rightMargin = UiKit.dp(activity, 8);
        quickRow.addView(appSettingsBtn, asLp);

        if (!notifOk && Build.VERSION.SDK_INT >= 33 && onRequestNotifPerm != null) {
            TextView notifBtn = makePill(activity, pal, "允许通知提醒", pal.accentText, pal.accentSoft);
            notifBtn.setGravity(Gravity.CENTER);
            notifBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    onRequestNotifPerm.run();
                }
            });
            quickRow.addView(notifBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else if (onTriggerNow != null) {
            TextView nowBtn = makePill(activity, pal, "立即检测恢复", pal.accentText, pal.accentSoft);
            nowBtn.setGravity(Gravity.CENTER);
            nowBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    onTriggerNow.run();
                }
            });
            quickRow.addView(nowBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(quickRow, qrLp);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);

        TextView okBtn = makePill(activity, pal, "知道了", 0xFFFFFFFF, pal.accent);
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dialog.dismiss(); }
        });
        btnRow.addView(okBtn);
        card.addView(btnRow);

        int maxW = Math.min(UiKit.dp(activity, 392),
                activity.getResources().getDisplayMetrics().widthPixels - UiKit.dp(activity, 32));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dialog.dismiss(); }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, activity, 20);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(180).start();
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240)
                .setInterpolator(new PathInterpolator(0.22f, 1.06f, 0.36f, 1f)).start();
    }

    private static TextView makePill(Context ctx, UiKit.Palette pal, String text, int textColor, int bgColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(textColor);
        tv.setPadding(UiKit.dp(ctx, 15), UiKit.dp(ctx, 8), UiKit.dp(ctx, 15), UiKit.dp(ctx, 8));
        tv.setBackground(UiKit.rippleRoundRect(ctx, bgColor, pal.ripple, 999, 0, 0));
        UiKit.attachPressBounce(tv, 0.94f);
        return tv;
    }
}
