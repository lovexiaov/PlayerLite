package cn.lovexiaov.lite.player.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * 按视频宽高比决定尺寸的舞台容器。
 *
 * <p>MediaPlayer 会把画面拉满 Surface，不做信箱化，所以比例必须由容器保证：
 * 竖屏内联时高度 = 宽度 / 比例；全屏时在可用空间内取最大并居中。
 * 未拿到视频尺寸前用 16:9 占位，避免首帧到达时整页跳动。
 */
public final class AspectFrameLayout extends FrameLayout {

    private static final float DEFAULT_ASPECT = 16f / 9f;

    private float aspect = DEFAULT_ASPECT;
    private boolean fitAvailable;
    private boolean fill;

    public AspectFrameLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setAspectRatio(float aspect) {
        float next = (aspect <= 0.05f || Float.isNaN(aspect)) ? DEFAULT_ASPECT : aspect;
        if (Math.abs(next - this.aspect) < 0.01f) return;
        this.aspect = next;
        requestLayout();
    }

    /** true：在父容器给的范围内取最大（画面盒 / 全屏）；false：宽度决定高度（内联舞台带）。 */
    public void setFitAvailable(boolean fitAvailable) {
        if (this.fitAvailable == fitAvailable) return;
        this.fitAvailable = fitAvailable;
        requestLayout();
    }

    /** true：按父容器给定尺寸原样铺满，比例交给内部的画面盒处理（横屏与全屏）。 */
    public void setFill(boolean fill) {
        if (this.fill == fill) return;
        this.fill = fill;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (fill) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }

        int availableWidth = MeasureSpec.getSize(widthMeasureSpec);
        int availableHeight = MeasureSpec.getSize(heightMeasureSpec);

        if (!fitAvailable) {
            int width = availableWidth > 0 ? availableWidth : 1;
            int height = Math.round(width / aspect);
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            return;
        }

        int width = availableWidth;
        int height = Math.round(width / aspect);
        if (availableHeight > 0 && height > availableHeight) {
            height = availableHeight;
            width = Math.round(height * aspect);
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(Math.max(1, width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(1, height), MeasureSpec.EXACTLY));
    }
}
