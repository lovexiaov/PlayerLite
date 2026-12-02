package cn.lovexiaov.lite.player.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * PlayerLite 应用内图标（Icon System v2）：24 网格，全套统一线性描边。
 *
 * <p>16 枚图标统一 {@code fill:none / stroke:currentColor / 1.8 线宽 / 圆头端点 / 圆角接点}；
 * 唯一例外是 MORE 的竖三点——点没有空心形态，单独用实心圆绘制。下一首与快进分别由
 * 上一首 / 快退的基准路径水平镜像生成，保证两枚按钮严格成套、不会各自跑偏。
 *
 * <p>API 19 的 framework 不支持 VectorDrawable，位图图标又要按屏幕密度各出一套。
 * 这里在 24×24 坐标里定义路径，绘制时按 bounds 等比缩放：一套代码适配所有密度，
 * 也省掉解码与内存占用。
 */
public final class IconDrawable extends Drawable {

    public static final int PLAY = 0;
    public static final int PAUSE = 1;
    public static final int PREV = 2;
    public static final int NEXT = 3;
    public static final int SKIP_BACK = 4;
    public static final int SKIP_FORWARD = 5;
    public static final int FULLSCREEN = 6;
    public static final int EXIT_FULLSCREEN = 7;
    public static final int BACK = 8;
    public static final int CHEVRON_DOWN = 9;
    public static final int REFRESH = 10;
    public static final int PLAYING = 11;
    public static final int SHUFFLE = 12;
    public static final int REPEAT = 13;
    public static final int REPEAT_ONE = 14;
    public static final int MORE = 15;

    private static final int GRID = 24;
    private static final float STROKE = 1.8f;

    /** 线形主路径。 */
    private final Path path = new Path();
    /** 实心点路径，仅 MORE 使用。 */
    private final Path dots = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean mirrored;

    public IconDrawable(int type, int color) {
        this.mirrored = type == NEXT || type == SKIP_FORWARD;
        paint.setColor(color);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(STROKE);
        paint.setStyle(Paint.Style.STROKE);
        build(type);
    }

    public static IconDrawable of(int type, int color) {
        return new IconDrawable(type, color);
    }

    public void setColor(int color) {
        if (paint.getColor() == color) return;
        paint.setColor(color);
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int size = Math.min(bounds.width(), bounds.height());
        if (size <= 0) return;
        float scale = size / (float) GRID;
        int save = canvas.save();
        canvas.translate(bounds.left + (bounds.width() - size) / 2f,
                bounds.top + (bounds.height() - size) / 2f);
        if (mirrored) {
            canvas.translate(size, 0);
            canvas.scale(-1f, 1f);
        }
        canvas.scale(scale, scale);
        canvas.drawPath(path, paint);
        if (!dots.isEmpty()) {
            Paint.Style saved = paint.getStyle();
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(dots, paint);
            paint.setStyle(saved);
        }
        canvas.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private void build(int type) {
        switch (type) {
            case PLAY:
                triangle(path, 8.6f, 5.6f, 18.2f, 12f, 8.6f, 18.4f);
                break;
            case PAUSE:
                line(path, 9f, 5.6f, 9f, 18.4f);
                line(path, 15f, 5.6f, 15f, 18.4f);
                break;
            case PREV:
            case NEXT:
                // 基准形即「上一首」；下一首由 canvas 沿 24 网格中线水平镜像得到
                line(path, 6f, 5.6f, 6f, 18.4f);
                triangle(path, 18.2f, 6.3f, 9.6f, 12f, 18.2f, 17.7f);
                break;
            case SKIP_BACK:
            case SKIP_FORWARD:
                // 基准形即「快退」双三角；快进由 canvas 水平镜像得到
                triangle(path, 11.8f, 6.8f, 5.4f, 12f, 11.8f, 17.2f);
                triangle(path, 18.6f, 6.8f, 12.2f, 12f, 18.6f, 17.2f);
                break;
            case FULLSCREEN:
                polyline(path, 5f, 9f, 5f, 5f, 9f, 5f);
                polyline(path, 15f, 5f, 19f, 5f, 19f, 9f);
                polyline(path, 19f, 15f, 19f, 19f, 15f, 19f);
                polyline(path, 9f, 19f, 5f, 19f, 5f, 15f);
                break;
            case EXIT_FULLSCREEN:
                polyline(path, 9f, 5f, 9f, 9f, 5f, 9f);
                polyline(path, 15f, 5f, 15f, 9f, 19f, 9f);
                polyline(path, 19f, 15f, 15f, 15f, 15f, 19f);
                polyline(path, 5f, 15f, 9f, 15f, 9f, 19f);
                break;
            case BACK:
                polyline(path, 14.5f, 5.5f, 7.5f, 12f, 14.5f, 18.5f);
                break;
            case CHEVRON_DOWN:
                polyline(path, 6.5f, 9f, 12f, 14.5f, 17.5f, 9f);
                break;
            case REFRESH:
                // 顺时针扫约 309°，缺口留在右上；线性尖角的尖端贴在弧终点，方向明确
                path.addArc(new RectF(5.2f, 5.2f, 18.8f, 18.8f), 0f, 308.7f);
                polyline(path, 13.2f, 4.8f, 16.8f, 6.5f, 13.8f, 9.4f);
                break;
            case PLAYING:
                // 三竖条参差均衡器：左矮、中高、右次高，底对齐
                line(path, 8f, 9f, 8f, 18.5f);
                line(path, 12f, 5.5f, 12f, 18.5f);
                line(path, 16f, 7.5f, 16f, 18.5f);
                break;
            case SHUFFLE:
                polyline(path, 16f, 3.5f, 20f, 3.5f, 20f, 7.5f);
                line(path, 4f, 20f, 20f, 4f);
                polyline(path, 20f, 16.5f, 20f, 20f, 16.5f, 20f);
                line(path, 14.5f, 14.5f, 20f, 20f);
                line(path, 4f, 4f, 8.5f, 8.5f);
                break;
            case REPEAT:
            case REPEAT_ONE:
                repeatLoop(path);
                if (type == REPEAT_ONE) {
                    // 回环内嵌线性「1」：起笔 + 竖笔 + 底横，线宽与其余一致
                    polyline(path, 11f, 10.5f, 12.3f, 9.2f, 12.3f, 14.8f);
                    line(path, 10.6f, 14.8f, 14f, 14.8f);
                }
                break;
            case MORE:
                dots.addCircle(12f, 6f, 1.15f, Path.Direction.CW);
                dots.addCircle(12f, 12f, 1.15f, Path.Direction.CW);
                dots.addCircle(12f, 18f, 1.15f, Path.Direction.CW);
                break;
            default:
                break;
        }
    }

    /** 双箭头回环：两个圆角转折 + 上/下贯通横带 + 两端箭头。 */
    private static void repeatLoop(Path path) {
        polyline(path, 17f, 2.5f, 20f, 5.5f, 17f, 8.5f);
        path.moveTo(4f, 12f);
        path.lineTo(4f, 10f);
        path.arcTo(new RectF(4f, 6.5f, 11f, 13.5f), 180f, 90f);
        path.lineTo(20f, 6.5f);
        polyline(path, 7f, 21.5f, 4f, 18.5f, 7f, 15.5f);
        path.moveTo(20f, 12f);
        path.lineTo(20f, 14f);
        path.arcTo(new RectF(13f, 10.5f, 20f, 17.5f), 0f, 90f);
        path.lineTo(4f, 17.5f);
    }

    /** 一条直线段。 */
    private static void line(Path path, float x1, float y1, float x2, float y2) {
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
    }

    /** 一条折线：首点为 moveTo，其后依次 lineTo。 */
    private static void polyline(Path path, float... points) {
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) {
            path.lineTo(points[i], points[i + 1]);
        }
    }

    /** 闭合三角形，配合 STROKE 描边得到轮廓三角。 */
    private static void triangle(Path path, float x1, float y1, float x2, float y2,
                                 float x3, float y3) {
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
    }
}
