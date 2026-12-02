package cn.lovexiaov.lite.player.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 真实封面：把位图按「填满并居中裁切」画进圆角矩形，附带 1dp 内描边与当前项描边。
 *
 * <p>和 {@link MotifDrawable} 用同一套尺寸与描边参数，两者可以直接互换挂在同一个 View 上，
 * 所以「有封面 / 无封面 / 关掉封面」三种状态切换时布局不动、观感不变。
 *
 * <p>用 {@link BitmapShader} + 圆角矩形绘制，而不是 {@code clipPath}：
 * 4.4 上硬件加速对任意路径裁剪支持不完整，着色器方案在所有版本表现一致且抗锯齿。
 */
public final class ArtworkDrawable extends Drawable {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF rect = new RectF();
    private final Path path = new Path();

    private final float radius;
    private final float hairline;
    private final float ringWidth;

    private Bitmap bitmap;
    private BitmapShader shader;
    private int ringColor;

    /** 着色器的局部矩阵依赖 bounds，尺寸变了才重算，滚动时不重复做矩阵运算。 */
    private int lastWidth = -1;
    private int lastHeight = -1;

    /**
     * @param radiusDp    圆角，与对应位置的 MotifDrawable 保持一致（列表 6dp、大封面 8dp、舞台 0）
     * @param hairlineDp  1dp 内描边，避免浅色封面糊在白底上
     * @param ringWidthDp 当前条目的强调描边宽度，传 0 表示不画
     */
    public ArtworkDrawable(float radiusDp, float hairlineDp, float ringWidthDp, float density) {
        this.radius = radiusDp * density;
        this.hairline = hairlineDp * density;
        this.ringWidth = ringWidthDp * density;
        stroke.setStyle(Paint.Style.STROKE);
    }

    public void setBitmap(Bitmap bitmap) {
        if (this.bitmap == bitmap) return;
        this.bitmap = bitmap;
        shader = null;
        lastWidth = -1;
        lastHeight = -1;
        invalidateSelf();
    }

    public boolean hasBitmap() {
        return bitmap != null && !bitmap.isRecycled();
    }

    public void setRingColor(int color) {
        if (ringColor == color) return;
        ringColor = color;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        if (!hasBitmap()) return;
        Rect bounds = getBounds();
        int width = bounds.width();
        int height = bounds.height();
        if (width <= 0 || height <= 0) return;

        if (shader == null) {
            shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            fill.setShader(shader);
            lastWidth = -1;
        }
        if (width != lastWidth || height != lastHeight) {
            updateShaderMatrix(width, height);
            lastWidth = width;
            lastHeight = height;
        }

        rect.set(bounds);
        path.reset();
        path.addRoundRect(rect, radius, radius, Path.Direction.CW);
        canvas.drawPath(path, fill);

        stroke.setStrokeWidth(hairline);
        stroke.setColor(0x1A000000);
        rect.set(bounds.left + hairline / 2f, bounds.top + hairline / 2f,
                bounds.right - hairline / 2f, bounds.bottom - hairline / 2f);
        path.reset();
        path.addRoundRect(rect, Math.max(0f, radius - hairline / 2f),
                Math.max(0f, radius - hairline / 2f), Path.Direction.CW);
        canvas.drawPath(path, stroke);

        if (ringColor != 0 && ringWidth > 0f) {
            stroke.setStrokeWidth(ringWidth);
            stroke.setColor(ringColor);
            rect.set(bounds.left + ringWidth / 2f, bounds.top + ringWidth / 2f,
                    bounds.right - ringWidth / 2f, bounds.bottom - ringWidth / 2f);
            path.reset();
            path.addRoundRect(rect, Math.max(0f, radius - ringWidth / 2f),
                    Math.max(0f, radius - ringWidth / 2f), Path.Direction.CW);
            canvas.drawPath(path, stroke);
        }
    }

    /** 等比放大到刚好盖住 bounds，再居中——也就是 centerCrop，不变形。 */
    private void updateShaderMatrix(int width, int height) {
        float scale = Math.max(width / (float) bitmap.getWidth(), height / (float) bitmap.getHeight());
        float dx = (width - bitmap.getWidth() * scale) * 0.5f;
        float dy = (height - bitmap.getHeight() * scale) * 0.5f;
        matrix.setScale(scale, scale);
        matrix.postTranslate(dx, dy);
        shader.setLocalMatrix(matrix);
    }

    @Override
    public void setAlpha(int alpha) {
        fill.setAlpha(alpha);
        stroke.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fill.setColorFilter(colorFilter);
        stroke.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
