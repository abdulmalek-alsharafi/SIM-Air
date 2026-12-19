package com.simair.app.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.text.TextUtils;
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
import android.widget.Toast;
import com.simair.app.core.AppMeta;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.priv.PrivClient;
import com.simair.app.i18n.L;
import com.simair.app.priv.PrivMode;

/**
 * Apple HIG style privilege-engine and channel management sheet:
 * switch live between Smart Auto / Native Root / Shizuku (no Root),
 * with one-tap Root self-check authorization and Shizuku quick grant.
 */
public final class PrivModeSheet {

    public interface Callback {
        void onModeSelected(PrivMode mode);
        void onTestRootClicked();
        void onActionShizukuClicked();
    }

    private PrivModeSheet() {}

    public static void show(
            final Context context,
            final PrivClient.ChannelStatus status,
            final Callback callback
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
        final int sheetH = (int) (screenH * 0.78f);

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
        titleTv.setText(L.t("Privilege engine & Root mode", "محرك الصلاحيات ووضع Root"));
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
        body.setPadding(UiKit.dp(context, 18), UiKit.dp(context, 4), UiKit.dp(context, 18), UiKit.dp(context, 28));
        sv.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. Live channel status card
        body.addView(makeSectionLabel(context, pal, L.t("Live channel diagnostics", "تشخيص القناة المباشر"), 4));

        LinearLayout statCard = new LinearLayout(context);
        statCard.setOrientation(LinearLayout.VERTICAL);
        statCard.setBackground(UiKit.appleCard(context, pal));

        String activeText = status.isRootActive()
                ? L.t("Native Root (UID 0 direct)", "Root الأصلي (UID 0 مباشر)")
                : (status.isShizukuActive()
                        ? L.t("Shizuku (privilege without reboot)", "Shizuku (صلاحيات دون إعادة تشغيل)")
                        : L.t("Not ready yet", "غير جاهز بعد"));
        addSpecRow(context, pal, statCard, L.t("Active channel", "القناة الفعّالة"), activeText,
                status.isReady() ? pal.ok : pal.err, true);

        statCard.addView(UiKit.makeHairline(context, pal, 16));

        String rootText;
        int rootColor;
        if (status.rootGranted) {
            rootText = status.rootLabel.isEmpty()
                    ? L.t("Authorized (UID 0)", "مصرّح (UID 0)")
                    : L.f("Authorized \u00b7 %1$s", "مصرّح \u00b7 %1$s", status.rootLabel);
            rootColor = pal.ok;
        } else if (status.suBinaryPresent) {
            rootText = status.rootLabel.isEmpty()
                    ? L.t("Root environment detected (not authorized)", "تم اكتشاف بيئة Root (غير مصرّح)")
                    : L.f("%1$s detected (authorization pending)", "تم اكتشاف %1$s (بانتظار التصريح)", status.rootLabel);
            rootColor = pal.warn;
        } else {
            rootText = L.t("No Root detected", "لم يتم اكتشاف Root");
            rootColor = pal.textHint;
        }
        addSpecRow(context, pal, statCard, L.t("Native Root (su)", "Root الأصلي (su)"), rootText, rootColor, false);

        statCard.addView(UiKit.makeHairline(context, pal, 16));

        String shizukuText;
        int shizukuColor;
        if (status.shizukuBinderReady && status.shizukuGranted) {
            shizukuText = L.t("Connected & authorized", "متصل ومصرّح");
            shizukuColor = pal.ok;
        } else if (status.shizukuBinderReady) {
            shizukuText = L.t("Service running (authorization pending)", "الخدمة تعمل (بانتظار التصريح)");
            shizukuColor = pal.warn;
        } else {
            shizukuText = L.t("Not started or not installed", "غير مشغّل أو غير مثبّت");
            shizukuColor = pal.textHint;
        }
        addSpecRow(context, pal, statCard, L.t("Shizuku service", "خدمة Shizuku"), shizukuText, shizukuColor, false);
        body.addView(statCard);

        // 2. Privilege mode list
        body.addView(makeSectionLabel(context, pal, L.t("Choose privilege mode", "اختر وضع الصلاحيات"), 18));

        LinearLayout modeCard = new LinearLayout(context);
        modeCard.setOrientation(LinearLayout.VERTICAL);
        modeCard.setBackground(UiKit.appleCard(context, pal));

        PrivMode[] modes = PrivMode.values();
        for (int i = 0; i < modes.length; i++) {
            final PrivMode mode = modes[i];
            if (i > 0) {
                modeCard.addView(UiKit.makeHairline(context, pal, 58));
            }
            boolean isSelected = (mode == status.selectedMode);

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(context, 60));
            row.setPaddingRelative(UiKit.dp(context, 15), UiKit.dp(context, 11), UiKit.dp(context, 16), UiKit.dp(context, 11));
            float topR = (i == 0) ? pal.cardRadiusDp : 0f;
            float botR = (i == modes.length - 1) ? pal.cardRadiusDp : 0f;
            row.setBackground(UiKit.rippleInsetRow(context, pal, topR, botR));

            int badgeColor = mode == PrivMode.ROOT ? 0xFF34C759
                    : (mode == PrivMode.SHIZUKU ? 0xFF5856D6 : pal.accent);
            AppleIcons.Kind badgeIcon = mode == PrivMode.ROOT ? AppleIcons.Kind.TERMINAL_ROOT
                    : (mode == PrivMode.SHIZUKU ? AppleIcons.Kind.SHIELD : AppleIcons.Kind.BOLT);
            FrameLayout badge = AppleIcons.squircleBadge(context, badgeColor, badgeIcon, 0xFFFFFFFF, 32, 8.5f);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32));
            bLp.setMarginEnd(UiKit.dp(context, 13));
            row.addView(badge, bLp);

            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView nameTv = new TextView(context);
            String title = modeTitle(mode);
            nameTv.setText(title);
            nameTv.setTextSize(15f);
            nameTv.setTypeface(Typeface.create("sans-serif-medium", isSelected ? Typeface.BOLD : Typeface.NORMAL));
            nameTv.setTextColor(isSelected ? pal.accentText : pal.textPrimary);
            texts.addView(nameTv);

            TextView subTv = new TextView(context);
            subTv.setText(modeDesc(mode));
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
                    OriginBackupStore.setPrivMode(context, mode);
                    dismiss.run();
                    if (callback != null) {
                        v.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                callback.onModeSelected(mode);
                            }
                        }, 180);
                    }
                }
            });
            modeCard.addView(row);
        }
        body.addView(modeCard);

        TextView noteTv = new TextView(context);
        noteTv.setText(L.t("Native Root works with Magisk / Kitsune / KernelSU / SukiSU / APatch: with KernelSU or APatch, first tick SIM Air manually under Superuser in the manager; with Magisk, do not add this app to the DenyList.",
                "يعمل Root الأصلي مع Magisk / Kitsune / KernelSU / SukiSU / APatch: مع KernelSU أو APatch ضع علامة على SIM Air يدوياً أولاً ضمن «المستخدم الخارق» في المدير؛ ومع Magisk لا تضف هذا التطبيق إلى قائمة الاستبعاد (DenyList)."));
        noteTv.setTextSize(12f);
        noteTv.setTextColor(pal.textHint);
        noteTv.setLineSpacing(UiKit.dp(context, 2.5f), 1f);
        noteTv.setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 14));
        body.addView(noteTv);

        // 2.5 Shevery repository card when no Shizuku permission is detected
        if (!status.shizukuGranted) {
            LinearLayout sheveryCard = new LinearLayout(context);
            sheveryCard.setOrientation(LinearLayout.HORIZONTAL);
            sheveryCard.setGravity(Gravity.CENTER_VERTICAL);
            sheveryCard.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12));
            sheveryCard.setBackground(UiKit.rippleRoundRect(
                    context,
                    pal.surface,
                    pal.ripple,
                    pal.cardRadiusDp,
                    UiKit.withAlpha(0xFF5856D6, pal.dark ? 0x66 : 0x38),
                    0.85f));

            FrameLayout shBadge = AppleIcons.squircleBadge(context, 0xFF5856D6, AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 34, 9.5f);
            LinearLayout.LayoutParams shbLp = new LinearLayout.LayoutParams(UiKit.dp(context, 34), UiKit.dp(context, 34));
            shbLp.setMarginEnd(UiKit.dp(context, 12));
            sheveryCard.addView(shBadge, shbLp);

            LinearLayout shTexts = new LinearLayout(context);
            shTexts.setOrientation(LinearLayout.VERTICAL);

            TextView shTitle = new TextView(context);
            shTitle.setText(L.t("No Shizuku? Get Shevery", "لا يوجد Shizuku؟ احصل على Shevery"));
            shTitle.setTextSize(14f);
            shTitle.setSingleLine(true);
            shTitle.setEllipsize(TextUtils.TruncateAt.END);
            shTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            shTitle.setTextColor(pal.textPrimary);
            shTexts.addView(shTitle);

            TextView shSub = new TextView(context);
            shSub.setText(L.f("%1$s \u00b7 enhanced Shizuku fork", "%1$s \u00b7 نسخة Shizuku محسّنة",
                    AppMeta.SHEVERY_REPO_SHORT));
            shSub.setTextSize(11.8f);
            shSub.setSingleLine(true);
            shSub.setEllipsize(TextUtils.TruncateAt.END);
            shSub.setTextColor(pal.textSecondary);
            LinearLayout.LayoutParams shsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shsLp.topMargin = UiKit.dp(context, 2);
            shTexts.addView(shSub, shsLp);
            sheveryCard.addView(shTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView goPill = new TextView(context);
            goPill.setText(L.t("Repo", "المستودع"));
            goPill.setTextSize(12f);
            goPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            goPill.setTextColor(pal.dark ? 0xFF8B89FF : 0xFF5856D6);
            goPill.setPadding(UiKit.dp(context, 10), UiKit.dp(context, 4.5f), UiKit.dp(context, 10), UiKit.dp(context, 4.5f));
            goPill.setBackground(UiKit.roundRect(context, UiKit.withAlpha(0xFF5856D6, pal.dark ? 0x33 : 0x18), 999, 0, 0));
            LinearLayout.LayoutParams gpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gpLp.setMarginStart(UiKit.dp(context, 8));
            sheveryCard.addView(goPill, gpLp);

            UiKit.attachPressBounce(sheveryCard, 0.97f);
            sheveryCard.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    dismiss.run();
                    try {
                        Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(AppMeta.SHEVERY_REPO_URL));
                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(it);
                    } catch (Throwable ignored) {
                        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("Shevery GitHub", AppMeta.SHEVERY_REPO_URL));
                            Toast.makeText(context, L.t("Shevery repository link copied", "تم نسخ رابط مستودع Shevery"), Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            });
            sheveryCard.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Shevery GitHub", AppMeta.SHEVERY_REPO_URL));
                        Toast.makeText(context, L.f("Shevery repository link copied: %1$s",
                                "تم نسخ رابط مستودع Shevery: %1$s", AppMeta.SHEVERY_REPO_URL),
                                Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
            });

            LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            scLp.bottomMargin = UiKit.dp(context, 14);
            body.addView(sheveryCard, scLp);
        }

        // 3. Quick-action button row
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView testRootBtn = new TextView(context);
        testRootBtn.setText(status.rootGranted
                ? L.t("Self-check Root channel", "فحص قناة Root ذاتياً")
                : L.t("Request Root authorization", "طلب تصريح Root"));
        testRootBtn.setTextSize(13.5f);
        testRootBtn.setGravity(Gravity.CENTER);
        testRootBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        testRootBtn.setTextColor(0xFFFFFFFF);
        testRootBtn.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12));
        testRootBtn.setBackground(UiKit.rippleRoundRect(context, pal.ok, 0x33FFFFFF, 16, 0, 0));
        UiKit.attachPressBounce(testRootBtn, 0.95f);
        testRootBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                dismiss.run();
                if (callback != null) {
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            callback.onTestRootClicked();
                        }
                    }, 180);
                }
            }
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.setMarginEnd(UiKit.dp(context, 10));
        btnRow.addView(testRootBtn, rLp);

        TextView shizukuBtn = new TextView(context);
        shizukuBtn.setText(status.shizukuBinderReady && !status.shizukuGranted
                ? L.t("Authorize Shizuku", "تصريح Shizuku")
                : L.t("Open Shizuku", "فتح Shizuku"));
        shizukuBtn.setTextSize(13.5f);
        shizukuBtn.setGravity(Gravity.CENTER);
        shizukuBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shizukuBtn.setTextColor(pal.accentText);
        shizukuBtn.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12));
        shizukuBtn.setBackground(UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 16, 0, 0));
        UiKit.attachPressBounce(shizukuBtn, 0.95f);
        shizukuBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                dismiss.run();
                if (callback != null) {
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            callback.onActionShizukuClicked();
                        }
                    }, 180);
                }
            }
        });
        btnRow.addView(shizukuBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(btnRow);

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

    private static String modeTitle(PrivMode mode) {
        switch (mode) {
            case ROOT:
                return L.t("Native Root mode", "وضع Root الأصلي");
            case SHIZUKU:
                return L.t("Shizuku mode", "وضع Shizuku");
            case AUTO:
            default:
                return L.t("Smart Auto (recommended)", "تلقائي ذكي (موصى به)");
        }
    }

    private static String modeDesc(PrivMode mode) {
        switch (mode) {
            case ROOT:
                return L.t("su + direct UID 0 process, no Shizuku needed",
                        "su + عملية UID 0 مباشرة، دون حاجة إلى Shizuku");
            case SHIZUKU:
                return L.t("No-Root channel via wireless debugging / ADB instrumentation",
                        "قناة بلا Root عبر التصحيح اللاسلكي / أدوات ADB");
            case AUTO:
            default:
                return L.t("Auto-detects the Shizuku and native Root channels",
                        "يكتشف تلقائياً قناتي Shizuku وRoot الأصلي");
        }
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
        vLp.setMarginStart(UiKit.dp(ctx, 12));
        row.addView(vTv, vLp);

        card.addView(row);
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
