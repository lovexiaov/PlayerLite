package cn.lovexiaov.lite.player.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import cn.lovexiaov.lite.player.R;

/**
 * 主 tab：48dp 高、两等分、选中项下方 3dp 指示条。
 *
 * <p>Material 3 的 primary tabs 应位于 top app bar 之下、通栏铺满；项目只有
 * 「音乐 / 视频」两个同级目的地，所以固定两栏、不做横向滚动。
 * 指示条在 {@link #onDraw} 里画，文字交给子 {@link TextView}，这样字号、
 * 无障碍与点击热区都由系统控件负责，不需要自绘文本。
 *
 * <p>音乐与视频共用同一套主题，tab 不随目的地切换配色；颜色取自
 * {@code colors.xml} 的浏览层语义色，不再在控件里写两套常量。
 */
public final class TabsBar extends LinearLayout {

    public interface OnTabSelectedListener {
        void onTabSelected(int index);
    }

    private final TextView[] tabs = new TextView[2];
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dividerPaint = new Paint();
    private final RectF indicatorRect = new RectF();

    private final float indicatorHeight;
    private final float indicatorRadius;
    private final int colorNormal;
    private final int colorSelected;

    private int selectedIndex;
    private OnTabSelectedListener listener;

    public TabsBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setWillNotDraw(false);
        setBaselineAligned(false);
        indicatorHeight = UiDimens.px(context, R.dimen.tab_indicator_height);
        indicatorRadius = UiDimens.px(context, R.dimen.tab_indicator_radius);
        colorNormal = context.getResources().getColor(R.color.text_secondary);
        // 设计稿里选中 tab 是白字 + 白指示条，强调色只用于可交互文本，
        // 避免深底上一排蓝字读起来比标题还抢眼
        colorSelected = context.getResources().getColor(R.color.text_primary);
        dividerPaint.setColor(context.getResources().getColor(R.color.divider));
        buildTab(context, 0, context.getString(R.string.tab_audio));
        buildTab(context, 1, context.getString(R.string.tab_video));
        applyColors();
    }

    private void buildTab(Context context, final int index, String label) {
        TextView tab = new TextView(context);
        tab.setText(label);
        tab.setTextSize(14f);
        tab.setGravity(Gravity.CENTER);
        tab.setSingleLine(true);
        tab.setFocusable(true);
        tab.setClickable(true);
        tab.setLayoutParams(new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        tab.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                select(index);
            }
        });
        tabs[index] = tab;
        addView(tab);
    }

    public void setOnTabSelectedListener(OnTabSelectedListener listener) {
        this.listener = listener;
    }

    public void select(int index) {
        if (index != 0 && index != 1) return;
        boolean changed = selectedIndex != index;
        selectedIndex = index;
        applyColors();
        invalidate();
        if (changed && listener != null) listener.onTabSelected(index);
    }

    /** 只同步外观，不回调；用于旋转恢复等场景，避免重复触发切 tab 逻辑。 */
    public void selectSilently(int index) {
        if (index != 0 && index != 1) return;
        selectedIndex = index;
        applyColors();
        invalidate();
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    private void applyColors() {
        for (int i = 0; i < tabs.length; i++) {
            TextView tab = tabs[i];
            if (tab == null) continue;
            boolean on = i == selectedIndex;
            tab.setTextColor(on ? colorSelected : colorNormal);
            tab.getPaint().setFakeBoldText(on);
            tab.setSelected(on);
            tab.setContentDescription(buildContentDescription(i, on));
            tab.invalidate();
        }
    }

    /** 给 tab 补上 role + aria-selected contentDescription，TalkBack 直接读这条 */
    private CharSequence buildContentDescription(int index, boolean selected) {
        int label = index == 0 ? R.string.tab_audio : R.string.tab_video;
        String base = getContext().getString(label);
        if (selected) {
            return getContext().getString(index == 0
                    ? R.string.tab_role_audio_selected
                    : R.string.tab_role_video_selected, base);
        }
        return getContext().getString(index == 0
                ? R.string.tab_role_audio
                : R.string.tab_role_video, base);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width == 0 || height == 0) return;

        canvas.drawRect(0, height - 1, width, height, dividerPaint);

        View tab = tabs[selectedIndex];
        if (tab != null && tab.getWidth() > 0) {
            float inset = tab.getWidth() * 0.18f;
            float left = tab.getLeft() + inset;
            float right = tab.getRight() - inset;
            indicatorRect.set(left, height - indicatorHeight, right, height);
            indicatorPaint.setColor(colorSelected);
            canvas.drawRoundRect(indicatorRect, indicatorRadius, indicatorRadius, indicatorPaint);
        }
    }
}
