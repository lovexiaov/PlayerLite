package cn.lovexiaov.lite.player.ui;

import android.annotation.SuppressLint;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import cn.lovexiaov.lite.player.R;

/**
 * 自绘开关：48×28dp 的圆角轨道 + 白色圆钮。
 *
 * <p>不用系统 {@code android.widget.Switch}，原因有两条：API 19 上它是 Holo 样式、
 * 现代系统上又是 Material 样式，同一个应用跨版本长得不一样；而它的 thumb/track 着色
 * 在不同版本上行为不一致（实测在白色面板上关掉态会糊成一块纯色）。
 * 项目里的图标本来就全是 Canvas 画的，开关一并自绘，两套配色都能精确控制。
 */
// 只在代码里创建（设置面板是运行时拼出来的），不用于 XML 布局，
// 因此不提供 (Context, AttributeSet) 构造器。
@SuppressLint("ViewConstructor")
final class ToggleSwitch extends View {

    interface OnCheckedChangeListener {
        void onCheckedChanged(ToggleSwitch view, boolean checked);
    }

    private static final long DURATION_MS = 160L;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();
    private final int onColor;
    private final int offColor;
    private final int thumbColor;
    private final float trackHeight;

    private boolean checked;
    /** 0 = 关到底，1 = 开到底；动画期间取中间值，圆钮据此插值。 */
    private float progress;
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    ToggleSwitch(Context context, int onColor, int offColor, int thumbColor) {
        super(context);
        this.onColor = onColor;
        this.offColor = offColor;
        this.thumbColor = thumbColor;
        this.trackHeight = dp(context, 28);
        setClickable(true);
        setFocusable(true);
    }

    void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    boolean isChecked() {
        return checked;
    }

    void setChecked(boolean checked, boolean animate) {
        if (this.checked == checked) return;
        this.checked = checked;
        float target = checked ? 1f : 0f;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (!animate || !isAttachedToWindow()) {
            progress = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(DURATION_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                progress = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    void toggle() {
        setChecked(!checked, true);
        if (listener != null) listener.onCheckedChanged(this, checked);
        announceForAccessibility(getContext().getString(
                checked ? R.string.settings_cover_on : R.string.settings_cover_off));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = Math.round(dp(getContext(), 48));
        int height = Math.round(trackHeight);
        setMeasuredDimension(resolveSize(width, widthMeasureSpec),
                resolveSize(height, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float radius = h / 2f;
        track.set(0f, 0f, w, h);

        // 轨道颜色随进度从灰到主色过渡，避免开关瞬间“跳色”
        paint.setColor(blend(offColor, onColor, progress));
        canvas.drawRoundRect(track, radius, radius, paint);

        float inset = Math.max(2f, h * 0.09f);
        float thumbRadius = radius - inset;
        float left = radius;
        float right = w - radius;
        float cx = left + (right - left) * progress;
        paint.setColor(thumbColor);
        canvas.drawCircle(cx, h / 2f, thumbRadius, paint);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        toggle();
        return true;
    }

    private static int blend(int from, int to, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        int a = (int) (android.graphics.Color.alpha(from)
                + (android.graphics.Color.alpha(to) - android.graphics.Color.alpha(from)) * f);
        int r = (int) (android.graphics.Color.red(from)
                + (android.graphics.Color.red(to) - android.graphics.Color.red(from)) * f);
        int g = (int) (android.graphics.Color.green(from)
                + (android.graphics.Color.green(to) - android.graphics.Color.green(from)) * f);
        int b = (int) (android.graphics.Color.blue(from)
                + (android.graphics.Color.blue(to) - android.graphics.Color.blue(from)) * f);
        return android.graphics.Color.argb(a, r, g, b);
    }

    private static float dp(Context context, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics());
    }
}
