package com.simair.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * 仿 Apple SF Symbols 几何矢量图标引擎：
 * 全部通过抗锯齿矢量路径实时绘制，在 mdpi ~ xxxhdpi 及任意缩放下保持 100% 刀锋清晰，
 * 彻底替代粗糙的 Emoji 与系统位图图标。
 */
public final class AppleIcons {

    public enum Kind {
        REFRESH,
        DOC_LOG,
        SPARKLE_THEME,
        INFO,
        CHEVRON_RIGHT,
        CHEVRON_DOWN,
        SEARCH,
        CLOSE,
        CHECK,
        SHIELD,
        SIGNAL,
        SLIDERS,
        PHONE,
        UNDO,
        CHECK_CIRCLE,
        WARN_TRIANGLE,
        ERR_CIRCLE,
        SIM_CHIP,
        REPO_LINK,
        DOUYIN_NOTE,
        BOLT,
        TERMINAL_ROOT,
        UPDATE_ARROW,
        HEART
    }

    private AppleIcons() {}

    public static Drawable make(Context ctx, Kind kind, int color, float sizeDp) {
        int px = UiKit.dp(ctx, sizeDp);
        return new VectorDrawable(kind, color, px, UiKit.dp(ctx, 1.85f));
    }

    public static Drawable make(Context ctx, Kind kind, int color, float sizeDp, float strokeDp) {
        int px = UiKit.dp(ctx, sizeDp);
        return new VectorDrawable(kind, color, px, UiKit.dp(ctx, strokeDp));
    }

    /**
     * 生成 iOS 设置风格的圆角方徽章图标（30~32dp 柔和连续圆角底板 + 居中白色矢量图标）。
     */
    public static FrameLayout squircleBadge(Context ctx, int bgColor, Kind kind, int iconColor, float boxDp, float cornerDp) {
        int boxPx = UiKit.dp(ctx, boxDp);
        FrameLayout box = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(bgColor);
        bg.setCornerRadius(UiKit.dp(ctx, cornerDp));
        box.setBackground(bg);

        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(make(ctx, kind, iconColor, boxDp * 0.56f, 1.85f));
        iv.setScaleType(ImageView.ScaleType.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        box.addView(iv, lp);
        box.setLayoutParams(new FrameLayout.LayoutParams(boxPx, boxPx));
        return box;
    }

    private static final class VectorDrawable extends Drawable {
        private final Kind kind;
        private final int sizePx;
        private final Paint strokePaint;
        private final Paint fillPaint;
        private final Path path = new Path();
        private final RectF rect = new RectF();

        VectorDrawable(Kind kind, int color, int sizePx, float strokePx) {
            this.kind = kind;
            this.sizePx = sizePx;

            strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokePaint.setColor(color);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(2f, strokePx));
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);

            fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setColor(color);
            fillPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        public int getIntrinsicWidth() {
            return sizePx;
        }

        @Override
        public int getIntrinsicHeight() {
            return sizePx;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width();
            float h = b.height();
            if (w <= 0 || h <= 0) return;
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float s = Math.min(w, h);
            float u = s / 24f; // 24x24 逻辑坐标系

            c.save();
            c.translate(cx - 12f * u, cy - 12f * u);
            path.reset();

            switch (kind) {
                case CHEVRON_RIGHT:
                    path.moveTo(9.2f * u, 5.5f * u);
                    path.lineTo(15.6f * u, 12f * u);
                    path.lineTo(9.2f * u, 18.5f * u);
                    c.drawPath(path, strokePaint);
                    break;

                case CHEVRON_DOWN:
                    path.moveTo(5.5f * u, 9.2f * u);
                    path.lineTo(12f * u, 15.6f * u);
                    path.lineTo(18.5f * u, 9.2f * u);
                    c.drawPath(path, strokePaint);
                    break;

                case REFRESH:
                    rect.set(4.5f * u, 4.5f * u, 19.5f * u, 19.5f * u);
                    c.drawArc(rect, -60f, 300f, false, strokePaint);
                    path.moveTo(15.2f * u, 3.6f * u);
                    path.lineTo(17.7f * u, 6.6f * u);
                    path.lineTo(13.8f * u, 7.2f * u);
                    c.drawPath(path, strokePaint);
                    break;

                case DOC_LOG:
                    rect.set(5f * u, 3.5f * u, 19f * u, 20.5f * u);
                    c.drawRoundRect(rect, 3f * u, 3f * u, strokePaint);
                    c.drawLine(8.5f * u, 8.8f * u, 15.5f * u, 8.8f * u, strokePaint);
                    c.drawLine(8.5f * u, 12.2f * u, 15.5f * u, 12.2f * u, strokePaint);
                    c.drawLine(8.5f * u, 15.6f * u, 13.0f * u, 15.6f * u, strokePaint);
                    break;

                case SPARKLE_THEME:
                    // 四角星主星 + 右上角小星（Apple Intelligence / 主题美学图标）
                    path.moveTo(11f * u, 3.2f * u);
                    path.quadTo(11f * u, 11f * u, 18.8f * u, 11f * u);
                    path.quadTo(11f * u, 11f * u, 11f * u, 18.8f * u);
                    path.quadTo(11f * u, 11f * u, 3.2f * u, 11f * u);
                    path.quadTo(11f * u, 11f * u, 11f * u, 3.2f * u);
                    path.close();
                    c.drawPath(path, fillPaint);
                    // 右下角辅助星芒
                    Path small = new Path();
                    small.moveTo(18.2f * u, 14.5f * u);
                    small.quadTo(18.2f * u, 18f * u, 21.5f * u, 18f * u);
                    small.quadTo(18.2f * u, 18f * u, 18.2f * u, 21.3f * u);
                    small.quadTo(18.2f * u, 18f * u, 14.9f * u, 18f * u);
                    small.quadTo(18.2f * u, 18f * u, 18.2f * u, 14.5f * u);
                    small.close();
                    c.drawPath(small, fillPaint);
                    break;

                case INFO:
                    c.drawCircle(12f * u, 12f * u, 8.5f * u, strokePaint);
                    c.drawCircle(12f * u, 8.2f * u, 1.05f * u, fillPaint);
                    c.drawLine(12f * u, 11.4f * u, 12f * u, 16.2f * u, strokePaint);
                    break;

                case SEARCH:
                    c.drawCircle(10.8f * u, 10.8f * u, 6.2f * u, strokePaint);
                    c.drawLine(15.5f * u, 15.5f * u, 19.8f * u, 19.8f * u, strokePaint);
                    break;

                case CLOSE:
                    c.drawLine(6.8f * u, 6.8f * u, 17.2f * u, 17.2f * u, strokePaint);
                    c.drawLine(17.2f * u, 6.8f * u, 6.8f * u, 17.2f * u, strokePaint);
                    break;

                case CHECK:
                    path.moveTo(5.2f * u, 12.6f * u);
                    path.lineTo(10.0f * u, 17.3f * u);
                    path.lineTo(19.0f * u, 7.2f * u);
                    c.drawPath(path, strokePaint);
                    break;

                case SHIELD:
                    path.moveTo(12f * u, 3.2f * u);
                    path.lineTo(19.0f * u, 6.0f * u);
                    path.lineTo(19.0f * u, 11.6f * u);
                    path.cubicTo(19.0f * u, 16.2f * u, 15.9f * u, 19.6f * u, 12f * u, 21.0f * u);
                    path.cubicTo(8.1f * u, 19.6f * u, 5.0f * u, 16.2f * u, 5.0f * u, 11.6f * u);
                    path.lineTo(5.0f * u, 6.0f * u);
                    path.close();
                    c.drawPath(path, strokePaint);
                    // 内部小对勾
                    Path innerCheck = new Path();
                    innerCheck.moveTo(8.8f * u, 12.2f * u);
                    innerCheck.lineTo(11.1f * u, 14.5f * u);
                    innerCheck.lineTo(15.6f * u, 9.6f * u);
                    c.drawPath(innerCheck, strokePaint);
                    break;

                case SIGNAL:
                    // 蜂窝信号塔/阶梯信号条（类似 iOS 设置 → 蜂窝网络图标）
                    c.drawLine(5.5f * u, 18.5f * u, 5.5f * u, 15.0f * u, strokePaint);
                    c.drawLine(9.8f * u, 18.5f * u, 9.8f * u, 12.0f * u, strokePaint);
                    c.drawLine(14.2f * u, 18.5f * u, 14.2f * u, 8.8f * u, strokePaint);
                    c.drawLine(18.5f * u, 18.5f * u, 18.5f * u, 5.5f * u, strokePaint);
                    break;

                case SLIDERS:
                    c.drawLine(4.5f * u, 7.5f * u, 19.5f * u, 7.5f * u, strokePaint);
                    c.drawLine(4.5f * u, 12.0f * u, 19.5f * u, 12.0f * u, strokePaint);
                    c.drawLine(4.5f * u, 16.5f * u, 19.5f * u, 16.5f * u, strokePaint);
                    c.drawCircle(9.0f * u, 7.5f * u, 2.0f * u, fillPaint);
                    c.drawCircle(15.2f * u, 12.0f * u, 2.0f * u, fillPaint);
                    c.drawCircle(10.5f * u, 16.5f * u, 2.0f * u, fillPaint);
                    break;

                case PHONE:
                    rect.set(6.5f * u, 3.0f * u, 17.5f * u, 21.0f * u);
                    c.drawRoundRect(rect, 2.6f * u, 2.6f * u, strokePaint);
                    c.drawLine(10.2f * u, 18.0f * u, 13.8f * u, 18.0f * u, strokePaint);
                    break;

                case UNDO:
                    path.moveTo(8.5f * u, 5.2f * u);
                    path.lineTo(4.5f * u, 9.2f * u);
                    path.lineTo(8.5f * u, 13.2f * u);
                    c.drawPath(path, strokePaint);
                    Path arc = new Path();
                    arc.moveTo(5.0f * u, 9.2f * u);
                    arc.lineTo(13.8f * u, 9.2f * u);
                    arc.cubicTo(17.6f * u, 9.2f * u, 19.5f * u, 11.4f * u, 19.5f * u, 14.3f * u);
                    arc.cubicTo(19.5f * u, 17.2f * u, 17.2f * u, 19.2f * u, 13.8f * u, 19.2f * u);
                    arc.lineTo(8.8f * u, 19.2f * u);
                    c.drawPath(arc, strokePaint);
                    break;

                case CHECK_CIRCLE:
                    c.drawCircle(12f * u, 12f * u, 8.8f * u, strokePaint);
                    path.moveTo(8.0f * u, 12.2f * u);
                    path.lineTo(10.8f * u, 15.0f * u);
                    path.lineTo(16.2f * u, 9.2f * u);
                    c.drawPath(path, strokePaint);
                    break;

                case WARN_TRIANGLE:
                    path.moveTo(12f * u, 4.0f * u);
                    path.lineTo(20.2f * u, 18.8f * u);
                    path.lineTo(3.8f * u, 18.8f * u);
                    path.close();
                    c.drawPath(path, strokePaint);
                    c.drawLine(12f * u, 9.6f * u, 12f * u, 13.8f * u, strokePaint);
                    c.drawCircle(12f * u, 16.4f * u, 1.0f * u, fillPaint);
                    break;

                case ERR_CIRCLE:
                    c.drawCircle(12f * u, 12f * u, 8.8f * u, strokePaint);
                    c.drawLine(8.8f * u, 8.8f * u, 15.2f * u, 15.2f * u, strokePaint);
                    c.drawLine(15.2f * u, 8.8f * u, 8.8f * u, 15.2f * u, strokePaint);
                    break;

                case SIM_CHIP:
                    path.moveTo(7.0f * u, 3.5f * u);
                    path.lineTo(14.2f * u, 3.5f * u);
                    path.lineTo(18.5f * u, 7.8f * u);
                    path.lineTo(18.5f * u, 19.0f * u);
                    path.quadTo(18.5f * u, 20.5f * u, 17.0f * u, 20.5f * u);
                    path.lineTo(7.0f * u, 20.5f * u);
                    path.quadTo(5.5f * u, 20.5f * u, 5.5f * u, 19.0f * u);
                    path.lineTo(5.5f * u, 5.0f * u);
                    path.quadTo(5.5f * u, 3.5f * u, 7.0f * u, 3.5f * u);
                    path.close();
                    c.drawPath(path, strokePaint);
                    rect.set(8.8f * u, 11.2f * u, 15.2f * u, 17.0f * u);
                    c.drawRoundRect(rect, 1.2f * u, 1.2f * u, strokePaint);
                    break;

                case REPO_LINK:
                    // 极简代码分支 / 开源仓库矢量图标（Git Branch 几何形态）
                    c.drawCircle(7.5f * u, 6.2f * u, 2.3f * u, strokePaint);
                    c.drawCircle(7.5f * u, 17.8f * u, 2.3f * u, strokePaint);
                    c.drawCircle(16.5f * u, 8.8f * u, 2.3f * u, strokePaint);
                    c.drawLine(7.5f * u, 8.5f * u, 7.5f * u, 15.5f * u, strokePaint);
                    path.moveTo(16.5f * u, 11.1f * u);
                    path.cubicTo(16.5f * u, 14.5f * u, 12.2f * u, 14.8f * u, 9.6f * u, 16.5f * u);
                    c.drawPath(path, strokePaint);
                    break;

                case DOUYIN_NOTE:
                    // 极简音符矢量图标（代表抖音作者标识）
                    path.moveTo(13.2f * u, 4.2f * u);
                    path.lineTo(13.2f * u, 15.6f * u);
                    path.cubicTo(13.2f * u, 18.2f * u, 11.2f * u, 19.8f * u, 8.8f * u, 19.6f * u);
                    path.cubicTo(6.6f * u, 19.4f * u, 5.4f * u, 17.7f * u, 5.8f * u, 15.6f * u);
                    path.cubicTo(6.2f * u, 13.7f * u, 8.0f * u, 12.6f * u, 10.2f * u, 13.1f * u);
                    c.drawPath(path, strokePaint);
                    Path flag = new Path();
                    flag.moveTo(13.2f * u, 4.4f * u);
                    flag.cubicTo(14.0f * u, 7.2f * u, 16.0f * u, 8.6f * u, 18.6f * u, 8.8f * u);
                    c.drawPath(flag, strokePaint);
                    break;

                case BOLT:
                    // Apple SF Symbols 闪电自动恢复图标
                    path.moveTo(13.4f * u, 3.2f * u);
                    path.lineTo(6.2f * u, 13.0f * u);
                    path.lineTo(11.6f * u, 13.0f * u);
                    path.lineTo(10.6f * u, 20.8f * u);
                    path.lineTo(17.8f * u, 11.0f * u);
                    path.lineTo(12.4f * u, 11.0f * u);
                    path.close();
                    c.drawPath(path, strokePaint);
                    break;

                case TERMINAL_ROOT:
                    // Apple SF Symbols 终端/超级用户图标（圆角框 + >_）
                    rect.set(3.8f * u, 5.0f * u, 20.2f * u, 19.0f * u);
                    c.drawRoundRect(rect, 3.0f * u, 3.0f * u, strokePaint);
                    path.moveTo(7.4f * u, 9.4f * u);
                    path.lineTo(10.6f * u, 12.0f * u);
                    path.lineTo(7.4f * u, 14.6f * u);
                    c.drawPath(path, strokePaint);
                    c.drawLine(12.4f * u, 14.8f * u, 16.6f * u, 14.8f * u, strokePaint);
                    break;

                case UPDATE_ARROW:
                    // Apple SF Symbols 圆形向下更新/下载箭头图标
                    c.drawCircle(12f * u, 12f * u, 8.6f * u, strokePaint);
                    c.drawLine(12f * u, 7.6f * u, 12f * u, 15.8f * u, strokePaint);
                    path.moveTo(8.6f * u, 12.6f * u);
                    path.lineTo(12f * u, 16.0f * u);
                    path.lineTo(15.4f * u, 12.6f * u);
                    c.drawPath(path, strokePaint);
                    break;

                case HEART:
                    // Apple SF Symbols 圆润实心爱心图标（捐赠赞赏）
                    path.moveTo(12f * u, 19.6f * u);
                    path.cubicTo(11.6f * u, 19.3f * u, 4.2f * u, 14.5f * u, 4.2f * u, 9.2f * u);
                    path.cubicTo(4.2f * u, 6.4f * u, 6.4f * u, 4.4f * u, 8.9f * u, 4.4f * u);
                    path.cubicTo(10.5f * u, 4.4f * u, 11.4f * u, 5.3f * u, 12f * u, 6.3f * u);
                    path.cubicTo(12.6f * u, 5.3f * u, 13.5f * u, 4.4f * u, 15.1f * u, 4.4f * u);
                    path.cubicTo(17.6f * u, 4.4f * u, 19.8f * u, 6.4f * u, 19.8f * u, 9.2f * u);
                    path.cubicTo(19.8f * u, 14.5f * u, 12.4f * u, 19.3f * u, 12f * u, 19.6f * u);
                    path.close();
                    c.drawPath(path, fillPaint);
                    break;
            }

            c.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            strokePaint.setAlpha(alpha);
            fillPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            strokePaint.setColorFilter(colorFilter);
            fillPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
