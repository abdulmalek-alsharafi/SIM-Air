package com.simair.app.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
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
import com.simair.app.core.AppMeta;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.core.UpdateChecker;
import com.simair.app.i18n.L;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Apple HIG style changelog and GitHub update-check components:
 * 1) showWhatsNewDialog: centered changelog card on first launch after an
 *    update (shown once per version);
 * 2) showNewVersionDialog: update reminder when GitHub has a new version;
 * 3) showUpdateCenterSheet: full changelog & update-check bottom sheet
 *    (manual check, auto-check switch, browse every version's notes).
 * Fetched release-notes bodies are shown as-is; only surrounding UI is
 * localized here.
 */
public final class UpdateSheet {

    public interface UpdateActionCallback {
        void onCheckNowClicked();
        void onOpenDownloadUrl(String url);
        void onOpenReleasesPage(String url);
        void onAutoCheckToggled(boolean enabled);
        void onIgnoreVersion(String version);
    }

    private UpdateSheet() {}

    /**
     * "What's New" changelog dialog on first launch after an update
     * (once per version).
     */
    public static void showWhatsNewDialog(
            final Context context,
            final Runnable onViewFullChangelog,
            final Runnable onClosed
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        List<UpdateChecker.ChangelogEntry> all = UpdateChecker.getLocalChangelog();
        UpdateChecker.ChangelogEntry cur = all.isEmpty() ? null : all.get(0);

        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final boolean[] notifiedClose = {false};
        final Runnable notifyCloseOnce = new Runnable() {
            @Override
            public void run() {
                if (!notifiedClose[0]) {
                    notifiedClose[0] = true;
                    if (onClosed != null) onClosed.run();
                }
            }
        };
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                notifyCloseOnce.run();
            }
        });

        FrameLayout root = new FrameLayout(context);
        L.applyDirection(root);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0xA6000000 : 0x5E000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(context, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.7f));
        card.setPadding(UiKit.dp(context, 22), UiKit.dp(context, 22), UiKit.dp(context, 22), UiKit.dp(context, 18));
        UiKit.applySoftElevation(card, context, pal, 24f);

        // Top icon and version pill
        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconBadge = AppleIcons.squircleBadge(context, pal.accent,
                AppleIcons.Kind.SPARKLE_THEME, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        ibLp.setMarginEnd(UiKit.dp(context, 12));
        topRow.addView(iconBadge, ibLp);

        LinearLayout headerTexts = new LinearLayout(context);
        headerTexts.setOrientation(LinearLayout.VERTICAL);

        TextView pill = new TextView(context);
        pill.setText(L.t("NEW", "جديد") + " \u00b7 v" + AppMeta.VERSION_NAME
                + (cur != null && !cur.date.isEmpty() ? ("  " + cur.date) : ""));
        pill.setTextSize(11f);
        pill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pill.setTextColor(pal.accentText);
        pill.setPadding(UiKit.dp(context, 8), UiKit.dp(context, 2.5f), UiKit.dp(context, 8), UiKit.dp(context, 2.5f));
        pill.setBackground(UiKit.roundRect(context, pal.accentSoft, 999, 0, 0));
        headerTexts.addView(pill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titleTv = new TextView(context);
        titleTv.setText(L.f("%1$s changelog", "سجلّ تغييرات %1$s", AppMeta.APP_NAME));
        titleTv.setTextSize(19f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        LinearLayout.LayoutParams ttLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttLp.topMargin = UiKit.dp(context, 4);
        headerTexts.addView(titleTv, ttLp);

        topRow.addView(headerTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(topRow);

        View div = UiKit.makeHairline(context, pal, 0);
        LinearLayout.LayoutParams dvLp = (LinearLayout.LayoutParams) div.getLayoutParams();
        dvLp.topMargin = UiKit.dp(context, 14);
        dvLp.bottomMargin = UiKit.dp(context, 12);
        card.addView(div);

        // Highlights of this update
        ScrollView sv = new ScrollView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int sh = getResources().getDisplayMetrics().heightPixels;
                int maxH = Math.max(UiKit.dp(context, 140),
                        Math.min((int) (sh * 0.44f), sh - UiKit.dp(context, 250)));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout listBox = new LinearLayout(context);
        listBox.setOrientation(LinearLayout.VERTICAL);

        // 3.0 first-open notice: renamed app/package, delete the old version
        if (AppMeta.VERSION_NAME.startsWith("3.0")) {
            LinearLayout noticeBox = new LinearLayout(context);
            noticeBox.setOrientation(LinearLayout.VERTICAL);
            noticeBox.setPadding(UiKit.dp(context, 13), UiKit.dp(context, 11), UiKit.dp(context, 13), UiKit.dp(context, 11));
            noticeBox.setBackground(UiKit.roundRect(
                    context, pal.warnSoft, 15,
                    UiKit.withAlpha(pal.warn, pal.dark ? 0x66 : 0x45), 0.85f));

            LinearLayout nHead = new LinearLayout(context);
            nHead.setOrientation(LinearLayout.HORIZONTAL);
            nHead.setGravity(Gravity.CENTER_VERTICAL);

            ImageView warnIv = new ImageView(context);
            warnIv.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.WARN_TRIANGLE, pal.warn, 15.5f, 2.0f));
            LinearLayout.LayoutParams wiLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wiLp.setMarginEnd(UiKit.dp(context, 7));
            nHead.addView(warnIv, wiLp);

            TextView nTitle = new TextView(context);
            nTitle.setText(L.t("Important \u00b7 please delete the old version manually",
                    "تنبيه مهم \u00b7 يرجى حذف الإصدار القديم يدوياً"));
            nTitle.setTextSize(13.5f);
            nTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            nTitle.setTextColor(pal.warn);
            nHead.addView(nTitle);
            noticeBox.addView(nHead);

            TextView nBody = new TextView(context);
            nBody.setText(L.t("In version 3.0 both the app name and package name changed, so it will not overwrite the old version automatically. To avoid dual-version conflicts or background auto-restore interference, please uninstall the old version from your phone manually.",
                    "في الإصدار 3.0 تغيّر اسم التطبيق واسم الحزمة معاً، فلن يحلّ محل الإصدار القديم تلقائياً. ولتجنّب تعارض الإصدارين أو تداخل الاستعادة التلقائية في الخلفية، يرجى إلغاء تثبيت الإصدار القديم من هاتفك يدوياً."));
            nBody.setTextSize(12.6f);
            nBody.setLineSpacing(UiKit.dp(context, 2.8f), 1f);
            nBody.setTextColor(pal.textPrimary);
            LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nbLp.topMargin = UiKit.dp(context, 5);
            noticeBox.addView(nBody, nbLp);

            LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            boxLp.bottomMargin = UiKit.dp(context, 12);
            listBox.addView(noticeBox, boxLp);
        }

        if (cur != null && cur.getItems() != null) {
            for (int i = 0; i < cur.getItems().size(); i++) {
                LinearLayout itemRow = new LinearLayout(context);
                itemRow.setOrientation(LinearLayout.HORIZONTAL);
                itemRow.setGravity(Gravity.TOP);
                LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) irLp.topMargin = UiKit.dp(context, 10);

                TextView numTv = new TextView(context);
                numTv.setText(String.valueOf(i + 1));
                numTv.setTextSize(11f);
                numTv.setGravity(Gravity.CENTER);
                numTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                numTv.setTextColor(pal.accentText);
                numTv.setBackground(UiKit.roundRect(context, pal.accentSoft, 999, 0, 0));
                LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(UiKit.dp(context, 20), UiKit.dp(context, 20));
                nLp.setMarginEnd(UiKit.dp(context, 10));
                nLp.topMargin = UiKit.dp(context, 1);
                itemRow.addView(numTv, nLp);

                TextView txt = new TextView(context);
                txt.setText(cur.getItems().get(i));
                txt.setTextSize(13.5f);
                txt.setLineSpacing(UiKit.dp(context, 3), 1f);
                txt.setTextColor(pal.textPrimary);
                itemRow.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                listBox.addView(itemRow, irLp);
            }
        }
        sv.addView(listBox);

        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.bottomMargin = UiKit.dp(context, 16);
        card.addView(sv, svLp);

        TextView tipTv = new TextView(context);
        tipTv.setText(L.t("This notice appears only on first launch after each update; you can view it anytime later under System & About \u2192 Changelog.",
                "يظهر هذا التنبيه فقط عند أول تشغيل بعد كل تحديث؛ ويمكنك عرضه لاحقاً في أي وقت من «النظام وحول التطبيق \u2190 سجلّ التغييرات»."));
        tipTv.setTextSize(11.5f);
        tipTv.setTextColor(pal.textHint);
        tipTv.setLineSpacing(UiKit.dp(context, 2), 1f);
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tpLp.bottomMargin = UiKit.dp(context, 14);
        card.addView(tipTv, tpLp);

        // Bottom button row
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView historyBtn = new TextView(context);
        historyBtn.setText(L.t("Full changelog", "سجلّ التغييرات الكامل"));
        historyBtn.setTextSize(14f);
        historyBtn.setGravity(Gravity.CENTER);
        historyBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        historyBtn.setTextColor(pal.textPrimary);
        historyBtn.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 11.5f), UiKit.dp(context, 14), UiKit.dp(context, 11.5f));
        historyBtn.setBackground(UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 16, 0, 0));
        UiKit.attachPressBounce(historyBtn, 0.95f);
        historyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                notifiedClose[0] = true;
                try { dialog.dismiss(); } catch (Throwable ignored) {}
                if (onViewFullChangelog != null) onViewFullChangelog.run();
            }
        });
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f);
        hLp.setMarginEnd(UiKit.dp(context, 10));
        btnRow.addView(historyBtn, hLp);

        TextView startBtn = new TextView(context);
        startBtn.setText(L.t("Get started", "ابدأ الاستخدام"));
        startBtn.setTextSize(14.5f);
        startBtn.setGravity(Gravity.CENTER);
        startBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        startBtn.setTextColor(0xFFFFFFFF);
        startBtn.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 11.5f), UiKit.dp(context, 16), UiKit.dp(context, 11.5f));
        startBtn.setBackground(UiKit.primaryGradientPill(context, pal));
        UiKit.attachPressBounce(startBtn, 0.95f);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                try { dialog.dismiss(); } catch (Throwable ignored) {}
            }
        });
        btnRow.addView(startBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f));
        card.addView(btnRow);

        int maxW = Math.min(UiKit.dp(context, 380),
                context.getResources().getDisplayMetrics().widthPixels - UiKit.dp(context, 36));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try { dialog.dismiss(); } catch (Throwable ignored) {}
            }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, context, 22);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(200).start();
        card.setScaleX(0.90f);
        card.setScaleY(0.90f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(280)
                .setInterpolator(new PathInterpolator(0.22f, 1.08f, 0.36f, 1f)).start();
    }

    /**
     * Centered upgrade reminder shown when GitHub has a new version.
     */
    public static void showNewVersionDialog(
            final Context context,
            final UpdateChecker.CheckResult res,
            final UpdateActionCallback callback
    ) {
        if (res == null || !res.hasUpdate) return;
        final UiKit.Palette pal = UiKit.palette(context);

        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        L.applyDirection(root);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0xA6000000 : 0x5E000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(context, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.7f));
        card.setPadding(UiKit.dp(context, 22), UiKit.dp(context, 22), UiKit.dp(context, 22), UiKit.dp(context, 18));
        UiKit.applySoftElevation(card, context, pal, 24f);

        // Top icon and version comparison
        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconBadge = AppleIcons.squircleBadge(context, pal.ok,
                AppleIcons.Kind.UPDATE_ARROW, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        ibLp.setMarginEnd(UiKit.dp(context, 12));
        topRow.addView(iconBadge, ibLp);

        LinearLayout headerTexts = new LinearLayout(context);
        headerTexts.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText(L.t("New GitHub version available", "يتوفر إصدار جديد على GitHub"));
        titleTv.setTextSize(18.5f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        headerTexts.addView(titleTv);

        String sizeInfo = res.apkSizeBytes > 0 ? (" · " + formatSize(res.apkSizeBytes)) : "";
        String dateInfo = !res.publishedDate.isEmpty() ? (" · " + res.publishedDate) : "";
        TextView verTv = new TextView(context);
        verTv.setText("v" + res.currentVersion + (L.isRtl() ? "  \u2190  " : "  \u2192  ")
                + "v" + res.latestVersion + sizeInfo + dateInfo);
        verTv.setTextSize(12.5f);
        verTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        verTv.setTextColor(pal.ok);
        LinearLayout.LayoutParams vtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vtLp.topMargin = UiKit.dp(context, 3);
        headerTexts.addView(verTv, vtLp);

        topRow.addView(headerTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(topRow);

        View div = UiKit.makeHairline(context, pal, 0);
        LinearLayout.LayoutParams dvLp = (LinearLayout.LayoutParams) div.getLayoutParams();
        dvLp.topMargin = UiKit.dp(context, 14);
        dvLp.bottomMargin = UiKit.dp(context, 12);
        card.addView(div);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        TextView notesTv = new TextView(context);
        notesTv.setText(res.releaseNotes.isEmpty()
                ? L.f("SIM Air v%1$s has been released on GitHub. Update to get the latest features and fixes.",
                        "صدر SIM Air v%1$s على GitHub. حدّث للحصول على أحدث المزايا والإصلاحات.",
                        res.latestVersion)
                : res.releaseNotes);
        notesTv.setTextSize(13.2f);
        notesTv.setLineSpacing(UiKit.dp(context, 3.2f), 1f);
        notesTv.setTextColor(pal.textSecondary);
        sv.addView(notesTv);

        int maxBodyH = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.36f);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.bottomMargin = UiKit.dp(context, 16);
        card.addView(sv, svLp);
        sv.post(new Runnable() {
            @Override
            public void run() {
                if (sv.getHeight() > maxBodyH) {
                    ViewGroup.LayoutParams lp = sv.getLayoutParams();
                    lp.height = maxBodyH;
                    sv.setLayoutParams(lp);
                }
            }
        });

        // Primary download button
        TextView downloadBtn = new TextView(context);
        downloadBtn.setText(L.f("Download v%1$s APK now", "تنزيل APK الإصدار v%1$s الآن", res.latestVersion));
        downloadBtn.setTextSize(15f);
        downloadBtn.setGravity(Gravity.CENTER);
        downloadBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        downloadBtn.setTextColor(0xFFFFFFFF);
        downloadBtn.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 12.5f), UiKit.dp(context, 16), UiKit.dp(context, 12.5f));
        downloadBtn.setBackground(UiKit.primaryGradientPill(context, pal));
        UiKit.attachPressBounce(downloadBtn, 0.96f);
        downloadBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                try { dialog.dismiss(); } catch (Throwable ignored) {}
                if (callback != null) callback.onOpenDownloadUrl(res.preferredDownloadUrl());
            }
        });
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.bottomMargin = UiKit.dp(context, 10);
        card.addView(downloadBtn, dlLp);

        // Secondary row: ignore this version | remind later
        LinearLayout subRow = new LinearLayout(context);
        subRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView ignoreBtn = new TextView(context);
        ignoreBtn.setText(L.t("Ignore this version", "تجاهل هذا الإصدار"));
        ignoreBtn.setTextSize(13.5f);
        ignoreBtn.setGravity(Gravity.CENTER);
        ignoreBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ignoreBtn.setTextColor(pal.textSecondary);
        ignoreBtn.setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10));
        ignoreBtn.setBackground(UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 14, 0, 0));
        ignoreBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                try { dialog.dismiss(); } catch (Throwable ignored) {}
                if (callback != null) callback.onIgnoreVersion(res.latestVersion);
            }
        });
        LinearLayout.LayoutParams igLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        igLp.setMarginEnd(UiKit.dp(context, 8));
        subRow.addView(ignoreBtn, igLp);

        TextView laterBtn = new TextView(context);
        laterBtn.setText(L.t("Remind me later", "ذكّرني لاحقاً"));
        laterBtn.setTextSize(13.5f);
        laterBtn.setGravity(Gravity.CENTER);
        laterBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        laterBtn.setTextColor(pal.accentText);
        laterBtn.setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10));
        laterBtn.setBackground(UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 14, 0, 0));
        laterBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try { dialog.dismiss(); } catch (Throwable ignored) {}
            }
        });
        subRow.addView(laterBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(subRow);

        int maxW = Math.min(UiKit.dp(context, 382),
                context.getResources().getDisplayMetrics().widthPixels - UiKit.dp(context, 34));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try { dialog.dismiss(); } catch (Throwable ignored) {}
            }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, context, 22);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(200).start();
        card.setScaleX(0.90f);
        card.setScaleY(0.90f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(280)
                .setInterpolator(new PathInterpolator(0.22f, 1.08f, 0.36f, 1f)).start();
    }

    /**
     * Full changelog & update-check bottom sheet.
     */
    public static void showUpdateCenterSheet(
            final Context context,
            final UpdateChecker.CheckResult latestResult,
            final UpdateActionCallback callback
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final FrameLayout root = new FrameLayout(context);
        L.applyDirection(root);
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

        // Top handle and title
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
        titleTv.setText(L.t("Changelog & update check", "سجلّ التغييرات وفحص التحديث"));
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

        // Drag down to dismiss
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
        body.setPadding(UiKit.dp(context, 18), UiKit.dp(context, 4), UiKit.dp(context, 18), UiKit.dp(context, 30));
        sv.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. GitHub version-check card
        body.addView(makeSectionLabel(context, pal, L.t("GitHub version check", "فحص إصدار GitHub"), 4));

        LinearLayout statusCard = new LinearLayout(context);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setBackground(UiKit.appleCard(context, pal));
        statusCard.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 15), UiKit.dp(context, 16), UiKit.dp(context, 15));

        LinearLayout verRow = new LinearLayout(context);
        verRow.setOrientation(LinearLayout.HORIZONTAL);
        verRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout verLeft = new LinearLayout(context);
        verLeft.setOrientation(LinearLayout.VERTICAL);

        TextView curVerTv = new TextView(context);
        curVerTv.setText(AppMeta.APP_NAME + " v" + AppMeta.VERSION_NAME);
        curVerTv.setTextSize(16.5f);
        curVerTv.setTypeface(UiKit.boldTypeface(700));
        curVerTv.setTextColor(pal.textPrimary);
        verLeft.addView(curVerTv);

        long lastCheckMs = OriginBackupStore.getLastUpdateCheckTime(context);
        String checkSub;
        int badgeColor;
        int badgeBg;
        String badgeText;
        if (latestResult != null && latestResult.ok && latestResult.hasUpdate) {
            checkSub = L.f("Version v%1$s is available on GitHub",
                    "الإصدار v%1$s متاح على GitHub", latestResult.latestVersion);
            badgeText = L.t("Update available", "تحديث متاح");
            badgeColor = pal.ok;
            badgeBg = pal.okSoft;
        } else if (latestResult != null && latestResult.ok) {
            checkSub = L.f("Connected to GitHub (%1$s) \u00b7 you are on the latest version",
                    "متصل بـ GitHub (%1$s) \u00b7 أنت على أحدث إصدار", latestResult.sourceChannel);
            badgeText = L.t("Up to date", "محدّث");
            badgeColor = pal.accentText;
            badgeBg = pal.accentSoft;
        } else if (latestResult != null && !latestResult.ok && !latestResult.errorMsg.isEmpty()) {
            checkSub = L.f("Last check failed: %1$s", "فشل آخر فحص: %1$s", latestResult.errorMsg);
            badgeText = L.t("Check failed", "فشل الفحص");
            badgeColor = pal.warn;
            badgeBg = pal.warnSoft;
        } else if (lastCheckMs > 0L) {
            checkSub = L.f("Last checked: %1$s", "آخر فحص: %1$s",
                    new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(lastCheckMs)));
            badgeText = "v" + AppMeta.VERSION_NAME;
            badgeColor = pal.textSecondary;
            badgeBg = pal.surfaceAlt;
        } else {
            checkSub = L.f("Source: %1$s", "المصدر: %1$s", AppMeta.GITHUB_REPO_SHORT);
            badgeText = L.t("Not checked", "لم يُفحص");
            badgeColor = pal.textSecondary;
            badgeBg = pal.surfaceAlt;
        }

        TextView subTv = new TextView(context);
        subTv.setText(checkSub);
        subTv.setTextSize(12.2f);
        subTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(context, 3);
        verLeft.addView(subTv, sLp);
        verRow.addView(verLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(context);
        badge.setText(badgeText);
        badge.setTextSize(11.5f);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        badge.setTextColor(badgeColor);
        badge.setPadding(UiKit.dp(context, 10), UiKit.dp(context, 4.5f), UiKit.dp(context, 10), UiKit.dp(context, 4.5f));
        badge.setBackground(UiKit.roundRect(context, badgeBg, 999, 0, 0));
        verRow.addView(badge);
        statusCard.addView(verRow);

        // Action button row
        LinearLayout actRow = new LinearLayout(context);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = UiKit.dp(context, 14);

        if (latestResult != null && latestResult.ok && latestResult.hasUpdate) {
            TextView dlBtn = new TextView(context);
            dlBtn.setText(L.f("Download v%1$s", "تنزيل v%1$s", latestResult.latestVersion));
            dlBtn.setTextSize(13.5f);
            dlBtn.setGravity(Gravity.CENTER);
            dlBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            dlBtn.setTextColor(0xFFFFFFFF);
            dlBtn.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 10.5f), UiKit.dp(context, 14), UiKit.dp(context, 10.5f));
            dlBtn.setBackground(UiKit.primaryGradientPill(context, pal));
            UiKit.attachPressBounce(dlBtn, 0.95f);
            dlBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    dismiss.run();
                    if (callback != null) callback.onOpenDownloadUrl(latestResult.preferredDownloadUrl());
                }
            });
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            dLp.setMarginEnd(UiKit.dp(context, 8));
            actRow.addView(dlBtn, dLp);
        }

        TextView checkBtn = new TextView(context);
        checkBtn.setText(L.t("Check GitHub for updates", "فحص تحديثات GitHub"));
        checkBtn.setTextSize(13.5f);
        checkBtn.setGravity(Gravity.CENTER);
        checkBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        boolean hasUpdate = latestResult != null && latestResult.ok && latestResult.hasUpdate;
        checkBtn.setTextColor(hasUpdate ? pal.accentText : 0xFFFFFFFF);
        checkBtn.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 10.5f), UiKit.dp(context, 14), UiKit.dp(context, 10.5f));
        checkBtn.setBackground(hasUpdate
                ? UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 16, 0, 0)
                : UiKit.primaryGradientPill(context, pal));
        UiKit.attachPressBounce(checkBtn, 0.95f);
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                dismiss.run();
                if (callback != null) {
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            callback.onCheckNowClicked();
                        }
                    }, 180);
                }
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (!hasUpdate) cLp.setMarginEnd(UiKit.dp(context, 8));
        actRow.addView(checkBtn, cLp);

        if (!hasUpdate) {
            TextView relBtn = new TextView(context);
            relBtn.setText(L.t("GitHub Releases", "إصدارات GitHub"));
            relBtn.setTextSize(13.5f);
            relBtn.setGravity(Gravity.CENTER);
            relBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            relBtn.setTextColor(pal.accentText);
            relBtn.setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10.5f), UiKit.dp(context, 12), UiKit.dp(context, 10.5f));
            relBtn.setBackground(UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 16, 0, 0));
            UiKit.attachPressBounce(relBtn, 0.95f);
            relBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    dismiss.run();
                    String url = (latestResult != null && !latestResult.releasePageUrl.isEmpty())
                            ? latestResult.releasePageUrl : AppMeta.GITHUB_RELEASES_URL;
                    if (callback != null) callback.onOpenReleasesPage(url);
                }
            });
            actRow.addView(relBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        statusCard.addView(actRow, arLp);

        // Auto-check-on-launch switch row
        View sep = UiKit.makeHairline(context, pal, 0);
        LinearLayout.LayoutParams sepLp = (LinearLayout.LayoutParams) sep.getLayoutParams();
        sepLp.topMargin = UiKit.dp(context, 14);
        sepLp.bottomMargin = UiKit.dp(context, 12);
        statusCard.addView(sep);

        LinearLayout swRow = new LinearLayout(context);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout swTexts = new LinearLayout(context);
        swTexts.setOrientation(LinearLayout.VERTICAL);
        TextView swTitle = new TextView(context);
        swTitle.setText(L.t("Check GitHub for updates on launch", "فحص تحديثات GitHub عند التشغيل"));
        swTitle.setTextSize(14.5f);
        swTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        swTitle.setTextColor(pal.textPrimary);
        swTexts.addView(swTitle);

        TextView swSub = new TextView(context);
        swSub.setText(L.t("Silently query GitHub for a new release when the app opens",
                "الاستعلام بصمت من GitHub عن إصدار جديد عند فتح التطبيق"));
        swSub.setTextSize(11.8f);
        swSub.setTextColor(pal.textSecondary);
        swTexts.addView(swSub);
        swRow.addView(swTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        UiKit.AppleSwitchView autoSw = new UiKit.AppleSwitchView(context, pal);
        autoSw.setChecked(OriginBackupStore.isAutoCheckUpdateEnabled(context), false);
        autoSw.setOnCheckedChangeListener(new UiKit.AppleSwitchView.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(UiKit.AppleSwitchView view, boolean isChecked) {
                OriginBackupStore.setAutoCheckUpdateEnabled(context, isChecked);
                if (callback != null) callback.onAutoCheckToggled(isChecked);
            }
        });
        swRow.addView(autoSw);
        statusCard.addView(swRow);
        body.addView(statusCard);

        // 2. Remote release notes pinned on top when a newer version exists
        if (latestResult != null && latestResult.ok && latestResult.hasUpdate) {
            body.addView(makeSectionLabel(context, pal,
                    L.f("Latest GitHub release notes (v%1$s)",
                            "ملاحظات أحدث إصدار على GitHub (v%1$s)", latestResult.latestVersion), 18));
            LinearLayout remoteCard = new LinearLayout(context);
            remoteCard.setOrientation(LinearLayout.VERTICAL);
            remoteCard.setBackground(UiKit.roundRect(context, pal.surface, pal.cardRadiusDp, pal.ok, 1.0f));
            remoteCard.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 14), UiKit.dp(context, 16), UiKit.dp(context, 14));

            TextView remoteBody = new TextView(context);
            remoteBody.setText(latestResult.releaseNotes.isEmpty()
                    ? L.f("v%1$s has been released on GitHub; tap the button above to download the update.",
                            "صدر v%1$s على GitHub؛ اضغط الزر أعلاه لتنزيل التحديث.",
                            latestResult.latestVersion)
                    : latestResult.releaseNotes);
            remoteBody.setTextSize(13f);
            remoteBody.setLineSpacing(UiKit.dp(context, 3), 1f);
            remoteBody.setTextColor(pal.textPrimary);
            remoteCard.addView(remoteBody);
            body.addView(remoteCard);
        }

        // 3. Full version-history changelog timeline
        body.addView(makeSectionLabel(context, pal, L.t("Changelog history", "سجلّ تغييرات الإصدارات"), 18));

        List<UpdateChecker.ChangelogEntry> entries = UpdateChecker.getLocalChangelog();
        for (int idx = 0; idx < entries.size(); idx++) {
            UpdateChecker.ChangelogEntry entry = entries.get(idx);
            LinearLayout logCard = new LinearLayout(context);
            logCard.setOrientation(LinearLayout.VERTICAL);
            logCard.setBackground(UiKit.appleCard(context, pal));
            logCard.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 14), UiKit.dp(context, 16), UiKit.dp(context, 14));
            LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (idx > 0) lcLp.topMargin = UiKit.dp(context, 10);

            LinearLayout head = new LinearLayout(context);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);

            TextView vTv = new TextView(context);
            vTv.setText("v" + entry.version);
            vTv.setTextSize(16f);
            vTv.setTypeface(UiKit.boldTypeface(700));
            vTv.setTextColor(pal.textPrimary);
            head.addView(vTv);

            if (entry.getTag() != null && !entry.getTag().isEmpty()) {
                TextView tagTv = new TextView(context);
                tagTv.setText(entry.getTag());
                tagTv.setTextSize(11f);
                tagTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                boolean isCur = idx == 0;
                tagTv.setTextColor(isCur ? pal.accentText : pal.textSecondary);
                tagTv.setPadding(UiKit.dp(context, 8), UiKit.dp(context, 2.5f), UiKit.dp(context, 8), UiKit.dp(context, 2.5f));
                tagTv.setBackground(UiKit.roundRect(context, isCur ? pal.accentSoft : pal.surfaceAlt, 999, 0, 0));
                LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tgLp.setMarginStart(UiKit.dp(context, 8));
                head.addView(tagTv, tgLp);
            }

            View spacer = new View(context);
            head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            TextView dateTv = new TextView(context);
            dateTv.setText(entry.date);
            dateTv.setTextSize(12f);
            dateTv.setTypeface(Typeface.MONOSPACE);
            dateTv.setTextColor(pal.textHint);
            head.addView(dateTv);
            logCard.addView(head);

            if (entry.getItems() != null) {
                for (int j = 0; j < entry.getItems().size(); j++) {
                    LinearLayout ptRow = new LinearLayout(context);
                    ptRow.setOrientation(LinearLayout.HORIZONTAL);
                    ptRow.setGravity(Gravity.TOP);
                    LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    prLp.topMargin = UiKit.dp(context, j == 0 ? 10 : 6);

                    View dot = new View(context);
                    dot.setBackground(UiKit.circle(idx == 0 ? pal.accent : pal.textHint));
                    LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(UiKit.dp(context, 5.5f), UiKit.dp(context, 5.5f));
                    dtLp.topMargin = UiKit.dp(context, 7);
                    dtLp.setMarginEnd(UiKit.dp(context, 9));
                    ptRow.addView(dot, dtLp);

                    TextView itemTv = new TextView(context);
                    itemTv.setText(entry.getItems().get(j));
                    itemTv.setTextSize(13f);
                    itemTv.setLineSpacing(UiKit.dp(context, 2.8f), 1f);
                    itemTv.setTextColor(pal.textSecondary);
                    ptRow.addView(itemTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    logCard.addView(ptRow, prLp);
                }
            }
            body.addView(logCard, lcLp);
        }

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
        lp.setMarginStart(UiKit.dp(ctx, 10));
        tv.setLayoutParams(lp);
        return tv;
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

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }
}
