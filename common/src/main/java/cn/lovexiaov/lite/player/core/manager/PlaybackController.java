package cn.lovexiaov.lite.player.core.manager;

import android.content.Context;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.provider.MediaStore;
import android.view.SurfaceHolder;

import cn.lovexiaov.lite.player.core.engine.VlcEngine;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.util.CodecSupport;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 单队列播放控制器：整个进程只持有一个 MediaPlayer。
 *
 * <p>所有公开方法都从 UI 线程调用；prepare 放到 IO 线程，回调统一切回主线程。
 * 切歌、错误和旋转都只改变当前 MediaPlayer 的绑定，不会并发创建多个播放器。
 *
 * <p>引擎策略是「系统优先、软解兜底」：常规文件走 MediaPlayer 的硬件解码，省电且行为稳定；
 * 只有在探测确认本机没有对应解码器、或换过读法仍失败时，才把同一条目交给
 * {@link VlcEngine}。两条链路的公开状态、进度与错误文案完全一致，UI 不需要知道用的是哪个引擎。
 */
public final class PlaybackController {

    /**
     * 播放状态。{@link #ENDED} 与 {@link #IDLE} 的区别是「当前条目还在，只是播完了」，
     * 这样播放页可以显示“已播放完毕”并允许原曲重播，而不是退回空白。
     */
    public enum State {
        IDLE,
        PREPARING,
        PLAYING,
        PAUSED,
        ENDED,
        ERROR
    }

    /** 单曲循环 / 列表循环 / 顺序（播到队尾即停）。 */
    public static final int REPEAT_OFF = 0;
    public static final int REPEAT_ALL = 1;
    public static final int REPEAT_ONE = 2;

    public interface Listener {
        void onStateChanged(State state, String message);

        void onTrackChanged(MediaItem item, int index);

        void onProgressChanged(int position, int duration);

        /** 只有视频会回调；旋转重新绑定时会按当前播放器再发一次。 */
        void onVideoSizeChanged(int width, int height);

        /**
         * 真正的首帧已经渲染到 Surface 上。
         *
         * <p>和 {@link #onStateChanged} 的 PLAYING 不是一回事：{@code start()} 返回时
         * 解码器可能还没吐出第一帧，此时收掉占位图会露出黑屏。舞台要等这个回调才切画面。
         */
        void onFirstFrame();
    }

    private static final int PROGRESS_INTERVAL_MS = 500;
    private static final float DUCK_VOLUME = 0.2f;

    /** 数据源读法：先走 MediaStore 的 content Uri，不行再退回真实文件路径。 */
    private static final int SOURCE_CONTENT_URI = 0;
    private static final int SOURCE_FILE_PATH = 1;
    /** 两种读法都失败、或探测确知本机缺解码器时，改由 libVLC 软解。 */
    private static final int SOURCE_VLC = 2;

    private static PlaybackController instance;

    private final Context context;
    private final AppExecutor executor = AppExecutor.getInstance();
    private final Handler mainHandler;
    private final AudioManager audioManager;
    private final List<MediaItem> playlist = new ArrayList<MediaItem>();

    private MediaPlayer player;
    private final VlcEngine vlcEngine;
    private boolean usingVlc;
    private int lastKnownPosition;
    /** Surface 解绑前锁定的播放位置；重绑后据此恢复画面，避免旋转/全屏后从头播放。 */
    private int rebindPositionMs = -1;
    private Listener listener;
    private SurfaceHolder surfaceHolder;
    private int currentIndex = -1;
    private State state = State.IDLE;
    private long generation;
    private boolean focusGranted;
    private boolean pausedByFocusLoss;
    private boolean shuffle;
    private int repeatMode = REPEAT_OFF;
    private int videoWidth;
    private int videoHeight;
    private int sourceStrategy = SOURCE_CONTENT_URI;
    private String lastErrorDetail;
    private final Random random = new Random();

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (state != State.PLAYING) return;
            if (rebindPositionMs >= 0) {
                // Surface 正处于「解绑→重建」窗口：部分设备此时 getCurrentPosition() 归零，
                // 读数不可信。保持进度不动，等 attachSurface 恢复后再继续上报。
                mainHandler.postDelayed(this, PROGRESS_INTERVAL_MS);
                return;
            }
            // 记录进度：MediaPlayer 失败切软解时，用这里的位置接着播，而不是从头开始
            lastKnownPosition = getPosition();
            notifyProgress(lastKnownPosition, getDuration());
            mainHandler.postDelayed(this, PROGRESS_INTERVAL_MS);
        }
    };

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    handleFocusChange(focusChange);
                }
            };

    private PlaybackController(Context context) {
        this.context = context.getApplicationContext();
        this.mainHandler = AppExecutor.getInstance().mainHandler();
        this.audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        this.vlcEngine = new VlcEngine(this.context);
    }

    public static synchronized PlaybackController getInstance(Context context) {
        if (instance == null) {
            instance = new PlaybackController(context);
        }
        return instance;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 替换当前队列并停掉旧播放；tab 切换时调用。 */
    public void setPlaylist(List<MediaItem> items) {
        setPlaylist(items, true);
    }

    /**
     * 替换队列，{@code notify=false} 时不向界面广播「空队列」。
     *
     * <p>列表点击的流程是「换队列 → 立刻播放选中项」。如果换队列时先广播一次
     * {@code onTrackChanged(null) + IDLE}，舞台会先回到「未选择视频」的占位、
     * 收起控制层，紧接着又被新条目重新点亮——一次点击看到两次翻转。
     * 这种「换完马上就要播」的场景用静默版本，界面只收到最终那一条。
     */
    public void setPlaylist(List<MediaItem> items, boolean notify) {
        stopInternal();
        playlist.clear();
        if (items != null) {
            playlist.addAll(items);
        }
        currentIndex = -1;
        if (!notify) return;
        notifyTrack(null, -1);
        notifyState(State.IDLE, null);
    }

    public List<MediaItem> getPlaylist() {
        return playlist;
    }

    public MediaItem getCurrentItem() {
        return currentIndex >= 0 && currentIndex < playlist.size()
                ? playlist.get(currentIndex)
                : null;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    public State getState() {
        return state;
    }

    public boolean isShuffle() {
        return shuffle;
    }

    public void setShuffle(boolean shuffle) {
        this.shuffle = shuffle;
    }

    public int getRepeatMode() {
        return repeatMode;
    }

    public void setRepeatMode(int repeatMode) {
        this.repeatMode = repeatMode;
    }

    public int getVideoWidth() {
        return videoWidth;
    }

    public int getVideoHeight() {
        return videoHeight;
    }

    public void playIndex(int index) {
        play(index, SOURCE_CONTENT_URI, false);
    }

    /** 最近一次失败的封装/编码描述；成功播放或换条目时清空。 */
    public String getLastErrorDetail() {
        return lastErrorDetail;
    }

    /**
     * @param retry true 表示这是「同一首换一种读法」的内部重试：内容没变，界面不该再收到
     *              一次换曲/准备中——否则降级链走三跳就会看到占位图闪三下。
     */
    private void play(int index, int source, boolean retry) {
        if (index < 0 || index >= playlist.size()) return;

        if (source == SOURCE_VLC) {
            playWithVlc(index, retry);
            return;
        }

        // 换条目：清掉上一条目遗留的 Surface 重绑位置，防止串到新曲目
        rebindPositionMs = -1;
        releasePlayer();
        currentIndex = index;
        sourceStrategy = source;
        lastErrorDetail = null;
        videoWidth = 0;
        videoHeight = 0;
        MediaItem item = playlist.get(index);
        if (retry) {
            // 只同步内部状态：界面保持「准备中」，不重发 track/state
            state = State.PREPARING;
        } else {
            notifyTrack(item, index);
            notifyState(State.PREPARING, null);
        }
        requestFocus();

        final long currentGeneration = ++generation;
        final MediaPlayer mediaPlayer = new MediaPlayer();
        player = mediaPlayer;

        try {
            mediaPlayer.setAudioStreamType(AudioManager.STREAM_MUSIC);
            if (!bindDataSource(mediaPlayer, item, source)) {
                // 这种读法根本拿不到可读数据，不必等 MediaPlayer 报错，直接换下一种
                if (source < SOURCE_FILE_PATH) {
                    play(index, source + 1, true);
                } else {
                    handlePlayError(currentGeneration, mediaPlayer,
                            "读取文件失败，文件可能已被移动", null);
                }
                return;
            }
            if (surfaceHolder != null) {
                mediaPlayer.setSurface(surfaceHolder.getSurface());
            }
            mediaPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    executor.main(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrent(currentGeneration, mediaPlayer)) return;
                            try {
                                mp.start();
                                notifyState(State.PLAYING, null);
                                startProgress();
                            } catch (IllegalStateException e) {
                                handlePlayError(currentGeneration, mediaPlayer, "播放器状态异常");
                            }
                        }
                    });
                }
            });
            mediaPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    executor.main(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrent(currentGeneration, mediaPlayer)) return;
                            if (playlist.isEmpty()) {
                                setState(State.ENDED);
                            } else {
                                handleCompletion();
                            }
                        }
                    });
                }
            });
            mediaPlayer.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override
                public void onVideoSizeChanged(MediaPlayer mp, final int width, final int height) {
                    executor.main(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrent(currentGeneration, mediaPlayer)) return;
                            if (width <= 0 || height <= 0) return;
                            videoWidth = width;
                            videoHeight = height;
                            if (listener != null) listener.onVideoSizeChanged(width, height);
                        }
                    });
                }
            });
            mediaPlayer.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override
                public boolean onInfo(MediaPlayer mp, final int what, int extra) {
                    // 3 = MEDIA_INFO_VIDEO_RENDERING_START：第一帧真的上屏了。
                    // 不能拿 PLAYING 当信号——start() 之后解码器还要几十到几百毫秒。
                    if (what != MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) return false;
                    executor.main(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrent(currentGeneration, mediaPlayer)) return;
                            notifyFirstFrame();
                        }
                    });
                    return false;
                }
            });
            mediaPlayer.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, final int what, final int extra) {
                    executor.main(new Runnable() {
                        @Override
                        public void run() {
                            if (isCurrent(currentGeneration, mediaPlayer)) {
                                handleFailure(currentGeneration, mediaPlayer, what, extra);
                            }
                        }
                    });
                    return true;
                }
            });

            executor.io(new Runnable() {
                @Override
                public void run() {
                    try {
                        mediaPlayer.prepare();
                    } catch (Exception e) {
                        executor.main(new Runnable() {
                            @Override
                            public void run() {
                                if (isCurrent(currentGeneration, mediaPlayer)) {
                                    handleFailure(currentGeneration, mediaPlayer,
                                            MediaPlayer.MEDIA_ERROR_UNKNOWN, 0);
                                }
                            }
                        });
                    }
                }
            });
        } catch (Exception e) {
            handlePlayError(currentGeneration, mediaPlayer, "无法打开该文件");
        }
    }

    /**
     * 软解兜底：队列、索引、音频焦点都不变，只把引擎换成 libVLC。
     *
     * <p>起点取失败前最后一次进度，用户不必把看了一半的片子从头再拖一遍。
     */
    private void playWithVlc(final int index, final boolean retry) {
        rebindPositionMs = -1;
        releasePlayer();
        currentIndex = index;
        sourceStrategy = SOURCE_VLC;
        videoWidth = 0;
        videoHeight = 0;
        usingVlc = true;

        final int startMs = Math.max(0, lastKnownPosition);
        lastKnownPosition = 0;
        final MediaItem item = playlist.get(index);
        if (!retry) notifyTrack(item, index);
        requestFocus();

        if (!vlcEngine.isAvailable()) {
            // so 加载不了（ABI 不匹配、系统限制）：退回原有错误路径，不要让应用闪退
            usingVlc = false;
            // 只通知一次：setState 会先发一条无文案的 ERROR，再手动发一条带文案的，
            // UI 因此刷新两遍并把错误 Toast 弹两次
            releasePlayer();
            notifyState(State.ERROR, "本机无法加载软件解码器");
            return;
        }

        if (retry) {
            state = State.PREPARING;
        } else {
            notifyState(State.PREPARING, null);
        }
        final long currentGeneration = ++generation;
        vlcEngine.setCallback(new VlcEngine.Callback() {
            @Override
            public void onStarted(int durationMs, int width, int height) {
                if (currentGeneration != generation) return;
                if (width > 0 && height > 0) applyVideoSize(width, height);
                setState(State.PLAYING);
                // libVLC 的 Playing 事件意味着 vout 已建立，等同于「首帧可显示」
                notifyFirstFrame();
                startProgress();
                if (startMs > 0) notifyProgress(startMs, durationMs);
            }

            @Override
            public void onVideoSize(int width, int height) {
                if (currentGeneration != generation) return;
                applyVideoSize(width, height);
            }

            @Override
            public void onFirstFrame() {
                if (currentGeneration != generation) return;
                notifyFirstFrame();
            }

            @Override
            public void onEnded() {
                if (currentGeneration != generation) return;
                if (playlist.isEmpty()) {
                    setState(State.ENDED);
                } else {
                    handleCompletion();
                }
            }

            @Override
            public void onError(String message) {
                if (currentGeneration != generation) return;
                lastErrorDetail = message;
                releasePlayer();
                notifyState(State.ERROR, message);
            }
        });
        vlcEngine.play(item.getContentUri(), surfaceHolder, startMs);
    }

    private void applyVideoSize(int width, int height) {
        videoWidth = width;
        videoHeight = height;
        if (listener != null) listener.onVideoSizeChanged(width, height);
    }

    public void togglePlayPause() {
        if (usingVlc) {
            if (state == State.PLAYING) {
                vlcEngine.pause();
                pauseInternal();
            } else if (state == State.PAUSED) {
                requestFocus();
                vlcEngine.resume();
                setState(State.PLAYING);
                startProgress();
            } else if (currentIndex >= 0) {
                playIndex(currentIndex);
            } else {
                notifyMessage("请先从列表选择一项");
            }
            return;
        }

        if (state == State.PLAYING && player != null) {
            try {
                player.pause();
                pauseInternal();
            } catch (IllegalStateException e) {
                handlePlayError(generation, player, "播放器状态异常");
            }
        } else if (state == State.PAUSED && player != null) {
            requestFocus();
            try {
                player.start();
                setState(State.PLAYING);
                startProgress();
            } catch (IllegalStateException e) {
                handlePlayError(generation, player, "播放器状态异常");
            }
        } else if (currentIndex >= 0) {
            playIndex(currentIndex);
        } else {
            notifyMessage("请先从列表选择一项");
        }
    }

    /** 用户点「下一条」：单曲循环也要换歌，否则按钮看起来失效。 */
    public void playNext() {
        if (playlist.isEmpty()) return;
        playIndex(userNextIndex());
    }

    public void playPrev() {
        if (playlist.isEmpty()) return;
        playIndex(userPrevIndex());
    }

    private int userNextIndex() {
        if (shuffle && playlist.size() > 1) return randomIndex();
        return (currentIndex + 1) % playlist.size();
    }

    private int userPrevIndex() {
        if (shuffle && playlist.size() > 1) return randomIndex();
        return (currentIndex - 1 + playlist.size()) % playlist.size();
    }

    /** 随机但避开当前项，避免“点下一条还在同一首”。 */
    private int randomIndex() {
        if (playlist.size() <= 1) return 0;
        int candidate = random.nextInt(playlist.size());
        if (candidate == currentIndex) candidate = (candidate + 1) % playlist.size();
        return candidate;
    }

    /** 自动播完与用户切歌语义不同：单曲循环重播、顺序模式到队尾停在 ENDED。 */
    private void handleCompletion() {
        if (repeatMode == REPEAT_ONE) {
            playIndex(currentIndex);
            return;
        }
        if (shuffle) {
            playIndex(randomIndex());
            return;
        }
        if (currentIndex + 1 < playlist.size()) {
            playIndex(currentIndex + 1);
            return;
        }
        if (repeatMode == REPEAT_ALL) {
            playIndex(0);
            return;
        }
        // 顺序播到队尾：保留当前条目并回到起点，播放键可原曲重播
        setState(State.ENDED);
        if (usingVlc) {
            vlcEngine.seekTo(0);
        } else if (player != null) {
            try {
                player.seekTo(0);
            } catch (IllegalStateException ignored) {
            }
        }
        notifyProgress(0, getDuration());
    }

    public void seekTo(int positionMs) {
        if (usingVlc) {
            if (state == State.IDLE || state == State.ERROR) return;
            int max = getDuration();
            int target = Math.max(0, Math.min(positionMs, max > 0 ? max : positionMs));
            vlcEngine.seekTo(target);
            notifyProgress(target, max);
            return;
        }
        if (player == null || state == State.IDLE || state == State.ERROR) return;
        int max = getDuration();
        int target = Math.max(0, Math.min(positionMs, max > 0 ? max : positionMs));
        try {
            // 与 Surface 重绑路径统一用精确 seek：默认的 SEEK_PREVIOUS_SYNC 会把
            // 视频吸附到目标前最近的关键帧，音频却精确落到目标，长 GOP / 录屏
            // 片源就会音画错位——这正是「偶尔」音视频不同步的来源。
            seekExact(player, target);
            // seek 是异步的，此刻 getPosition() 仍是旧值（或关键帧位置），直接上报
            // 会让进度条先跳回、500ms 后才被 progressRunnable 纠正，看起来也像不同步。
            notifyProgress(target, max);
        } catch (IllegalStateException e) {
            // prepare 尚未完成时拖动会被忽略，不影响后续播放
        }
    }

    /**
     * 供 Activity 在重建后注入「切全屏/旋转前的位置」。
     *
     * <p>真正的 seek 推迟到 {@link #attachSurface} ——那时新 Surface 已绑定，
     * seek 才能作用到视频轨。这里只记录，不立即 seek，避免重建瞬间画面/进度闪回 0。
     */
    public void prepareRebind(int positionMs) {
        if (rebindPositionMs < 0 && positionMs > 0) rebindPositionMs = positionMs;
    }

    public int getPosition() {
        if (usingVlc) return vlcEngine.getPosition();
        if (player == null) return 0;
        try {
            return player.getCurrentPosition();
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    public int getDuration() {
        if (usingVlc) return vlcEngine.getDuration();
        if (player == null) return 0;
        try {
            return player.getDuration();
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    /**
     * SurfaceHolder 创建时调用；只重新绑定画面，不重新 prepare。
     *
     * <p>切横竖屏/全屏会销毁旧 Surface 再建新的。部分设备在 {@code setSurface} 后
     * 视频轨会回到前面的帧，因此重绑后必须用精确 seek 把位置补回去。
     */
    public void attachSurface(SurfaceHolder holder) {
        if (holder == null) return;
        // 同一 Surface 只发生尺寸变化时不要重复 setSurface：
        // 部分设备每次 setSurface 都会重置视频管线，画面会跳回前面的帧。
        boolean sameHolder = surfaceHolder == holder;
        surfaceHolder = holder;
        if (usingVlc) {
            vlcEngine.setSurface(holder);
            // VLC 的 setSurface 只换 vout、不动播放时钟；但为保险仍按锁定位置校正一次
            if (rebindPositionMs > 0) {
                vlcEngine.seekTo(rebindPositionMs);
                rebindPositionMs = -1;
            }
            return;
        }
        MediaItem item = getCurrentItem();
        if (player != null && item != null && item.isVideo() && !sameHolder) {
            try {
                player.setSurface(holder.getSurface());
                if (rebindPositionMs > 0) {
                    seekExact(player, rebindPositionMs);
                    notifyProgress(rebindPositionMs, getDuration());
                    rebindPositionMs = -1;
                }
            } catch (IllegalStateException e) {
                // 播放器尚未 prepare，onPrepared 时会按最新 holder 再绑定
            }
        }
    }

    /**
     * 精确 seek：默认的 {@code seekTo(ms)} 会吸附到前一个关键帧（SEEK_PREVIOUS_SYNC）。
     * 关键帧稀疏的视频（如录屏、长 GOP 编码）会一口气退回好几秒甚至回到 0，
     * 表现就是「切换全屏后从头播放」。API 26+ 用 SEEK_CLOSEST 精确定位到目标帧。
     */
    private static void seekExact(MediaPlayer mp, int positionMs) {
        if (Build.VERSION.SDK_INT >= 26) {
            mp.seekTo(Math.max(0, positionMs), MediaPlayer.SEEK_CLOSEST);
        } else {
            mp.seekTo(Math.max(0, positionMs));
        }
    }

    /**
     * 只对当前 holder 解绑，避免旧 Surface 的销毁回调清掉新 Surface。
     *
     * <p>解绑前先把真实位置锁进 {@link #rebindPositionMs}：一旦 setSurface(null)，
     * 部分设备的 getCurrentPosition() 立即归零，事后再取只会拿到错误值。
     */
    public void detachSurface(SurfaceHolder holder) {
        if (holder != null && surfaceHolder != holder) return;
        // 只对视频锁位置：音频条目的舞台是收起的，它的 Surface 生命周期与播放进度无关，
        // 锁住反而会让 progressRunnable 以为还在「解绑窗口」而停止上报，进度条不动。
        MediaItem current = getCurrentItem();
        boolean videoAttached = current != null && current.isVideo();
        if (rebindPositionMs < 0 && videoAttached && !usingVlc && player != null) {
            int pos = getPosition();
            if (pos > 0) rebindPositionMs = pos;
        }
        surfaceHolder = null;
        if (usingVlc) {
            vlcEngine.detachSurface();
            return;
        }
        if (player != null) {
            try {
                player.setSurface(null);
            } catch (IllegalStateException e) {
                // 忽略：播放器可能正在释放
            }
        }
    }

    public void stop() {
        stopInternal();
        notifyTrack(null, -1);
        notifyState(State.IDLE, null);
    }

    /** Activity 销毁进程退出时释放；旋转屏幕不调用，保证播放状态延续。 */
    public void release() {
        stopInternal();
        vlcEngine.release();
        listener = null;
    }

    /**
     * 失败归因：先探测文件真实装了哪些轨、本机有没有对应解码器，再决定「换读法重试」还是「直接放弃」。
     *
     * <p>没有这一步时，编码不受支持的文件也会被当成「读取失败」重试一遍，用户等两倍的时间
     * 却仍只看到一句「播放失败」。探测只在出错时做一次，正常播放的链路上没有额外开销。
     */
    private void handleFailure(final long currentGeneration, final MediaPlayer mediaPlayer,
                               final int what, final int extra) {
        final int index = currentIndex;
        final int strategy = sourceStrategy;
        final MediaItem item = getCurrentItem();
        final Uri uri = item == null ? null : item.getContentUri();

        executor.io(new Runnable() {
            @Override
            public void run() {
                final CodecSupport.Info info = uri == null ? null : CodecSupport.probe(context, uri);
                executor.main(new Runnable() {
                    @Override
                    public void run() {
                        if (!isCurrent(currentGeneration, mediaPlayer)) return;

                        boolean undecodable = info != null && !info.playable();
                        if (!undecodable && strategy < SOURCE_FILE_PATH) {
                            // 文件本身是可解的，那问题出在读法上，换真实路径再试一次
                            play(index, strategy + 1, true);
                            return;
                        }

                        String detail = info == null ? null : info.describe();
                        if (detail != null && detail.length() == 0) detail = null;
                        String reason;
                        if (undecodable) {
                            // 探测已经确知「本机解不了」，就别再拿 what/extra 猜「文件可能损坏」
                            reason = info.reason().length() > 0
                                    ? info.reason()
                                    : (detail != null ? "系统无法解码该文件：" + detail
                                    : "系统无法解码该文件");
                        } else {
                            reason = describeError(what, extra);
                        }

                        if (vlcEngine.isAvailable()) {
                            // 系统解不了、或换读法也读不出来：本机还有一套软件解码器，先交给它
                            lastErrorDetail = detail != null ? detail : reason;
                            play(index, SOURCE_VLC, true);
                            return;
                        }
                        handlePlayError(currentGeneration, mediaPlayer, reason, detail);
                    }
                });
            }
        });
    }

    /** 按策略绑定数据源；返回 false 表示这种读法在当前文件上不可用。 */
    private boolean bindDataSource(MediaPlayer mp, MediaItem item, int strategy) throws Exception {
        Uri uri = item.getContentUri();
        if (strategy == SOURCE_FILE_PATH) {
            String path = resolveFilePath(uri);
            if (path == null || path.length() == 0) return false;
            mp.setDataSource(path);
            return true;
        }
        mp.setDataSource(context, uri);
        return true;
    }

    /** 从 MediaStore 取出真实路径；取不到（权限、已被删除）返回 null。 */
    private String resolveFilePath(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DATA}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (Exception ignored) {
            // 非 MediaStore Uri 或字段不可读：当作取不到
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    /** MediaPlayer 的 what/extra 翻成人话：用户据此判断该换片、该重试还是该重新拷文件。 */
    private static String describeError(int what, int extra) {
        if (extra == MediaPlayer.MEDIA_ERROR_UNSUPPORTED) return "系统缺少该格式的解码器";
        if (extra == MediaPlayer.MEDIA_ERROR_MALFORMED) return "文件已损坏或格式不完整";
        if (extra == MediaPlayer.MEDIA_ERROR_IO) return "读取文件失败，文件可能已被移动";
        if (extra == MediaPlayer.MEDIA_ERROR_TIMED_OUT) return "解码超时，文件可能过大或已损坏";
        if (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) return "系统媒体服务异常，请重试";
        return "无法播放该文件，可尝试下一条";
    }

    private boolean isCurrent(long currentGeneration, MediaPlayer mediaPlayer) {
        return currentGeneration == generation && player == mediaPlayer;
    }

    private void handlePlayError(long currentGeneration, MediaPlayer mediaPlayer, final String message) {
        handlePlayError(currentGeneration, mediaPlayer, message, null);
    }

    private void handlePlayError(final long currentGeneration, final MediaPlayer mediaPlayer,
                                 final String message, final String detail) {
        executor.main(new Runnable() {
            @Override
            public void run() {
                if (!isCurrent(currentGeneration, mediaPlayer)) return;
                lastErrorDetail = detail;
                releasePlayer();
                notifyState(State.ERROR, message);
            }
        });
    }

    /**
     * 摘掉当前播放器。
     *
     * <p>这里只做「断引用 + 丢给回收线程」，不在调用线程上 stop/release：两者都是同步 binder
     * 调用，mediaserver 一旦卡住（API 21 模拟器轴音频 HAL 没挂上、车机切音频路由）就会把主线程
     * 拖到 ANR。实测栈：playNext → play → releasePlayer → MediaPlayer.release → disconnect 卡死。
     */
    private void releasePlayer() {
        stopProgress();
        if (usingVlc) {
            usingVlc = false;
            vlcEngine.setCallback(null);
            vlcEngine.stop();
            return;
        }
        if (player == null) return;
        final MediaPlayer old = player;
        player = null;
        executor.recycle(new Runnable() {
            @Override
            public void run() {
                try {
                    if (old.isPlaying()) old.stop();
                } catch (IllegalStateException ignored) {
                }
                try {
                    old.release();
                } catch (IllegalStateException ignored) {
                }
            }
        });
    }

    private void stopInternal() {
        generation++;
        releasePlayer();
        abandonFocus();
        pausedByFocusLoss = false;
    }

    private void pauseInternal() {
        state = State.PAUSED;
        stopProgress();
        notifyState(State.PAUSED, null);
    }

    private void setState(State newState) {
        state = newState;
        notifyState(newState, null);
    }

    /**
     * 只摘掉自己登记的监听。
     *
     * <p>系统回收后旧 Activity 的 onDestroy 可能晚于新 Activity 的 onCreate；
     * 无条件 setListener(null) 会把新页面刚登记的回调一起清掉。
     */
    public void clearListener(Listener who) {
        if (listener == who) listener = null;
    }

    private void notifyState(State newState, String message) {
        state = newState;
        if (listener == null) return;
        listener.onStateChanged(newState, message);
    }

    private void notifyMessage(String message) {
        if (listener != null) listener.onStateChanged(state, message);
    }

    private void notifyFirstFrame() {
        if (listener != null) listener.onFirstFrame();
    }

    private void notifyTrack(MediaItem item, int index) {
        if (listener != null) listener.onTrackChanged(item, index);
    }

    private void notifyProgress(int position, int duration) {
        if (listener != null) listener.onProgressChanged(position, duration);
    }

    private void startProgress() {
        stopProgress();
        mainHandler.post(progressRunnable);
    }

    private void stopProgress() {
        mainHandler.removeCallbacks(progressRunnable);
    }

    private void requestFocus() {
        if (focusGranted || audioManager == null) return;
        int result = audioManager.requestAudioFocus(focusListener,
                AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        focusGranted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonFocus() {
        if (focusGranted && audioManager != null) {
            audioManager.abandonAudioFocus(focusListener);
        }
        focusGranted = false;
    }

    private void handleFocusChange(int focusChange) {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_GAIN:
                setVolume(1.0f);
                if (pausedByFocusLoss && state == State.PAUSED) {
                    pausedByFocusLoss = false;
                    if (usingVlc) {
                        vlcEngine.resume();
                        setState(State.PLAYING);
                        startProgress();
                    } else if (player != null) {
                        try {
                            player.start();
                            setState(State.PLAYING);
                            startProgress();
                        } catch (IllegalStateException e) {
                            handlePlayError(generation, player, "播放器状态异常");
                        }
                    }
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                abandonFocus();
                if (state == State.PLAYING) pauseInternal();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (state == State.PLAYING) {
                    pausedByFocusLoss = true;
                    if (usingVlc) {
                        vlcEngine.pause();
                    } else if (player != null) {
                        try {
                            player.pause();
                        } catch (IllegalStateException ignored) {
                        }
                    }
                    pauseInternal();
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                setVolume(DUCK_VOLUME);
                break;
            default:
                break;
        }
    }

    private void setVolume(float volume) {
        if (usingVlc) {
            vlcEngine.setVolume(volume);
            return;
        }
        if (player == null) return;
        try {
            player.setVolume(volume, volume);
        } catch (IllegalStateException ignored) {
        }
    }
}
