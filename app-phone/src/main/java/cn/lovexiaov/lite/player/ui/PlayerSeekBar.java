package cn.lovexiaov.lite.player.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.SeekBar;

import cn.lovexiaov.lite.player.R;

/**
 * 播放器进度条：把「圆点的几何」和「轨道的粗细」从系统 Holo 样式里拿回来。
 *
 * <p>为什么不能直接换 drawable：{@code Widget.Holo.SeekBar} 自带
 * {@code thumbOffset=16dip}，那是给系统 32dp 的圆形 thumb 配的；本项目用的是
 * 14dp 的小圆点，4.x 的 {@code AbsSeekBar} 按 {@code paddingLeft - thumbOffset}
 * 平移 thumb，7dp padding 减 16dp offset 得到 -9dp——进度 0 时圆点左侧 9dp 被
 * 截在视图外，只剩 5dp 可见，100% 时对称被截。另一方面 layer-list 轨道会被
 * AbsSeekBar 拉伸到触摸区高度（44dp 触摸区 → 约 34dp 轨道），看起来是一条粗带，
 * 圆点糊在里面，和原型里 3~4dp 细轨 + 10~12dp 圆点完全不符。
 *
 * <p>做法：构造时把 thumbOffset 归位为 thumb 宽度的一半（0% 时圆心正好落在
 * 轨道起点，100% 落在终点，且两侧都不出视图）；轨道改由 {@link TrackDrawable}
 * 自绘，只在自身 bounds 的垂直中心画固定高度的圆角线，与触摸区高度解耦。
 * 不依赖 API 21+ 的 {@code splitTrack}，minSdk 19 可用。
 */
public final class PlayerSeekBar extends SeekBar {

    private int appliedThumbHeight = -1;

    public PlayerSeekBar(Context context) {
        super(context);
        init();
    }

    public PlayerSeekBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public PlayerSeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        Drawable thumb = getThumb();
        if (thumb != null) {
            // Holo 样式会把 16dip 的 thumbOffset 写进来；这里按真实 thumb 宽度归位。
            setThumbOffset(Math.round(thumb.getIntrinsicWidth() / 2f));
        }
        setProgressDrawable(new TrackDrawable(getContext()));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h <= 0 || h == appliedThumbHeight) return;
        appliedThumbHeight = h;
        // AbsSeekBar 把 thumb 的上沿固定在 0：14dp 的小圆点会贴在触摸区顶部，
        // 和居中的细轨错开 10dp 以上。把 thumb 的「画布高度」撑到控件高度，
        // 可见圆点在画布里垂直居中，系统定位 y=0..h 时圆点自然落在轨道中心。
        int dot = getResources().getDimensionPixelSize(R.dimen.seek_thumb_size);
        setThumb(new DotThumbDrawable(dot, h,
                getResources().getColor(R.color.stage_text)));
        setThumbOffset(Math.round(dot / 2f));
    }

    /** 视觉上只有 dot×dot 的圆点，但画布高度等于控件高度，让 AbsSeekBar 把它垂直居中。 */
    private static final class DotThumbDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int dot;
        private final float radius;
        private int alpha = 255;

        DotThumbDrawable(int dot, int canvasHeight, int color) {
            this.dot = dot;
            this.radius = dot / 2f;
            paint.setColor(color);
            // 只用来告诉 AbsSeekBar 该给 thumb 多大画布；可见圆点自己按 dot 画。
            setBounds(0, 0, dot, canvasHeight);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            paint.setAlpha(alpha);
            canvas.drawCircle(bounds.centerX(), bounds.centerY(), radius, paint);
        }

        @Override
        public void setAlpha(int value) {
            alpha = value;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            // 圆点颜色固定，不接受外部着色。
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return dot;
        }

        @Override
        public int getIntrinsicHeight() {
            return getBounds().height();
        }
    }

    /** 固定高度、垂直居中的细轨道；ProgressBar 通过 level 驱动进度宽度。 */
    private static final class TrackDrawable extends Drawable {
        private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint progress = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int trackHeight;
        private final float radius;
        private final RectF rect = new RectF();
        private int level;
        private int alpha = 255;

        TrackDrawable(Context context) {
            trackHeight = context.getResources().getDimensionPixelSize(R.dimen.seek_track_height);
            radius = trackHeight / 2f;
            background.setColor(context.getResources().getColor(R.color.stage_seek_track));
            progress.setColor(context.getResources().getColor(R.color.stage_text));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            float top = bounds.centerY() - trackHeight / 2f;
            float bottom = top + trackHeight;

            background.setAlpha(alpha);
            progress.setAlpha(alpha);
            rect.set(bounds.left, top, bounds.right, bottom);
            canvas.drawRoundRect(rect, radius, radius, background);

            int visible = (int) (bounds.width() * Math.max(0, Math.min(level, 10000)) / 10000f);
            if (visible > 0) {
                rect.set(bounds.left, top, bounds.left + visible, bottom);
                canvas.drawRoundRect(rect, radius, radius, progress);
            }
        }

        @Override
        protected boolean onLevelChange(int newLevel) {
            level = newLevel;
            invalidateSelf();
            return true;
        }

        @Override
        public void setAlpha(int value) {
            alpha = value;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            // 进度条颜色固定，不接受外部着色；保留空实现以兼容 Drawable 协议。
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicHeight() {
            return trackHeight;
        }
    }
}
