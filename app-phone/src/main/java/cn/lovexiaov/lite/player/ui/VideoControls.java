package cn.lovexiaov.lite.player.ui;

import android.graphics.Bitmap;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.data.ArtworkLoader;
import cn.lovexiaov.lite.player.core.data.Settings;
import cn.lovexiaov.lite.player.core.manager.PlaybackController;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.util.TimeFormatter;

/**
 * 视频舞台的控制层：显隐节奏、进度拖动、±10s、错误遮罩与徽标。
 *
 * <p>显隐规则来自调研结论：播放中 3 秒淡出、暂停常显（用户此刻在做决定）、
 * 任何一次交互都重置计时。横屏分栏时控制权交给右侧常驻面板，
 * 这里通过 {@link #setOverlayEnabled(boolean)} 整体关闭，避免两套控件同时出现。
 */
final class VideoControls implements View.OnClickListener, SeekBar.OnSeekBarChangeListener {

    interface Listener {
        void onFullscreenToggle();
    }

    private static final long AUTO_HIDE_DELAY_MS = 3000L;
    private static final int SKIP_STEP_MS = 10000;

    private final PlaybackController controller;
    private final Listener listener;
    private final View root;
    private final Handler handler = new Handler();
    private final float density;
    private int titleMarginPx;
    private boolean fullscreen;

    private final AspectFrameLayout box;
    private final View tapLayer;
    private final View controls;
    private final View art;
    private final TextView hint;
    private final TextView title;
    private final TextView position;
    private final TextView duration;
    private final TextView bubble;
    private final ImageButton fullscreenButton;
    private final ImageButton exitButton;
    private final TextView badge;
    private final View errorMask;
    private final TextView errorDetail;
    private final SeekBar seek;
    private final ImageButton playButton;
    private final ImageButton prevButton;
    private final ImageButton nextButton;
    private final LinearLayout transport;
    /** 控制层淡隐后留在左下角的进度胶囊；点它唤回完整控制 */
    private final View chip;
    private final ProgressBar chipProgress;
    private final TextView chipTime;
    private final MotifDrawable artDrawable;
    private final ArtworkDrawable artworkDrawable;
    private final ArtworkLoader artworkLoader;
    /** 舞台海报按全屏尺寸取图：竖屏舞台只有 16:9，但全屏后同一张图会被放大。 */
    private final int posterPx;
    private final int textColor;

    private boolean overlayEnabled = true;
    /** 停靠面板很窄（横屏右栏约 300dp），六个触摸目标排不下，只留精确定位那几个。 */
    private boolean compact;
    private boolean multiItem;
    private boolean controlsVisible = true;
    private boolean dragging;
    private boolean playing;
    private boolean failed;
    /** 当前条目是否已经有真实画面（首帧上屏）。 */
    private boolean frameReady;
    /**
     * 画面上「有东西可看」：新条目的首帧，或换条前停住的上一帧。
     *
     * <p>换条时 Surface 里还留着上一条的最后一帧，让它在原地停一会儿比铺一张
     * 占位封面安静得多——后者在缩略图生成不出来时就是一块灰底，切一次跳一次。
     */
    private boolean frameCovered;
    /** 当前播放项是不是视频。单个控制器同时承载音频，音频的进度不能出现在舞台上。 */
    private boolean videoActive;
    private int durationMs;
    /** 海报跟的是哪一条，迟到结果据此丢弃。 */
    private MediaItem posterItem;

    /**
     * 首帧兜底：个别机器不回调 {@code MEDIA_INFO_VIDEO_RENDERING_START}，
     * 若一直等下去占位图会把画面永久盖住。进度已经在走就说明解码正常，让开。
     */
    /** 首帧兜底最多轮询 30 次（12s），避免异常片源上永久 400ms 一次 binder 查询。 */
    private static final int FIRST_FRAME_MAX_RETRIES = 30;
    private int firstFrameRetries;

    private final Runnable firstFrameFallback = new Runnable() {
        @Override
        public void run() {
            if (!playing || frameReady) return;
            if (controller.getPosition() <= 0) {
                if (++firstFrameRetries < FIRST_FRAME_MAX_RETRIES) {
                    handler.postDelayed(this, 400L);
                }
                return;
            }
            frameReady = true;
            frameCovered = true;
            art.setVisibility(View.GONE);
        }
    };

    private final Runnable hideRunnable = new Runnable() {
        @Override
        public void run() {
            if (playing && !dragging) setControlsVisible(false);
        }
    };

    /** 徽标与淡出动画的 Runnable 提为字段，避免状态切换时堆积同职责的延时任务。 */
    private final Runnable hideBadgeRunnable = new Runnable() {
        @Override
        public void run() {
            if (playing) badge.setVisibility(View.GONE);
        }
    };

    private final Runnable fadeOutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!controlsVisible) controls.setVisibility(View.GONE);
        }
    };

    private IconDrawable iconPlay;
    private IconDrawable iconPause;

    VideoControls(View root, PlaybackController controller, Listener listener) {
        this.controller = controller;
        this.listener = listener;
        this.root = root;
        this.density = root.getResources().getDisplayMetrics().density;

        box = (AspectFrameLayout) root.findViewById(R.id.videoBox);
        box.setFitAvailable(true);
        tapLayer = root.findViewById(R.id.stageTap);
        controls = root.findViewById(R.id.stageControls);
        art = root.findViewById(R.id.stageArt);
        hint = (TextView) root.findViewById(R.id.stageHint);
        title = (TextView) root.findViewById(R.id.stageTitle);
        position = (TextView) root.findViewById(R.id.stagePosition);
        duration = (TextView) root.findViewById(R.id.stageDuration);
        bubble = (TextView) root.findViewById(R.id.seekBubble);
        fullscreenButton = (ImageButton) root.findViewById(R.id.stageFullscreen);
        exitButton = (ImageButton) root.findViewById(R.id.stageExit);
        exitButton.setOnClickListener(this);
        badge = (TextView) root.findViewById(R.id.stageBadge);
        errorMask = root.findViewById(R.id.stageError);
        errorDetail = (TextView) root.findViewById(R.id.stageErrorDetail);
        seek = (SeekBar) root.findViewById(R.id.stageSeek);
        playButton = (ImageButton) root.findViewById(R.id.stagePlay);
        prevButton = (ImageButton) root.findViewById(R.id.stagePrev);
        nextButton = (ImageButton) root.findViewById(R.id.stageNext);
        transport = (LinearLayout) root.findViewById(R.id.stageTransport);
        chip = root.findViewById(R.id.stageChip);
        chipProgress = (ProgressBar) root.findViewById(R.id.stageChipProgress);
        chipTime = (TextView) root.findViewById(R.id.stageChipTime);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setControlsVisible(true);
            }
        });

        textColor = root.getResources().getColor(R.color.stage_text);
        refreshMetrics();

        artDrawable = new MotifDrawable(0f, 0f, 0f, density);
        artDrawable.setWide(true);
        artworkDrawable = new ArtworkDrawable(0f, 0f, 0f, density);
        artworkLoader = ArtworkLoader.getInstance(root.getContext());
        posterPx = Math.min(640, root.getResources().getDisplayMetrics().widthPixels);
        art.setBackground(artDrawable);

        tapLayer.setOnClickListener(this);
        playButton.setOnClickListener(this);
        root.findViewById(R.id.stageRewind).setOnClickListener(this);
        root.findViewById(R.id.stageForward).setOnClickListener(this);
        prevButton.setOnClickListener(this);
        nextButton.setOnClickListener(this);
        fullscreenButton.setOnClickListener(this);
        root.findViewById(R.id.stageRetry).setOnClickListener(this);
        root.findViewById(R.id.stageNextItem).setOnClickListener(this);
        seek.setOnSeekBarChangeListener(this);

        updatePlayIcon(false);
        ((ImageButton) root.findViewById(R.id.stageRewind)).setImageDrawable(
                new IconDrawable(IconDrawable.SKIP_BACK, textColor));
        ((ImageButton) root.findViewById(R.id.stageForward)).setImageDrawable(
                new IconDrawable(IconDrawable.SKIP_FORWARD, textColor));
        prevButton.setImageDrawable(new IconDrawable(IconDrawable.PREV, textColor));
        nextButton.setImageDrawable(new IconDrawable(IconDrawable.NEXT, textColor));
        fullscreenButton.setImageDrawable(new IconDrawable(IconDrawable.FULLSCREEN, textColor));
        // 退出全屏图标常驻画面之上（布局里放在控制层外，不随淡隐消失），用白色保证深色画面上清晰
        exitButton.setImageDrawable(new IconDrawable(IconDrawable.EXIT_FULLSCREEN, 0xFFFFFFFF));
        setFullscreen(false);
    }

    /** 停靠面板里收起「上一条/下一条」：48dp × 6 在 300dp 宽的面板里必然溢出。 */
    void setCompact(boolean compact) {
        if (this.compact == compact) return;
        this.compact = compact;
        applyTransport();
    }

    /**
     * 队列只有一条时「上一条/下一条」点了也只是重播同一条，那是死按钮；
     * 窄面板里它们还会把传输行撑出边界。
     */
    private void applyTransport() {
        int visibility = multiItem && !compact ? View.VISIBLE : View.GONE;
        prevButton.setVisibility(visibility);
        nextButton.setVisibility(visibility);
    }

    void setOverlayEnabled(boolean enabled) {
        // 幂等：切条目时 Activity 每次都会调一遍，若每次都把控制层拉出来，
        // 正在播放（控制层已淡出）的状态下切视频就会"啪"地弹出一条控制栏再淡回去。
        // 只在「真正从关到开」时补一次亮相——那是用户刚从音频切到视频，需要看到控件。
        boolean entering = enabled && !overlayEnabled;
        overlayEnabled = enabled;
        tapLayer.setClickable(enabled && videoActive);
        if (!enabled || !videoActive) {
            controls.setVisibility(View.GONE);
            controlsVisible = false;
            handler.removeCallbacks(hideRunnable);
            syncChip();
        } else if (entering && !failed) {
            // 出错时舞台交给错误遮罩，控制层再浮上来会压住「重试 / 下一条」
            setControlsVisible(true);
            scheduleHide();
        } else {
            syncChip();
        }
    }

    /** 切换视频时重置舞台上的标题、占位封面与进度；音频或空状态走占位。 */
    void bindItem(MediaItem item) {
        boolean video = item != null && item.isVideo();
        // 视频换视频：上一帧继续停在画面上，等新首帧到了再替换，中间不铺占位图。
        // 其余情况（首次播放、从音频切过来、Surface 刚重建过）没有可停的画面，用占位兜底。
        boolean holdPreviousFrame = video && frameCovered;
        frameReady = false;
        frameCovered = holdPreviousFrame;
        handler.removeCallbacks(firstFrameFallback);
        firstFrameRetries = 0;
        posterItem = item;
        videoActive = video;
        tapLayer.setClickable(overlayEnabled && video);
        errorMask.setVisibility(View.GONE);
        errorDetail.setVisibility(View.GONE);
        badge.setVisibility(View.GONE);
        multiItem = controller.getPlaylist().size() > 1;
        applyTransport();

        if (!video) {
            frameCovered = false;
            title.setText("");
            hint.setVisibility(View.VISIBLE);
            art.setVisibility(View.VISIBLE);
            durationMs = 0;
            seek.setProgress(0);
            position.setText(TimeFormatter.format(0));
            duration.setText(TimeFormatter.format(0));
            box.setAspectRatio(16f / 9f);
            setControlsVisible(false);
            bindPoster();
            return;
        }
        title.setText(item.getTitle());
        artDrawable.setMediaId(item.getId());
        hint.setVisibility(View.GONE);
        art.setVisibility(View.VISIBLE);
        durationMs = item.getDurationMs();
        seek.setMax(Math.max(1, durationMs / 1000));
        // 用播放器的真实进度初始化，而不是一律归零：切换视频时播放器刚开、位置本就是 0；
        // 旋转/全屏重建后进度仍在，直接读它能避免进度条先闪回 0 再跳回，看起来像从头播放。
        int currentPos = controller.getPosition();
        seek.setProgress(Math.max(0, Math.min(currentPos / 1000, seek.getMax())));
        position.setText(TimeFormatter.format(currentPos));
        duration.setText(TimeFormatter.format(durationMs));
        box.setAspectRatio(item.getAspectRatio());
        bindPoster();
    }

    /** 开关切换后由 Activity 调用，重新决定占位画面用真实封面还是几何封面。 */
    void refreshPoster() {
        bindPoster();
    }

    /**
     * 舞台占位画面（首帧未到、暂停前后、出错时露出）。
     *
     * <p>只有视频用真实封面：音频条目的舞台是「未选择视频」的占位，放一张专辑封面只会让人
     * 以为正在放视频。取不到封面或开关关闭时，仍然用宽画幅几何封面。
     */
    private void bindPoster() {
        MediaItem item = posterItem;
        boolean enabled = Settings.isArtworkEnabled(art.getContext());
        Bitmap cached = enabled && item != null && item.isVideo()
                ? artworkLoader.cached(item, posterPx) : null;

        if (cached != null) {
            artworkDrawable.setBitmap(cached);
            if (art.getBackground() != artworkDrawable) art.setBackground(artworkDrawable);
            return;
        }

        artworkDrawable.setBitmap(null);
        if (item != null) artDrawable.setMediaId(item.getId());
        if (art.getBackground() != artDrawable) art.setBackground(artDrawable);
        if (!enabled || item == null || !item.isVideo()) return;

        final long id = item.getId();
        artworkLoader.load(item, posterPx, new ArtworkLoader.Callback() {
            @Override
            public void onLoaded(long loadedId, Bitmap bitmap) {
                if (bitmap == null || posterItem == null || posterItem.getId() != loadedId) return;
                artworkDrawable.setBitmap(bitmap);
                if (art.getBackground() != artworkDrawable) art.setBackground(artworkDrawable);
            }
        });
    }

    void setFullscreen(boolean fullscreen) {
        this.fullscreen = fullscreen;
        // 全屏时出口固定在右下角并常驻（不随控制层淡隐），底部那枚「进入全屏」图标让位
        exitButton.setVisibility(fullscreen ? View.VISIBLE : View.GONE);
        fullscreenButton.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        // 传输行给右下出口留一条独占通道，否则「下一集」会被出口的暗底压住
        int reserve = 0;
        if (fullscreen) {
            reserve = UiDimens.px(root.getContext(), R.dimen.touch_target)
                    + UiDimens.px(root.getContext(), R.dimen.gap_md);
        }
        transport.setPadding(0, 0, reserve, 0);
        syncChip();
    }

    /** 屏幕档位变化后重读标题边距，保持控制层与画面几何一致。 */
    void refreshMetrics() {
        int margin = UiDimens.px(root.getContext(), R.dimen.stage_title_margin_start);
        if (margin == titleMarginPx) return;
        titleMarginPx = margin;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) title.getLayoutParams();
        lp.leftMargin = margin;
        title.setLayoutParams(lp);
    }

    /** 状态变化后统一刷新图标、徽标、错误遮罩与淡出计时。 */
    void onState(PlaybackController.State state) {
        if (!videoActive) return;
        playing = state == PlaybackController.State.PLAYING;
        failed = state == PlaybackController.State.ERROR;
        updatePlayIcon(playing);
        playButton.setContentDescription(playButton.getContext().getString(
                playing ? R.string.action_pause : R.string.action_play));

        if (state == PlaybackController.State.ERROR) {
            frameReady = false;
            frameCovered = false;
        }
        // 占位图让位的时机是「首帧真的上屏」，不是 PLAYING：
        // start() 之后解码器往往还要几十到几百毫秒，早收一帧就是一次黑屏闪烁。
        art.setVisibility(frameCovered ? View.GONE : View.VISIBLE);
        if (state == PlaybackController.State.PLAYING && !frameReady) {
            handler.removeCallbacks(firstFrameFallback);
            handler.postDelayed(firstFrameFallback, 1200L);
        }

        errorMask.setVisibility(state == PlaybackController.State.ERROR
                ? View.VISIBLE : View.GONE);
        if (state != PlaybackController.State.ERROR) {
            errorDetail.setVisibility(View.GONE);
        }

        if (state == PlaybackController.State.PREPARING) {
            // 准备中只留居中小徽标：此刻把整条控制栏拉出来，用户看到的就是
            // 「画面 → 占位图 + 一排控件 → 画面」的闪烁。控件在不在这里并不影响起播。
            showBadge(R.string.badge_preparing);
            handler.removeCallbacks(hideRunnable);
        } else if (state == PlaybackController.State.PAUSED) {
            showBadge(R.string.badge_paused);
        } else if (state == PlaybackController.State.ENDED) {
            showBadge(R.string.badge_ended);
        } else {
            badge.setVisibility(View.GONE);
        }

        if (state == PlaybackController.State.ERROR) {
            setControlsVisible(false);
            handler.removeCallbacks(hideRunnable);
        } else if (playing) {
            scheduleHide();
        } else if (state != PlaybackController.State.PREPARING) {
            // 暂停 / 播完时控制层常显（用户此刻要做决定）；准备中保持原样，
            // 不在这里把它弹出来——见上面 PREPARING 分支的说明。
            handler.removeCallbacks(hideRunnable);
            setControlsVisible(true);
        }
    }

    /** 首帧已渲染：收掉占位图，画面交给 Surface。 */
    void onFirstFrame() {
        if (!videoActive) return;
        handler.removeCallbacks(firstFrameFallback);
        if (frameReady) return;
        frameReady = true;
        frameCovered = true;
        art.setVisibility(View.GONE);
    }

    /**
     * Surface 被系统重建过（旋转、进出窗口），里面那帧已经没了，
     * 停帧策略失效，必须回到占位图，否则就是一块黑。
     *
     * <p>这里不能因为 frameReady 为 true 就跳过：那恰恰是「画面正在显示」的时候，
     * 一旦 Surface 重建，旧帧随之销毁；而 MediaPlayer 的 {@code setSurface} 不会再
     * 回调 {@code MEDIA_INFO_VIDEO_RENDERING_START}，占位图不恢复、也没有首帧信号
     * 来收掉它，播放器就一直对着一块空 Surface 播——这正是偶发黑屏的根因。
     */
    void onSurfaceRecreated() {
        if (!videoActive) return;
        // Surface 重建后旧帧已不存在，重新等一次首帧（VLC 会重新收到 Event.Vout）
        frameReady = false;
        frameCovered = false;
        art.setVisibility(View.VISIBLE);
        // 重绑后重挂首帧兜底：系统解码器 setSurface 后不再发 RENDERING_START，
        // 靠这条在进度开始走时把占位图收掉，避免它永久盖住画面。
        handler.removeCallbacks(firstFrameFallback);
        firstFrameRetries = 0;
        if (playing) {
            handler.postDelayed(firstFrameFallback, 1200L);
        }
    }

    void onProgress(int pos, int dur) {
        if (!videoActive) return;
        if (dur > 0) durationMs = dur;
        int seconds = Math.max(1, durationMs / 1000);
        if (seek.getMax() != seconds) seek.setMax(seconds);
        if (!dragging) {
            seek.setProgress(Math.max(0, Math.min(pos / 1000, seconds)));
            position.setText(TimeFormatter.format(pos));
        }
        duration.setText(TimeFormatter.format(durationMs));
        if (chipProgress != null) {
            int progress = durationMs > 0 ? (int) (pos * 1000L / durationMs) : 0;
            chipProgress.setProgress(Math.max(0, Math.min(progress, 1000)));
            chipTime.setText(root.getContext().getString(R.string.time_pair,
                    TimeFormatter.format(pos), TimeFormatter.format(durationMs)));
        }
    }

    /** 错误态的封装/编码探测结果，由 Activity 在后台探测后回填。 */
    void showErrorDetail(String detail) {
        if (detail == null || detail.length() == 0) {
            errorDetail.setVisibility(View.GONE);
            return;
        }
        errorDetail.setText(detail);
        errorDetail.setVisibility(errorMask.getVisibility() == View.VISIBLE
                ? View.VISIBLE : View.GONE);
    }

    void onVideoSize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        box.setAspectRatio((float) width / height);
    }

    void release() {
        handler.removeCallbacks(hideRunnable);
        handler.removeCallbacks(hideBadgeRunnable);
        handler.removeCallbacks(firstFrameFallback);
        seek.setOnSeekBarChangeListener(null);
    }

    private void showBadge(int textRes) {
        badge.setText(textRes);
        badge.setVisibility(View.VISIBLE);
        // 播放中不常驻徽标，避免遮挡画面
        if (playing) {
            handler.removeCallbacks(hideBadgeRunnable);
            handler.postDelayed(hideBadgeRunnable, 1200L);
        }
    }

    private void updatePlayIcon(boolean isPlaying) {
        if (iconPlay == null) {
            iconPlay = new IconDrawable(IconDrawable.PLAY, textColor);
            iconPause = new IconDrawable(IconDrawable.PAUSE, textColor);
        }
        playButton.setImageDrawable(isPlaying ? iconPause : iconPlay);
    }

    private void setControlsVisible(boolean visible) {
        if (!overlayEnabled || !videoActive || (visible && failed)) {
            controls.setVisibility(View.GONE);
            controlsVisible = false;
            syncChip();
            return;
        }
        if (controlsVisible == visible && controls.getVisibility() == View.VISIBLE) return;
        controlsVisible = visible;
        if (visible) {
            controls.setVisibility(View.VISIBLE);
            controls.animate().alpha(1f).setDuration(140L).withEndAction(null).start();
        } else {
            controls.animate().alpha(0f).setDuration(160L).withEndAction(fadeOutRunnable).start();
        }
        syncChip();
    }

    /** 控制层淡出时补一条进度胶囊；淡入时收起，避免两套进度同屏。 */
    private void syncChip() {
        if (chip == null) return;
        boolean show = overlayEnabled && videoActive && !controlsVisible && !failed;
        int target = show ? View.VISIBLE : View.GONE;
        if (chip.getVisibility() != target) chip.setVisibility(target);
    }

    private void scheduleHide() {
        handler.removeCallbacks(hideRunnable);
        if (overlayEnabled && videoActive && playing) {
            handler.postDelayed(hideRunnable, AUTO_HIDE_DELAY_MS);
        }
    }

    @Override
    public void onClick(View v) {
        if (!videoActive) return;
        int id = v.getId();
        if (id == R.id.stageTap) {
            // 播放中：tap 循环 hide/visible + 定时淡出，符合沉浸式默认。
            // 暂停/结束/错误：SPEC「暂停时常显」——控制层本身就是状态表达，
            // 用户误触把它藏掉后还要再点一次才能找到重播/下一条。
            // 所以在 decision state 下 tap 只负责「保证可见」，不做翻转。
            if (playing) {
                setControlsVisible(!controlsVisible);
                if (controlsVisible) scheduleHide();
            } else {
                if (!controlsVisible) {
                    setControlsVisible(true);
                }
            }
            return;
        }
        if (!overlayEnabled && id != R.id.stageFullscreen && id != R.id.stageExit) return;

        if (id == R.id.stageExit) {
            if (listener != null) listener.onFullscreenToggle();
            return;
        }
        if (id == R.id.stagePlay) {
            controller.togglePlayPause();
        } else if (id == R.id.stageRewind) {
            skipBy(-SKIP_STEP_MS);
        } else if (id == R.id.stageForward) {
            skipBy(SKIP_STEP_MS);
        } else if (id == R.id.stageFullscreen) {
            if (listener != null) listener.onFullscreenToggle();
        } else if (id == R.id.stagePrev) {
            controller.playPrev();
        } else if (id == R.id.stageNext) {
            controller.playNext();
        } else if (id == R.id.stageRetry) {
            controller.playIndex(controller.getCurrentIndex());
        } else if (id == R.id.stageNextItem) {
            controller.playNext();
        }
        scheduleHide();
    }

    private void skipBy(int deltaMs) {
        int target = controller.getPosition() + deltaMs;
        if (target < 0) target = 0;
        int total = controller.getDuration();
        if (total > 0 && target > total) target = total;
        controller.seekTo(target);
        position.setText(TimeFormatter.format(target));
        seek.setProgress(total > 0 ? target / 1000 : 0);
    }

    @Override
    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        if (!fromUser) return;
        int ms = progress * 1000;
        position.setText(TimeFormatter.format(ms));
        showBubble(progress / (float) Math.max(1, seekBar.getMax()),
                TimeFormatter.format(ms));
        setControlsVisible(true);
    }

    @Override
    public void onStartTrackingTouch(SeekBar seekBar) {
        dragging = true;
        handler.removeCallbacks(hideRunnable);
    }

    @Override
    public void onStopTrackingTouch(SeekBar seekBar) {
        dragging = false;
        controller.seekTo(seekBar.getProgress() * 1000);
        bubble.setVisibility(View.GONE);
        scheduleHide();
    }

    /** 拖动时在滑块上方显示时间戳：进度是唯一精细交互，需要即时读数。 */
    private void showBubble(float fraction, String text) {
        bubble.setText(text);
        bubble.setVisibility(View.VISIBLE);
        int width = seek.getWidth();
        if (width <= 0) return;
        int inner = width - seek.getPaddingLeft() - seek.getPaddingRight();
        float x = seek.getPaddingLeft() + inner * Math.max(0f, Math.min(1f, fraction));
        int bubbleWidth = bubble.getWidth();
        if (bubbleWidth <= 0) {
            bubble.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            bubbleWidth = bubble.getMeasuredWidth();
        }
        float translation = x - bubbleWidth / 2f;
        float max = Math.max(0, width - bubbleWidth);
        bubble.setTranslationX(Math.max(0, Math.min(max, translation)));
    }
}
