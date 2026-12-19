package com.simair.app.ui;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.simair.app.R;
import com.simair.app.core.AppMeta;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * Apple HIG 捐赠支持弹窗：
 * 必须勾选同意捐赠前免责声明后，才会显示合并后的微信/支付宝收款码。
 */
public final class DonateSheet {

    public static final int REQ_WRITE_STORAGE = 1003;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private DonateSheet() {}

    /** 动态自适应限高 ScrollView：展开自动滚动、取消勾选立刻回缩、旋转横竖屏不溢出 */
    private static final class DynamicMaxScrollView extends ScrollView {
        DynamicMaxScrollView(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int screenH = getResources().getDisplayMetrics().heightPixels;
            int reserved = UiKit.dp(getContext(), 210);
            int maxH = Math.max(UiKit.dp(getContext(), 140),
                    Math.min((int) (screenH * 0.60f), screenH - reserved));
            int cappedSpec = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
            super.onMeasure(widthMeasureSpec, cappedSpec);
        }
    }

    public static void show(final Context context) {
        if (context == null) return;
        if (context instanceof Activity) {
            Activity act = (Activity) context;
            if (act.isFinishing() || act.isDestroyed()) return;
        }

        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x5A000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(context, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.65f));
        card.setPadding(UiKit.dp(context, 20), UiKit.dp(context, 20), UiKit.dp(context, 20), UiKit.dp(context, 18));
        UiKit.applySoftElevation(card, context, pal, 24f);

        // 顶部标题栏
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout heartBadge = AppleIcons.squircleBadge(context, 0xFFFF375F,
                AppleIcons.Kind.HEART, 0xFFFFFFFF, 36, 10f);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(UiKit.dp(context, 36), UiKit.dp(context, 36));
        hbLp.rightMargin = UiKit.dp(context, 12);
        headerRow.addView(heartBadge, hbLp);

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText("捐赠支持 " + AppMeta.APP_NAME);
        titleTv.setTextSize(18f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        titleCol.addView(titleTv);

        TextView subTv = new TextView(context);
        subTv.setText("完全免费开源 · 自愿赞赏助力持续维护");
        subTv.setTextSize(12.2f);
        subTv.setTextColor(pal.textSecondary);
        titleCol.addView(subTv);

        headerRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(headerRow);

        // 动态限高可滚动内容区
        final ScrollView sv = new DynamicMaxScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        sv.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. 捐赠前免责声明卡片
        LinearLayout disclaimerBox = new LinearLayout(context);
        disclaimerBox.setOrientation(LinearLayout.VERTICAL);
        disclaimerBox.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12));
        disclaimerBox.setBackground(UiKit.roundRect(
                context, pal.surfaceAlt, 16, pal.hairline, 0.7f));
        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbLp.topMargin = UiKit.dp(context, 14);
        content.addView(disclaimerBox, dbLp);

        TextView discTitle = new TextView(context);
        discTitle.setText("捐赠前免责声明");
        discTitle.setTextSize(13.5f);
        discTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        discTitle.setTextColor(pal.textPrimary);
        disclaimerBox.addView(discTitle);

        TextView discBody = new TextView(context);
        discBody.setText(
                "1. " + AppMeta.APP_NAME + " 为完全免费开源软件，所有功能均无任何限制，捐赠不会解锁任何隐藏功能或特权。\n"
                + "2. 捐赠完全出于您个人自愿，仅用于鼓励与支持开发者业余维护，不构成商品买卖、付费授权、定制开发或任何形式的售后义务。\n"
                + "3. 捐赠款项一经支付视为无偿赠与，不支持退还；请未成年人及无独立经济来源者切勿捐赠，请理性量力而行。"
        );
        discBody.setTextSize(12.2f);
        discBody.setLineSpacing(UiKit.dp(context, 3f), 1f);
        discBody.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams dbyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbyLp.topMargin = UiKit.dp(context, 6);
        disclaimerBox.addView(discBody, dbyLp);

        // 2. 必须勾选同意行
        final boolean[] agreed = {false};

        final LinearLayout agreeRow = new LinearLayout(context);
        agreeRow.setOrientation(LinearLayout.HORIZONTAL);
        agreeRow.setGravity(Gravity.CENTER_VERTICAL);
        agreeRow.setPadding(UiKit.dp(context, 12), UiKit.dp(context, 11), UiKit.dp(context, 12), UiKit.dp(context, 11));
        agreeRow.setBackground(UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 14, pal.hairline, 0.7f));
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = UiKit.dp(context, 10);
        content.addView(agreeRow, arLp);

        final FrameLayout checkBox = new FrameLayout(context);
        int cbSz = UiKit.dp(context, 22);
        checkBox.setBackground(UiKit.roundRect(context, Color.TRANSPARENT, 7, pal.textSecondary, 1.5f));
        final ImageView checkMark = new ImageView(context);
        checkMark.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.CHECK, 0xFFFFFFFF, 13.5f, 2.3f));
        checkMark.setVisibility(View.INVISIBLE);
        checkBox.addView(checkMark, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(cbSz, cbSz);
        cbLp.rightMargin = UiKit.dp(context, 10);
        agreeRow.addView(checkBox, cbLp);

        TextView agreeTv = new TextView(context);
        agreeTv.setText("我已仔细阅读并同意上述免责声明，系本人自愿无偿捐赠");
        agreeTv.setTextSize(12.6f);
        agreeTv.setLineSpacing(UiKit.dp(context, 2f), 1f);
        agreeTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        agreeTv.setTextColor(pal.textPrimary);
        agreeRow.addView(agreeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 3. 未勾选时的锁定提示条（高对比度 textSecondary）
        final TextView lockedHint = new TextView(context);
        lockedHint.setText("勾选上方免责声明后将显示微信 / 支付宝收款码");
        lockedHint.setTextSize(12.2f);
        lockedHint.setGravity(Gravity.CENTER);
        lockedHint.setTextColor(pal.textSecondary);
        lockedHint.setPadding(UiKit.dp(context, 12), UiKit.dp(context, 16), UiKit.dp(context, 12), UiKit.dp(context, 16));
        lockedHint.setBackground(UiKit.roundRect(context, pal.surfaceAlt, 16, pal.hairline, 0.6f));
        LinearLayout.LayoutParams lhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lhLp.topMargin = UiKit.dp(context, 12);
        content.addView(lockedHint, lhLp);

        // 4. 勾选后才显示的合并双收款码区域（默认 GONE 严格隐藏）
        final LinearLayout qrSection = new LinearLayout(context);
        qrSection.setOrientation(LinearLayout.VERTICAL);
        qrSection.setVisibility(View.GONE);
        LinearLayout.LayoutParams qsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qsLp.topMargin = UiKit.dp(context, 12);
        content.addView(qrSection, qsLp);

        final ImageView qrImg = new ImageView(context);
        qrImg.setImageResource(R.drawable.donate_qr_combined);
        qrImg.setAdjustViewBounds(true);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        final float qrRadiusPx = UiKit.dp(context, 16);
        qrImg.setClipToOutline(true);
        qrImg.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), qrRadiusPx);
            }
        });
        qrSection.addView(qrImg, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView scanTip = new TextView(context);
        scanTip.setText("左：微信支付  ·  右：支付宝\n可使用另一台设备扫码，或保存到相册后在微信 / 支付宝扫一扫中选取");
        scanTip.setTextSize(11.6f);
        scanTip.setGravity(Gravity.CENTER);
        scanTip.setLineSpacing(UiKit.dp(context, 2.5f), 1f);
        scanTip.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = UiKit.dp(context, 10);
        qrSection.addView(scanTip, stLp);

        final boolean[] saving = {false};
        final TextView saveBtn = new TextView(context);
        saveBtn.setText("保存收款码到相册");
        saveBtn.setTextSize(13.5f);
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        saveBtn.setTextColor(pal.accentText);
        saveBtn.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 10), UiKit.dp(context, 14), UiKit.dp(context, 10));
        saveBtn.setBackground(UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 14, 0, 0));
        UiKit.attachPressBounce(saveBtn, 0.96f);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (saving[0]) return;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                // Android 8–9（API 26–28）写入公共相册需要运行时存储权限
                if (Build.VERSION.SDK_INT < 29
                        && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    if (context instanceof Activity) {
                        ((Activity) context).requestPermissions(
                                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                                REQ_WRITE_STORAGE);
                        Toast.makeText(context, "请授予存储权限后自动保存收款码", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(context, "请直接截屏后使用微信或支付宝扫一扫", Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                saving[0] = true;
                saveBtn.setEnabled(false);
                saveBtn.setAlpha(0.6f);
                saveBtn.setText("正在保存…");
                saveDonateQrAsync(context.getApplicationContext(), new SaveCallback() {
                    @Override
                    public void onDone(boolean ok) {
                        saving[0] = false;
                        saveBtn.setEnabled(true);
                        saveBtn.setAlpha(1f);
                        saveBtn.setText("保存收款码到相册");
                        Toast.makeText(
                                context.getApplicationContext(),
                                ok ? "已保存至系统相册（Pictures/SIM Air），可前往微信或支付宝扫一扫识别"
                                   : "保存失败，请直接截屏后使用微信或支付宝扫一扫",
                                Toast.LENGTH_LONG
                        ).show();
                    }
                });
            }
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = UiKit.dp(context, 10);
        qrSection.addView(saveBtn, sbLp);

        // 勾选切换逻辑（展开自动滚至底部，取消勾选立刻终止动画、隐藏并平滑回缩）
        agreeRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                agreed[0] = !agreed[0];
                if (agreed[0]) {
                    checkBox.setBackground(UiKit.roundRect(context, pal.accent, 7, 0, 0));
                    checkMark.setVisibility(View.VISIBLE);
                    agreeRow.setBackground(UiKit.rippleRoundRect(
                            context, pal.accentSoft, pal.ripple, 14,
                            UiKit.withAlpha(pal.accent, pal.dark ? 0x55 : 0x35), 0.9f));
                    lockedHint.setVisibility(View.GONE);
                    qrSection.animate().cancel();
                    qrSection.setVisibility(View.VISIBLE);
                    qrSection.setAlpha(0f);
                    qrSection.setScaleX(0.96f);
                    qrSection.setScaleY(0.96f);
                    qrSection.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
                            .setInterpolator(new PathInterpolator(0.22f, 1.05f, 0.36f, 1f)).start();
                    sv.post(new Runnable() {
                        @Override
                        public void run() {
                            sv.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                } else {
                    checkBox.setBackground(UiKit.roundRect(context, Color.TRANSPARENT, 7, pal.textSecondary, 1.5f));
                    checkMark.setVisibility(View.INVISIBLE);
                    agreeRow.setBackground(UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 14, pal.hairline, 0.7f));
                    qrSection.animate().cancel();
                    qrSection.setVisibility(View.GONE);
                    lockedHint.setVisibility(View.VISIBLE);
                    sv.scrollTo(0, 0);
                }
            }
        });

        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.bottomMargin = UiKit.dp(context, 14);
        card.addView(sv, svLp);

        // 底部关闭按钮
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);

        TextView closeBtn = new TextView(context);
        closeBtn.setText("关闭");
        closeBtn.setTextSize(14f);
        closeBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        closeBtn.setTextColor(0xFFFFFFFF);
        closeBtn.setPadding(UiKit.dp(context, 22), UiKit.dp(context, 9.5f), UiKit.dp(context, 22), UiKit.dp(context, 9.5f));
        closeBtn.setBackground(UiKit.rippleRoundRect(context, pal.accent, 0x33FFFFFF, 999, 0, 0));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                safeDismiss(dialog);
            }
        });
        btnRow.addView(closeBtn);
        card.addView(btnRow);

        int maxW = Math.min(UiKit.dp(context, 396),
                context.getResources().getDisplayMetrics().widthPixels - UiKit.dp(context, 28));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                safeDismiss(dialog);
            }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, context, 20);
        }
        try {
            dialog.show();
        } catch (Throwable ignored) {
            return;
        }

        scrim.animate().alpha(1f).setDuration(180).start();
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240)
                .setInterpolator(new PathInterpolator(0.22f, 1.06f, 0.36f, 1f)).start();
    }

    public interface SaveCallback {
        void onDone(boolean ok);
    }

    public static void saveDonateQrAsync(final Context appContext, final SaveCallback cb) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = saveDonateQrToGallery(appContext);
                if (cb != null) {
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onDone(ok);
                        }
                    });
                }
            }
        }, "SimAir-SaveDonateQR");
        t.start();
    }

    private static boolean saveDonateQrToGallery(Context context) {
        if (context == null) return false;
        Bitmap bmp = null;
        Uri insertedUri = null;
        File legacyOut = null;
        try {
            bmp = BitmapFactory.decodeResource(context.getResources(), R.drawable.donate_qr_combined);
            if (bmp == null) return false;
            String fileName = "SIM_Air_Donate_" + System.currentTimeMillis() + ".png";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver resolver = context.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SIM Air");
                cv.put(MediaStore.Images.Media.IS_PENDING, 1);
                insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (insertedUri == null) return false;
                boolean compressed;
                try (OutputStream os = resolver.openOutputStream(insertedUri)) {
                    if (os == null) {
                        safeDeleteUri(resolver, insertedUri);
                        return false;
                    }
                    compressed = bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                }
                if (!compressed) {
                    safeDeleteUri(resolver, insertedUri);
                    return false;
                }
                cv.clear();
                cv.put(MediaStore.Images.Media.IS_PENDING, 0);
                resolver.update(insertedUri, cv, null, null);
                insertedUri = null;
                return true;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SIM Air");
                if (!dir.exists() && !dir.mkdirs()) return false;
                legacyOut = new File(dir, fileName);
                boolean compressed;
                try (FileOutputStream fos = new FileOutputStream(legacyOut)) {
                    compressed = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    fos.flush();
                }
                if (!compressed) {
                    try { legacyOut.delete(); } catch (Throwable ignored) {}
                    return false;
                }
                MediaScannerConnection.scanFile(
                        context.getApplicationContext(),
                        new String[]{legacyOut.getAbsolutePath()},
                        new String[]{"image/png"},
                        null);
                legacyOut = null;
                return true;
            }
        } catch (Throwable ignored) {
            if (insertedUri != null) {
                safeDeleteUri(context.getContentResolver(), insertedUri);
            }
            if (legacyOut != null && legacyOut.exists()) {
                try { legacyOut.delete(); } catch (Throwable ignored2) {}
            }
            return false;
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    private static void safeDeleteUri(ContentResolver resolver, Uri uri) {
        try {
            resolver.delete(uri, null, null);
        } catch (Throwable ignored) {}
    }

    private static void safeDismiss(Dialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable ignored) {}
    }
}
