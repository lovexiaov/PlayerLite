package cn.lovexiaov.lite.player.ui;

import android.graphics.Rect;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.manager.PlaybackController;
import cn.lovexiaov.lite.player.core.model.MediaItem;

/**
 * 视频舞台宿主：把「一块常驻的 SurfaceView」和「它此刻该待的位置」解绑。
 *
 * <p>为什么需要这一层：SurfaceView 一旦离开窗口（被 remove、或随 Activity 重建），
 * 系统就销毁它的 Surface，播放器必须重新 setSurface 并 seek，画面必然断一下。
 * 所以舞台必须是根布局的常驻子节点，**全程不 remove/add**，换位置只改
 * {@link FrameLayout.LayoutParams}（尺寸变化只是 resize，不重建 Surface）。
 *
 * <p>布局里留了两个空槽位：竖屏列表顶部的 {@code stageSlotInline}（16:9 带）与
 * 横屏面板视觉区的 {@code stageSlotPanel}。舞台在每次布局完成后读一次当前槽位的
 * 屏幕坐标，把自己贴上去——因此 tab 切换、分栏宽度变化、状态栏显隐都不需要
 * 额外通知，几何自洽。
 *
 * <p>四种模式：
 * <ul>
 *   <li>{@link #MODE_INLINE} 竖屏内联：贴住列表顶部槽位，高度按 16:9 自己算；</li>
 *   <li>{@link #MODE_PANEL} 横屏分栏：贴住右侧面板的视觉区，画面在盒内信箱化；</li>
 *   <li>{@link #MODE_FULL} 全屏：铺满根布局；</li>
 *   <li>{@link #MODE_HIDDEN} 不显示（音频条目、播放页覆盖、空态）。</li>
 * </ul>
 */
final class VideoStageHost implements SurfaceHolder.Callback, ViewTreeObserver.OnGlobalLayoutListener {

    static final int MODE_HIDDEN = 0;
    static final int MODE_INLINE = 1;
    static final int MODE_PANEL = 2;
    static final int MODE_FULL = 3;

    private final View root;
    private final AspectFrameLayout stage;
    private final SurfaceView surface;
    private final View slotInline;
    private final View slotPanel;
    private final VideoControls controls;
    private final PlaybackController controller;

    private final int[] rootLocation = new int[2];
    private final int[] slotLocation = new int[2];

    private int mode = MODE_HIDDEN;
    /** 上一次贴上去的几何，用来跳过多余的 requestLayout（每帧都设会打乱布局节奏）。 */
    private int appliedLeft = Integer.MIN_VALUE;
    private int appliedTop = Integer.MIN_VALUE;
    private int appliedWidth = Integer.MIN_VALUE;
    private int appliedHeight = Integer.MIN_VALUE;

    VideoStageHost(View root, AspectFrameLayout stage, View slotInline, View slotPanel,
                   PlaybackController controller, VideoControls.Listener listener) {
        this.root = root;
        this.stage = stage;
        this.surface = (SurfaceView) stage.findViewById(R.id.videoSurface);
        this.slotInline = slotInline;
        this.slotPanel = slotPanel;
        this.controller = controller;

        // SurfaceView 默认在窗口上打洞，洞里普通 View 一律不绘制：降到媒体层之后，
        // 控制层、标题、错误遮罩才真正画在画面之上。
        surface.setZOrderMediaOverlay(true);
        surface.getHolder().addCallback(this);

        controls = new VideoControls(stage, controller, listener);
        stage.setVisibility(View.GONE);
        root.getViewTreeObserver().addOnGlobalLayoutListener(this);
    }

    int mode() {
        return mode;
    }

    /** 切换舞台位置。只有隐藏/显示会动可见性，其余情况都只改几何。 */
    void setMode(int next) {
        if (mode == next) {
            syncToSlot();
            return;
        }
        mode = next;
        if (next == MODE_HIDDEN) {
            stage.setVisibility(View.GONE);
            appliedLeft = appliedTop = appliedWidth = appliedHeight = Integer.MIN_VALUE;
            return;
        }
        if (stage.getVisibility() != View.VISIBLE) stage.setVisibility(View.VISIBLE);
        // 内联时高度由 16:9 算；分栏与全屏按槽位给定尺寸铺满（比例交给内部画面盒）
        stage.setFill(next != MODE_INLINE);
        // 右栏比整屏窄得多，传输行要收成「快退 / 播放 / 快进 / 全屏」
        controls.setCompact(next == MODE_PANEL);
        appliedWidth = Integer.MIN_VALUE;
        syncToSlot();
    }

    /** 槽位显隐由 Activity 控制：横屏时内联槽位让位给右栏画面。 */
    void setInlineSlotVisible(boolean visible) {
        if (slotInline == null) return;
        int want = visible ? View.VISIBLE : View.GONE;
        if (slotInline.getVisibility() != want) {
            slotInline.setVisibility(want);
            appliedWidth = Integer.MIN_VALUE;
        }
    }

    /**
     * 贴住当前槽位。
     *
     * <p>用「屏幕坐标相减」而不是 getLeft/getTop：槽位的直接父节点各不相同
     * （列表 / 面板视觉区），只有窗口坐标是同一个参照系。
     */
    private void syncToSlot() {
        if (mode == MODE_HIDDEN || stage.getVisibility() != View.VISIBLE) return;
        View slot = mode == MODE_FULL ? root : (mode == MODE_INLINE ? slotInline : slotPanel);
        if (slot == null || slot.getWidth() <= 0 || slot.getHeight() <= 0) return;

        int left;
        int top;
        int width;
        int height;
        if (slot == root) {
            // 全屏时根布局会延伸到系统栏底下，直接拿 getHeight 会把底部控制条
            // 铺到窗口之外（实测 1280×720 屏裁掉 48px）。改用「窗口可见区域」，
            // 状态栏/导航栏收起与否都能拿到真正能画的矩形。
            Rect visible = new Rect();
            root.getWindowVisibleDisplayFrame(visible);
            left = 0;
            top = 0;
            width = visible.width() > 0 ? visible.width() : slot.getWidth();
            height = visible.height() > 0 ? visible.height() : slot.getHeight();
        } else {
            root.getLocationInWindow(rootLocation);
            slot.getLocationInWindow(slotLocation);
            left = slotLocation[0] - rootLocation[0];
            top = slotLocation[1] - rootLocation[1];
            width = slot.getWidth();
            height = mode == MODE_INLINE
                    ? FrameLayout.LayoutParams.WRAP_CONTENT : slot.getHeight();
        }

        if (left == appliedLeft && top == appliedTop
                && width == appliedWidth && height == appliedHeight) {
            return;
        }
        appliedLeft = left;
        appliedTop = top;
        appliedWidth = width;
        appliedHeight = height;

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) stage.getLayoutParams();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = left;
        lp.topMargin = top;
        lp.width = width;
        lp.height = height;
        stage.setLayoutParams(lp);
    }

    @Override
    public void onGlobalLayout() {
        syncToSlot();
    }

    // ------------------------------------------------------------------ 控制层转发

    void bindItem(MediaItem item) {
        controls.bindItem(item);
    }

    void onState(PlaybackController.State state) {
        controls.onState(state);
    }

    void onProgress(int position, int duration) {
        controls.onProgress(position, duration);
    }

    void onFirstFrame() {
        controls.onFirstFrame();
    }

    void onVideoSize(int width, int height) {
        controls.onVideoSize(width, height);
    }

    void showErrorDetail(String detail) {
        controls.showErrorDetail(detail);
    }

    void refreshPoster() {
        controls.refreshPoster();
    }

    void setFullscreen(boolean fullscreen) {
        controls.setFullscreen(fullscreen);
    }

    void setOverlayEnabled(boolean enabled) {
        controls.setOverlayEnabled(enabled);
    }

    void refreshMetrics() {
        controls.refreshMetrics();
    }

    void release() {
        ViewTreeObserver observer = root.getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
        controls.release();
    }

    // ------------------------------------------------------------------ Surface

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        // Surface 是新建的，里面没有上一帧可停，占位图要补回来
        controls.onSurfaceRecreated();
        controller.attachSurface(holder);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        controller.attachSurface(holder);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        controller.detachSurface(holder);
    }
}
