package cn.lovexiaov.lite.player.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 无封面时的几何封面。
 *
 * <p>本地媒体大多没有内嵌封面，而「纯色块」会被读成图片加载失败。这里用
 * 8 种纯色几何构图 + 8 组低饱和配色，由媒体 id 决定，同一条目在所有尺寸下一致。
 * 全部为硬边纯色块——**不用渐变、不用模糊**：柔焦大色块在 48dp 与 268dp 下都会
 * 显得像占位图，这是上一版最直接的廉价感来源。（唯一的渐变是 16:9 舞台底部那条
 * 压暗地面带，它属于 scrim 而不是图形本体。）
 *
 * <p>绘制不含位图、不做分配，{@code ListView} 滚动时按行复用同一个实例。
 */
public final class MotifDrawable extends Drawable {

    private static final int[][] PALETTES = {
            {0xFF2F4858, 0xFF86B3C4, 0xFF16232B}, // 深青
            {0xFF5C3B2E, 0xFFC98E63, 0xFF2B1810}, // 陶土
            {0xFF2E4034, 0xFF8FB596, 0xFF16231A}, // 苔绿
            {0xFF3A3348, 0xFFA48FBF, 0xFF1F1B27}, // 石墨紫
            {0xFF4A3A22, 0xFFC9A76A, 0xFF2A2013}, // 琥珀
            {0xFF33383D, 0xFF98A3AC, 0xFF1B1F23}, // 石灰
            {0xFF4A2830, 0xFFC08089, 0xFF2A151A}, // 酒红
            {0xFF1F3A44, 0xFF7FB0BE, 0xFF0F1F26}, // 青灰
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final Path stroke = new Path();
    private final Path ring = new Path();
    private final RectF rect = new RectF();
    private final RectF band = new RectF();

    /**
     * 三条 Path 只随 bounds 变化重建。
     *
     * <p>列表行复用同一个 Drawable，bounds 在滚动中不变；原先每帧 reset + addRoundRect
     * 三次会重建 native path。API 19 的 HWUI 对任意 clipPath 支持不完整，少一次
     * 路径构造就少一次可能触发软件回退的机会。
     */
    private int pathLeft = Integer.MIN_VALUE;
    private int pathTop;
    private int pathRight;
    private int pathBottom;

    private final float radius;
    private final float hairline;
    private final float ringWidth;

    private int variant;
    private int[] palette = PALETTES[0];
    private int ringColor;
    private boolean wide;
    private LinearGradient ground;
    private float groundTop;
    private float groundHeight;

    /**
     * @param radiusDp   圆角（列表 6dp、大封面 8dp、缩略图 4dp）
     * @param hairlineDp 1dp 内描边，避免浅色封面糊在白底上
     * @param ringWidthDp 当前曲目的强调描边宽度，传 0 表示不画
     */
    public MotifDrawable(float radiusDp, float hairlineDp, float ringWidthDp, float density) {
        this.radius = radiusDp * density;
        this.hairline = hairlineDp * density;
        this.ringWidth = ringWidthDp * density;
    }

    /** 由媒体 id 派生素材：形状逐条变化，配色每 3 条换一档，同一屏不会撞色。 */
    public void setMediaId(long id) {
        int shape = (int) Math.abs(id % 8);
        int tone = (int) Math.abs((id / 3) % 8);
        if (shape == variant && PALETTES[tone] == palette) return;
        variant = shape;
        palette = PALETTES[tone];
        invalidateSelf();
    }

    public void setRingColor(int color) {
        if (ringColor == color) return;
        ringColor = color;
        invalidateSelf();
    }

    /**
     * 宽画面（16:9 视频舞台）：底部压暗成「地面」，让原本孤零零的圆盘变成天空里的主体。
     *
     * <p>方形封面直接拉成 16:9 会把出血图形切成怪异的半块，这是上一版舞台观感差的
     * 直接原因；改写构图而不是拉伸图形，才能让同一份封面数据在两种比例下都成立。
     */
    public void setWide(boolean wide) {
        if (this.wide == wide) return;
        this.wide = wide;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) return;

        if (pathLeft != bounds.left || pathTop != bounds.top
                || pathRight != bounds.right || pathBottom != bounds.bottom) {
            rebuildPaths(bounds);
        }

        int save = canvas.save();
        canvas.clipPath(clip);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(palette[0]);
        canvas.drawRect(bounds, paint);

        drawMotif(canvas, bounds);

        if (wide) drawGround(canvas, bounds);

        canvas.restoreToCount(save);

        // 内描边画在裁剪外侧一点，避免被切掉一半
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(hairline);
        paint.setColor(0x1A000000);
        canvas.drawPath(stroke, paint);

        if (ringColor != 0) {
            paint.setStrokeWidth(ringWidth);
            paint.setColor(ringColor);
            canvas.drawPath(ring, paint);
        }
    }

    private void rebuildPaths(Rect bounds) {
        pathLeft = bounds.left;
        pathTop = bounds.top;
        pathRight = bounds.right;
        pathBottom = bounds.bottom;

        rect.set(bounds);
        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);

        rect.set(bounds.left + hairline / 2f, bounds.top + hairline / 2f,
                bounds.right - hairline / 2f, bounds.bottom - hairline / 2f);
        stroke.reset();
        stroke.addRoundRect(rect, radius - hairline / 2f, radius - hairline / 2f,
                Path.Direction.CW);

        rect.set(bounds.left + ringWidth / 2f, bounds.top + ringWidth / 2f,
                bounds.right - ringWidth / 2f, bounds.bottom - ringWidth / 2f);
        ring.reset();
        ring.addRoundRect(rect, Math.max(0f, radius - ringWidth / 2f),
                Math.max(0f, radius - ringWidth / 2f), Path.Direction.CW);

        // drawMotif 会复用 rect，画完路径后恢复成 bounds 保持原语义
        rect.set(bounds);
    }

    /** 底部 38% 的地面带：只压暗、不改色相，避免和上方的纯色图形脱节。 */
    private void drawGround(Canvas canvas, Rect bounds) {
        band.set(bounds.left, bounds.bottom - bounds.height() * 0.38f,
                bounds.right, bounds.bottom);
        if (ground == null || groundTop != band.top || groundHeight != band.height()) {
            ground = new LinearGradient(0f, band.top, 0f, band.bottom,
                    0x22000000, 0x7A000000, Shader.TileMode.CLAMP);
            groundTop = band.top;
            groundHeight = band.height();
        }
        paint.setShader(ground);
        canvas.drawRect(band, paint);
        paint.setShader(null);
    }

    private void drawMotif(Canvas canvas, Rect b) {
        float w = b.width();
        float h = b.height();
        float cx = b.exactCenterX();
        float cy = b.exactCenterY();
        float unit = Math.min(w, h);
        int fg = palette[1];
        int accent = palette[2];

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fg);

        switch (variant) {
            case 0: // 右上出血圆盘 + 左下小圆
                canvas.drawCircle(b.left + w * 0.86f, b.top + h * 0.12f, unit * 0.44f, paint);
                paint.setColor(accent);
                canvas.drawCircle(b.left + w * 0.20f, b.top + h * 0.82f, unit * 0.13f, paint);
                break;
            case 1: // 双竖条
                canvas.drawRect(b.left + w * 0.20f, b.top, b.left + w * 0.40f, b.bottom, paint);
                paint.setColor(accent);
                canvas.drawRect(b.left + w * 0.52f, b.top + h * 0.18f,
                        b.left + w * 0.60f, b.bottom - h * 0.18f, paint);
                break;
            case 2: // 穹顶
                rect.set(b.left - w * 0.16f, b.top + h * 0.46f,
                        b.left + w * 1.16f, b.top + h * 1.52f);
                canvas.drawOval(rect, paint);
                break;
            case 3: { // 斜带
                int save = canvas.save();
                canvas.rotate(-24f, cx, cy);
                canvas.drawRect(b.left - w * 0.4f, b.top + h * 0.30f,
                        b.right + w * 0.4f, b.top + h * 0.60f, paint);
                paint.setColor(accent);
                canvas.drawRect(b.left - w * 0.4f, b.top + h * 0.68f,
                        b.right + w * 0.4f, b.top + h * 0.74f, paint);
                canvas.restoreToCount(save);
                break;
            }
            case 4: { // 横条旗
                float top = b.top + h * 0.16f;
                float step = h * 0.18f;
                for (int i = 0; i < 4; i++) {
                    float y = top + step * i;
                    if (i % 2 == 1) paint.setColor(accent);
                    else paint.setColor(fg);
                    canvas.drawRect(b.left, y, b.right, y + step * 0.62f, paint);
                }
                break;
            }
            case 5: { // 同心环
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(unit * 0.075f);
                canvas.drawCircle(cx, cy, unit * 0.36f, paint);
                paint.setColor(accent);
                paint.setStrokeWidth(unit * 0.05f);
                canvas.drawCircle(cx, cy, unit * 0.18f, paint);
                paint.setStyle(Paint.Style.FILL);
                break;
            }
            case 6: { // 斜切方块 + 小方块
                int save = canvas.save();
                canvas.rotate(12f, b.left + w * 0.70f, b.top + h * 0.68f);
                canvas.drawRect(b.left + w * 0.44f, b.top + h * 0.42f,
                        b.left + w * 0.96f, b.top + h * 0.94f, paint);
                canvas.restoreToCount(save);
                paint.setColor(accent);
                canvas.drawRect(b.left + w * 0.16f, b.top + h * 0.14f,
                        b.left + w * 0.38f, b.top + h * 0.36f, paint);
                break;
            }
            default: // 左下出血大圆 + 右上小点
                canvas.drawCircle(b.left + w * 0.06f, b.top + h * 1.02f, unit * 0.66f, paint);
                paint.setColor(accent);
                canvas.drawCircle(b.left + w * 0.78f, b.top + h * 0.20f, unit * 0.12f, paint);
                break;
        }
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
}
