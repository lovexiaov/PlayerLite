package cn.lovexiaov.lite.player.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.OverScroller;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.model.Lyrics;

/**
 * 歌词视图：自绘的滚动列表，跟随播放进度高亮当前行。
 *
 * <p>不用 RecyclerView：歌词是一次性读进来的几十行文本，
 * {@code ListView} 那套回收机制在这里只会带来多余的复杂度。
 *
 * <p>交互：
 * <ul>
 *   <li>跟着播放滚动，新行进入焦点位置时平滑过渡；</li>
 *   <li>手指拖动可以自己翻，停下来 4 秒后自动恢复跟随；</li>
 *   <li>轻点切回封面（由 {@link Listener} 通知外部）。</li>
 * </ul>
 *
 * <p>没有时间轴的歌词（纯文本）当作静态段落居中显示，不做高亮跟随。
 */
public class LyricsView extends View {

    public interface Listener {
        /** 轻点歌词区：外部据此切回封面。 */
        void onLyricsTap();
    }

    /** 焦点行所在的高度比例：偏上一些，下一句才有地方冒出来。 */
    private static final float FOCUS_RATIO = 0.36f;

    /** 手动滚动后多久恢复跟随。 */
    private static final long FOLLOW_RESUME_MS = 4000L;

    private final TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final OverScroller scroller;
    private final GestureDetector detector;

    /**
     * 手动翻页结束一段时间后恢复跟随。
     *
     * <p>必须用延时任务触发：拖完之后没有任何东西会让 View 重绘，
     * 光靠在 onDraw 里判断「时间到了没」是等不到的——没人叫它画。
     */
    private final Runnable resumeFollow = new Runnable() {
        @Override
        public void run() {
            following = true;
            targetOffset = focusOffset(currentIndex);
            invalidate();
        }
    };

    private Lyrics lyrics;
    private Listener listener;

    private float textSize;
    private float lineHeight;
    private float offset;
    private float targetOffset;
    private int currentIndex = -1;
    private boolean following = true;
    private boolean plainMode;
    /** 手势判定为轻点，等 onTouchEvent 统一走 performClick。 */
    private boolean clickPending;

    private int colorCurrent;
    private int colorNormal;

    /**
     * 文本的省略结果与宽度按「这一份歌词 + 当前宽度」缓存一次。
     *
     * <p>滚动逼近期间 onDraw 每帧都会进来，而可见行有近十行：每行做
     * {@code TextUtils.ellipsize} + {@code measureText} 等于每帧二十次 JNI 字形测量。
     * 歌词对象不可变、字号固定，只有宽度/方言档位变化才需要重算。
     *
     * <p>失效键里带上 inset 而不只是宽度：sw 档位变化时 Activity 不重建
     *（manifest 声明了 configChanges），dimen 会变但宽度未必变。
     */
    private String[] cachedTexts = new String[0];
    private float[] cachedWidths = new float[0];
    private Lyrics cacheLyrics;
    private int cacheWidth = -1;
    private int cacheInset = -1;
    private int cacheCount = -1;
    private float cacheTextSize = -1f;
    private boolean cachePlain;

    public LyricsView(Context context) {
        this(context, null);
    }

    public LyricsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        // 从尺寸资源读取：车机档的 fontScale 已由 MainActivity.attachBaseContext 应用，
        // getDimension 会把它算进去，无需在这里重复放大。
        textSize = getResources().getDimension(R.dimen.lyrics_text_size);
        paint.setTextSize(textSize);
        paint.setTextAlign(Paint.Align.LEFT);
        // 行距放宽：原来 1.75 倍偏紧凑，中文歌词上下笔画容易挨在一起。
        lineHeight = textSize * 2f;
        colorCurrent = getResources().getColor(R.color.stage_text);
        colorNormal = 0x66F2F2F7;

        scroller = new OverScroller(context);
        detector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                scroller.forceFinished(true);
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                suspendFollow();
                offset = clamp(offset + distanceY);
                invalidate();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                suspendFollow();
                scroller.fling(0, (int) offset, 0, (int) -velocityY,
                        0, 0, (int) minOffset(), (int) maxOffset());
                invalidate();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                // 真正的点击交给 onTouchEvent 统一走 performClick（无障碍要求）
                clickPending = true;
                return true;
            }
        });
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 暂停自动跟随，并在若干秒后重新接上。 */
    private void suspendFollow() {
        following = false;
        removeCallbacks(resumeFollow);
        postDelayed(resumeFollow, FOLLOW_RESUME_MS);
    }

    /** 换一首歌的歌词。 */
    public void setLyrics(Lyrics lyrics) {
        this.lyrics = lyrics;
        this.plainMode = lyrics != null && !lyrics.isSynced();
        this.currentIndex = -1;
        this.offset = 0f;
        this.targetOffset = 0f;
        this.following = true;
        removeCallbacks(resumeFollow);
        scroller.forceFinished(true);
        invalidate();
    }

    public Lyrics getLyrics() {
        return lyrics;
    }

    /** 跟随播放进度：把当前行移到焦点位置。 */
    public void setPosition(int positionMs) {
        if (lyrics == null || plainMode) return;
        int index = lyrics.indexAt(positionMs);
        if (index == currentIndex) return;
        currentIndex = index;
        if (following) {
            targetOffset = focusOffset(index);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (lyrics == null || lyrics.isEmpty()) return;
        ensureTextCache();

        if (scroller.computeScrollOffset()) {
            offset = scroller.getCurrY();
        }
        if (following && Math.abs(targetOffset - offset) > 0.5f) {
            // 指数逼近：既跟得上，又不会一跳一跳
            offset += (targetOffset - offset) * 0.22f;
            postInvalidateOnAnimation();
        }

        if (plainMode) {
            drawPlain(canvas);
            return;
        }
        drawTimed(canvas);
    }

    /** 只有歌词、宽度、尺寸档位或字号变化时才重新测量每一行。 */
    private void ensureTextCache() {
        int width = getWidth();
        int inset = UiDimens.px(getContext(), R.dimen.lyrics_inset);
        int count = plainMode ? lyrics.getPlainLines().size() : lyrics.getLines().size();
        if (cacheLyrics == lyrics && cacheWidth == width && cacheInset == inset
                && cacheCount == count && cacheTextSize == textSize && cachePlain == plainMode) {
            return;
        }
        cacheLyrics = lyrics;
        cacheWidth = width;
        cacheInset = inset;
        cacheCount = count;
        cacheTextSize = textSize;
        cachePlain = plainMode;

        if (count != cachedTexts.length) {
            cachedTexts = new String[count];
            cachedWidths = new float[count];
        }
        int available = width - inset;
        for (int i = 0; i < count; i++) {
            String source = plainMode
                    ? lyrics.getPlainLines().get(i)
                    : lyrics.getLines().get(i).getText();
            String text = ellipsize(source, available);
            cachedTexts[i] = text;
            cachedWidths[i] = text.length() == 0 ? 0f : paint.measureText(text);
        }
    }

    private void drawPlain(Canvas canvas) {
        int count = lyrics.getPlainLines().size();
        float y = getHeight() / 2f - (count - 1) * lineHeight / 2f;
        paint.setColor(colorNormal);
        for (int i = 0; i < count; i++) {
            String text = cachedTexts[i];
            if (text.length() == 0) {
                y += lineHeight;
                continue;
            }
            canvas.drawText(text, (getWidth() - cachedWidths[i]) / 2f, y, paint);
            y += lineHeight;
        }
    }

    private void drawTimed(Canvas canvas) {
        int count = lyrics.getLines().size();
        float focusY = getHeight() * FOCUS_RATIO;
        float top = focusY - offset;
        int first = (int) Math.floor((offset - focusY) / lineHeight) - 1;
        if (first < 0) first = 0;
        for (int i = first; i < count; i++) {
            float y = top + i * lineHeight;
            if (y < -lineHeight || y > getHeight() + lineHeight) continue;
            boolean current = i == currentIndex;
            paint.setColor(current ? colorCurrent : colorNormal);
            String text = cachedTexts[i];
            if (text.length() == 0) continue;
            canvas.drawText(text, (getWidth() - cachedWidths[i]) / 2f, y, paint);
        }
    }

    /** 可用宽度由调用方传入，避免每行都查一次资源表。 */
    private String ellipsize(String text, int available) {
        if (text == null) return "";
        String trimmed = text.trim();
        if (trimmed.length() == 0) return "";
        if (available <= 0) return trimmed;
        return TextUtils.ellipsize(trimmed, paint, available, TextUtils.TruncateAt.END).toString();
    }

    /**
     * 第 index 行落在焦点位置时需要的滚动偏移。
     *
     * <p>绘制时第 i 行的基线画在 {@code focusY - offset + i * lineHeight}，
     * 要让它正好落在焦点上，offset 就等于 {@code i * lineHeight}。
     */
    private float focusOffset(int index) {
        if (index < 0) return 0f;
        return index * lineHeight;
    }

    /** 第一行在焦点位置时是最小偏移：再往上没有内容了。 */
    private float minOffset() {
        return 0f;
    }

    /** 最后一行在焦点位置时是最大偏移。 */
    private float maxOffset() {
        if (lyrics == null) return 0f;
        int count = lyrics.isSynced() ? lyrics.getLines().size() : lyrics.getPlainLines().size();
        if (count <= 1) return 0f;
        return (count - 1) * lineHeight;
    }

    private float clamp(float value) {
        return Math.max(minOffset(), Math.min(maxOffset(), value));
    }


    @Override
    public boolean onTouchEvent(MotionEvent event) {
        boolean handled = detector.onTouchEvent(event);
        // 拖动结束不算点击：只有手势判定为轻点时才通知外部
        if (event.getActionMasked() == MotionEvent.ACTION_UP && clickPending) {
            clickPending = false;
            performClick();
        }
        return handled;
    }

    /** 轻点歌词区：通知外部切回封面（无障碍要求点击走 performClick）。 */
    @Override
    public boolean performClick() {
        super.performClick();
        if (listener != null) listener.onLyricsTap();
        return true;
    }
}
