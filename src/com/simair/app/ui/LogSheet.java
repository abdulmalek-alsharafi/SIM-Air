package com.simair.app.ui;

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
import com.simair.app.core.AppMeta;
import com.simair.app.core.AutoRestoreManager;
import com.simair.app.core.DeviceEnvDetector;
import com.simair.app.core.LogStore;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.i18n.L;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Apple HIG style runtime-log sheet, centered diagnostic cards and
 * iOS-style confirmation dialogs.
 */
public final class LogSheet {

    private LogSheet() {}

    public static void showLogs(final Context context) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        L.applyDirection(root);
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
        title.setText(L.t("Runtime logs & audit", "سجلّات التشغيل والتدقيق"));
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
                    empty.setText(L.t("No log entries yet", "لا توجد سجلّات بعد"));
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
                    lLp.setMarginEnd(UiKit.dp(context, 10));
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

        TextView copyBtn = makePill(context, pal, L.t("Copy all", "نسخ الكل"), pal.accentText, pal.accentSoft);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    String logHeader = L.f("SIM Air logs\nFork: %1$s\nOriginal author: %2$s (%3$s)\n\n",
                            "سجلّات SIM Air\nالنسخة المعدّلة: %1$s\nالمؤلف الأصلي: %2$s (%3$s)\n\n",
                            AppMeta.GITHUB_REPO_SHORT, AppMeta.UPSTREAM_AUTHOR,
                            AppMeta.UPSTREAM_REPO_SHORT);
                    cm.setPrimaryClip(ClipData.newPlainText("SIM Air Logs",
                            logHeader + LogStore.getAllText(context)));
                    Toast.makeText(context, L.t("All logs copied", "تم نسخ كل السجلّات"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b1Lp.setMarginEnd(UiKit.dp(context, 8));
        actions.addView(copyBtn, b1Lp);

        TextView refreshBtn = makePill(context, pal, L.t("Refresh", "تحديث"), pal.textPrimary, pal.surface);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { render.run(); }
        });
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2Lp.setMarginEnd(UiKit.dp(context, 8));
        actions.addView(refreshBtn, b2Lp);

        TextView clearBtn = makePill(context, pal, L.t("Clear", "مسح"), pal.err, pal.errSoft);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LogStore.clear(context);
                render.run();
                Toast.makeText(context, L.t("Logs cleared", "تم مسح السجلّات"), Toast.LENGTH_SHORT).show();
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

    /** Apple-style centered confirmation dialog (replaces the stock AlertDialog). */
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
        L.applyDirection(root);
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

        // iOS hairline divider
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
        cancelBtn.setText(L.t("Cancel", "إلغاء"));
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
        L.applyDirection(root);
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

        ScrollView sv = new ScrollView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int sh = getResources().getDisplayMetrics().heightPixels;
                int maxH = Math.max(UiKit.dp(context, 140),
                        Math.min((int) (sh * 0.56f), sh - UiKit.dp(context, 210)));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.topMargin = UiKit.dp(context, 12);
        svLp.bottomMargin = UiKit.dp(context, 16);

        TextView bodyTv = new TextView(context);
        bodyTv.setText(detailText == null || detailText.isEmpty()
                ? L.t("No further details", "لا توجد تفاصيل إضافية") : detailText);
        bodyTv.setTextSize(13f);
        bodyTv.setLineSpacing(UiKit.dp(context, 3.5f), 1f);
        bodyTv.setTextColor(pal.textSecondary);
        bodyTv.setTextIsSelectable(true);
        sv.addView(bodyTv);
        card.addView(sv, svLp);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);

        TextView copyBtn = makePill(context, pal, L.t("Copy", "نسخ"), pal.accentText, pal.accentSoft);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("SIM Air Report", detailText));
                    Toast.makeText(context, L.t("Copied", "تم النسخ"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.setMarginEnd(UiKit.dp(context, 8));
        btnRow.addView(copyBtn, cLp);

        TextView okBtn = makePill(context, pal, L.t("Done", "تم"), 0xFFFFFFFF, pal.accent);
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
        final String info = L.f(
                "%1$s v%2$s \u00b7 Stealth SIM carrier & region identity manager\n"
                        + "Package: %3$s \u00b7 License: %4$s\n\n"
                        + "Repository & credits:\n"
                        + "\u00b7 Fork repository: %5$s\n"
                        + "\u00b7 Original author: %6$s (%7$s)\n\n"
                        + "Detected device:\n"
                        + "\u00b7 Model: %8$s\n"
                        + "\u00b7 System: %9$s (%10$s)\n"
                        + "\u00b7 Android version: %11$s\n"
                        + "\u00b7 Current visual style: %12$s\n\n"
                        + "Highlights:\n"
                        + "1. Dual privilege engines, zero crashes: native Root direct connect (Magisk / KernelSU / APatch, UID 0 process, no Shizuku needed) and a no-Root Shizuku channel, switchable in one tap.\n"
                        + "2. Apple HIG flagship experience: frosted gradient header, concentric draggable SIM slider, hand-drawn vector icons, iOS spring switches and a floating liquid-glass bottom bar.\n"
                        + "3. Adapts to every version and system: Android 8\u201317 (API 26\u201337+), auto-detects OriginOS / HyperOS / ColorOS / One UI / HarmonyOS / MagicOS / OxygenOS / Flyme / Pixel and matches a dedicated visual style.\n"
                        + "4. Four-layer stealth masking & auto-restore: full 8-item SIM audit; Root mode restores dependency-free at boot, no-Root mode listens for Shizuku / Wi-Fi and tops up automatically.\n"
                        + "5. Changelog & GitHub auto-update: what's-new popup on first launch after each update, automatic GitHub version check at startup with a direct APK download link.\n\n"
                        + "Open-source license & third-party credits:\n"
                        + "\u00b7 This project is open source under the Apache License 2.0 (see LICENSE / NOTICE in the repository).\n"
                        + "\u00b7 RikkaApps/Shizuku-API (Copyright (c) 2021 RikkaW) \u2014 MIT License\n"
                        + "\u00b7 LSPosed/AndroidHiddenApiBypass \u2014 Apache License 2.0",
                "%1$s v%2$s \u00b7 أداة إدارة هوية الشريحة والمشغّل والمنطقة دون أثر\n"
                        + "الحزمة: %3$s \u00b7 الترخيص: %4$s\n\n"
                        + "المستودع والاعتمادات:\n"
                        + "\u00b7 مستودع النسخة المعدّلة: %5$s\n"
                        + "\u00b7 المؤلف الأصلي: %6$s (%7$s)\n\n"
                        + "الجهاز المكتشف:\n"
                        + "\u00b7 الطراز: %8$s\n"
                        + "\u00b7 النظام: %9$s (%10$s)\n"
                        + "\u00b7 إصدار Android: %11$s\n"
                        + "\u00b7 النمط البصري الحالي: %12$s\n\n"
                        + "أبرز المزايا:\n"
                        + "1. محركا صلاحيات دون أي تعطّل: اتصال Root أصلي مباشر (Magisk / KernelSU / APatch، عملية UID 0، دون حاجة إلى Shizuku) وقناة Shizuku بلا Root، مع التبديل بلمسة واحدة.\n"
                        + "2. تجربة Apple HIG رائدة: ترويسة متدرجة ضبابية، ومنزلق شريحة قابل للسحب بزوايا متناسقة، وأيقونات متجهة مرسومة يدوياً، ومفاتيح iOS نابضة، وشريط سفلي عائم من الزجاج السائل.\n"
                        + "3. تكيّف مع كل الإصدارات والأنظمة: Android 8\u201317 (API 26\u201337+)، مع اكتشاف تلقائي لأنظمة OriginOS / HyperOS / ColorOS / One UI / HarmonyOS / MagicOS / OxygenOS / Flyme / Pixel ومطابقة نمط بصري مخصص.\n"
                        + "4. إخفاء دون أثر من أربع طبقات واستعادة تلقائية: تدقيق كامل للشريحة من 8 عناصر؛ وضع Root يستعيد عند الإقلاع دون أي اعتماديات، ووضع بلا Root يراقب Shizuku / Wi-Fi ويكمل تلقائياً.\n"
                        + "5. سجلّ التغييرات والتحديث التلقائي عبر GitHub: نافذة الجديد عند أول تشغيل بعد كل تحديث، وفحص تلقائي لإصدارات GitHub عند بدء التشغيل مع رابط تنزيل APK مباشر.\n\n"
                        + "ترخيص المصدر المفتوح واعتمادات الطرف الثالث:\n"
                        + "\u00b7 هذا المشروع مفتوح المصدر بموجب Apache License 2.0 (راجع LICENSE / NOTICE في المستودع).\n"
                        + "\u00b7 RikkaApps/Shizuku-API (Copyright (c) 2021 RikkaW) \u2014 MIT License\n"
                        + "\u00b7 LSPosed/AndroidHiddenApiBypass \u2014 Apache License 2.0",
                AppMeta.APP_NAME, AppMeta.VERSION_NAME, AppMeta.PACKAGE_NAME,
                AppMeta.LICENSE_NAME, AppMeta.GITHUB_REPO_URL, AppMeta.UPSTREAM_AUTHOR,
                AppMeta.UPSTREAM_REPO_URL, dev.marketModel, dev.osDisplayName,
                dev.romFamily.getStyleTag(), dev.getAndroidLabel(), pal.activeStyleName());

        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        L.applyDirection(root);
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
        titleTv.setText(L.f("About %1$s", "حول %1$s", AppMeta.APP_NAME));
        titleTv.setTextSize(19f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        card.addView(titleTv);

        ScrollView sv = new ScrollView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int sh = getResources().getDisplayMetrics().heightPixels;
                int maxH = Math.max(UiKit.dp(context, 140),
                        Math.min((int) (sh * 0.56f), sh - UiKit.dp(context, 210)));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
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

        // Quick actions: fork repository & original repository & Done
        LinearLayout linkRow = new LinearLayout(context);
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.bottomMargin = UiKit.dp(context, 10);

        TextView repoBtn = makePill(context, pal, L.t("GitHub repository", "مستودع GitHub"), pal.accentText, pal.accentSoft);
        repoBtn.setGravity(Gravity.CENTER);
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
                        cm.setPrimaryClip(ClipData.newPlainText("SIM Air GitHub", AppMeta.GITHUB_REPO_URL));
                        Toast.makeText(context, L.t("Repository link copied", "تم نسخ رابط المستودع"), Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rbLp.setMarginEnd(UiKit.dp(context, 8));
        linkRow.addView(repoBtn, rbLp);

        TextView upstreamBtn = makePill(context, pal, L.t("Original repository", "المستودع الأصلي"), pal.textPrimary, pal.surfaceAlt);
        upstreamBtn.setGravity(Gravity.CENTER);
        upstreamBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(AppMeta.UPSTREAM_REPO_URL));
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(it);
                } catch (Throwable ignored) {
                    ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("SIM Air Upstream", AppMeta.UPSTREAM_REPO_URL));
                        Toast.makeText(context, L.t("Original repository link copied",
                                "تم نسخ رابط المستودع الأصلي"), Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });
        linkRow.addView(upstreamBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(linkRow, lrLp);

        // Primary action: Done
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);

        TextView okBtn = makePill(context, pal, L.t("Done", "تم"), 0xFFFFFFFF, pal.accent);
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
            guardedSb.append(L.t("None yet (slots join the guard automatically after you tap Apply masking at the bottom)",
                    "لا شيء بعد (تنضم المنافذ إلى الحماية تلقائياً بعد الضغط على تطبيق الإخفاء في الأسفل)"));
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
                : L.t("Auto-restore has not run yet", "لم تعمل الاستعادة التلقائية بعد");
        boolean notifOk = AutoRestoreManager.hasNotificationPermission(activity);

        String body = L.f(
                "Why does it stop working after a reboot on Android 14\u201317?\n"
                        + "\u00b7 On Android 14\u201317 (especially API 36/37), TeleService forcibly blocks non-system apps from writing persistent CarrierConfig (persistent=true), and the deep MCC/MNC layer lives only in memory; so after a reboot the system always resets to the original SIM.\n\n"
                        + "%1$s dual-engine seamless auto-restore:\n"
                        + "1. Native Root boot connect (recommended if rooted): grant permanent permission in Magisk / KernelSU / APatch and, as soon as the SIM is ready at boot, everything is restored in batch directly as UID 0 \u2014 no need to install or start Shizuku, no Wi-Fi needed.\n"
                        + "2. Shizuku wake-up connect (no Root): as soon as Shizuku starts (wireless-debugging autostart or a manual tap), all guarded slots are restored in the background without opening SIM Air.\n"
                        + "3. Boot / Wi-Fi top-up checks and open-app self-healing: boot broadcast plus delayed JobScheduler / Wi-Fi checks, zero resident background drain; opening the app also fixes any drift immediately.\n\n"
                        + "Currently guarded slots:\n%2$s\n\n"
                        + "Last auto-restore: %3$s\n"
                        + "Notification permission: %4$s\n\n"
                        + "Tip: on OriginOS / HyperOS / ColorOS and similar systems, tap Auto-start & battery below and allow SIM Air to auto-start with unrestricted background battery use.",
                "لماذا يتوقف عن العمل بعد إعادة التشغيل على Android 14\u201317؟\n"
                        + "\u00b7 في Android 14\u201317 (وخاصة API 36/37) يحظر TeleService قسراً على التطبيقات غير النظامية كتابة CarrierConfig الدائم (persistent=true)، وطبقة MCC/MNC العميقة تعيش في الذاكرة فقط؛ لذلك يعيد النظام الضبط إلى الشريحة الأصلية حتماً بعد إعادة التشغيل.\n\n"
                        + "الاستعادة التلقائية السلسة بمحركين في %1$s:\n"
                        + "1. اتصال Root الأصلي عند الإقلاع (موصى به لمن لديه Root): امنح إذناً دائماً في Magisk / KernelSU / APatch، وبمجرد جاهزية الشريحة عند الإقلاع تُستعاد كل المنافذ دفعة واحدة مباشرة بصفة UID 0 \u2014 دون حاجة إلى تثبيت Shizuku أو تشغيله، ودون Wi-Fi.\n"
                        + "2. اتصال Shizuku عند الاستيقاظ (بلا Root): بمجرد تشغيل Shizuku (تشغيل تلقائي عبر التصحيح اللاسلكي أو لمسة يدوية) تُستعاد كل المنافذ المحمية في الخلفية دون فتح SIM Air.\n"
                        + "3. فحوص إكمال عند الإقلاع / Wi-Fi وإصلاح ذاتي عند فتح التطبيق: بث الإقلاع مع فحوص JobScheduler مؤجلة / Wi-Fi، دون أي استنزاف مقيم في الخلفية؛ وفتح التطبيق يصلح أي انحراف فوراً أيضاً.\n\n"
                        + "المنافذ المحمية حالياً:\n%2$s\n\n"
                        + "آخر استعادة تلقائية: %3$s\n"
                        + "إذن الإشعارات: %4$s\n\n"
                        + "نصيحة: في أنظمة OriginOS / HyperOS / ColorOS وما شابهها، اضغط «التشغيل التلقائي والبطارية» في الأسفل واسمح لـ SIM Air بالتشغيل التلقائي واستخدام البطارية في الخلفية دون قيود.",
                AppMeta.APP_NAME, guardedSb.toString(), lastStr,
                notifOk ? L.t("On", "مفعّل")
                        : L.t("Off (grant it to get restore reminders after a reboot)",
                                "غير مفعّل (امنحه لتلقّي تذكيرات الاستعادة بعد إعادة التشغيل)"));

        final Dialog dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(activity);
        L.applyDirection(root);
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
        titleTv.setText(L.t("Reboot auto-restore engine", "محرك الاستعادة التلقائية بعد إعادة التشغيل"));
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

        // First quick-action row: auto-start settings + notification permission
        LinearLayout quickRow = new LinearLayout(activity);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrLp.bottomMargin = UiKit.dp(activity, 8);

        TextView appSettingsBtn = makePill(activity, pal, L.t("Auto-start & battery", "التشغيل التلقائي والبطارية"), pal.textPrimary, pal.surfaceAlt);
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
        asLp.setMarginEnd(UiKit.dp(activity, 8));
        quickRow.addView(appSettingsBtn, asLp);

        if (!notifOk && Build.VERSION.SDK_INT >= 33 && onRequestNotifPerm != null) {
            TextView notifBtn = makePill(activity, pal, L.t("Allow notifications", "السماح بالإشعارات"), pal.accentText, pal.accentSoft);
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
            TextView nowBtn = makePill(activity, pal, L.t("Check & restore now", "الفحص والاستعادة الآن"), pal.accentText, pal.accentSoft);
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

        TextView okBtn = makePill(activity, pal, L.t("Got it", "فهمت"), 0xFFFFFFFF, pal.accent);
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
