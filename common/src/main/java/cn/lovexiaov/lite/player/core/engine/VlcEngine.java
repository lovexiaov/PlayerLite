package cn.lovexiaov.lite.player.core.engine;

import android.content.Context;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.view.SurfaceHolder;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.interfaces.IVLCVout;

import java.util.ArrayList;
import java.util.List;

/**
 * libVLC 软解引擎：只在系统 MediaPlayer 解不了时兜底，不参与常规播放。
 *
 * <p>存在的唯一理由是解码器覆盖——系统 Stagefright 缺 ProRes、部分录音编码器，
 * 而 libVLC 自带 FFmpeg 解码模块。它不替代 MediaPlayer：普通 mp4/mp3 走系统硬解更省电，
 * 且 4.4 上的 libVLC 视频输出开销明显更大。
 *
 * <p>所有公开方法都在主线程调用；libVLC 的事件回调在它自己的线程上，本类统一转回主线程。
 * 任何一个环节失败都只回调 {@link Callback#onError(String)}，不抛异常给上层。
 */
public final class VlcEngine {

    private static final String TAG = "PlayerLite";

    /** 软解链路的状态回调；都在主线程触发。 */
    public interface Callback {
        /** 首帧就绪，可以显示画面了。尺寸未知时传 0。 */
        void onStarted(int durationMs, int width, int height);

        /** 播放途中视频尺寸才确定（含旋转信息纠正后的显示尺寸）。 */
        void onVideoSize(int width, int height);

        /** 首个视频输出（vout）已建立，画面可以露出来了。 */
        void onFirstFrame();

        void onEnded();

        void onError(String message);
    }

    /** 本地文件首帧超过这个时间基本可以判定卡死，给用户一个明确结论而不是转圈。 */
    private static final int WATCHDOG_MS = 15000;

    /** 整个进程共用一个 LibVLC：它的构造会加载几十 MB 的 so，绝不按条目重建。 */
    private static LibVLC sharedLibVlc;
    private static boolean initTried;
    private static boolean initFailed;

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private MediaPlayer player;
    private ParcelFileDescriptor descriptor;
    private SurfaceHolder holder;
    private Callback callback;
    private long pendingSeekMs;
    private boolean started;
    private int videoWidth;
    private int videoHeight;

    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            if (started) return;
            dispatchError("软件解码超时，文件可能已损坏");
        }
    };

    public VlcEngine(Context context) {
        this.context = context.getApplicationContext();
    }

    /** so 无法加载（架构不匹配、系统限制）时返回 false，上层直接按原有错误路径处理。 */
    public boolean isAvailable() {
        return ensureLibVlc() != null;
    }

    public boolean isStarted() {
        return started;
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    /**
     * 打开并开始播放。{@code startMs} 用于从 MediaPlayer 失败处接着播，避免从头再来。
     */
    public void play(Uri uri, SurfaceHolder surfaceHolder, int startMs) {
        stopInternal();
        holder = surfaceHolder;
        pendingSeekMs = Math.max(0, startMs);
        started = false;
        videoWidth = 0;
        videoHeight = 0;

        LibVLC libVlc = ensureLibVlc();
        if (libVlc == null) {
            dispatchError("本机无法加载软件解码器");
            return;
        }

        try {
            descriptor = context.getContentResolver().openFileDescriptor(uri, "r");
            if (descriptor == null) {
                dispatchError("读取文件失败，文件可能已被移动");
                return;
            }
            ensurePlayer(libVlc);
            Media media = new Media(libVlc, descriptor.getFileDescriptor());
            // 注意 option 的写法：冒号前缀是「只作用于这一个 item」，
            // 模块级选项必须用双横线，否则 libvlc 根本不会把它交给 vout。
            media.addOption("--no-sub-autodetect-file"); // 外挂字幕由用户自己决定，不在此版本引入
            // 关闭画面左上角的标题/时间码叠加，否则软解画面上会浮着一行调试样的时间码。
            media.addOption("--no-video-title-show");
            media.addOption("--video-title-timeout=0");
            player.setMedia(media);
            media.release();
            attachVout();
            player.play();
            mainHandler.postDelayed(watchdog, WATCHDOG_MS);
        } catch (Throwable t) {
            dispatchError("软件解码器打开失败");
        }
    }

    public void resume() {
        if (player == null) return;
        try {
            player.play();
        } catch (Throwable ignored) {
        }
    }

    public void pause() {
        if (player == null) return;
        try {
            player.pause();
        } catch (Throwable ignored) {
        }
    }

    public void seekTo(int positionMs) {
        if (player == null || !started) return;
        try {
            player.setTime(Math.max(0, positionMs));
        } catch (Throwable ignored) {
        }
    }

    public int getPosition() {
        if (player == null) return 0;
        try {
            return (int) Math.max(0, player.getTime());
        } catch (Throwable t) {
            return 0;
        }
    }

    public int getDuration() {
        if (player == null) return 0;
        try {
            return (int) Math.max(0, player.getLength());
        } catch (Throwable t) {
            return 0;
        }
    }

    public void setVolume(float volume) {
        if (player == null) return;
        try {
            player.setVolume((int) (Math.max(0f, Math.min(1f, volume)) * 100));
        } catch (Throwable ignored) {
        }
    }

    /** 旋转后重新绑定画面：只换输出窗口，不重新打开文件。 */
    public void setSurface(SurfaceHolder surfaceHolder) {
        holder = surfaceHolder;
        if (player == null || surfaceHolder == null) return;
        try {
            attachVout();
        } catch (Throwable ignored) {
        }
    }

    public void detachSurface() {
        holder = null;
        if (player == null) return;
        try {
            player.getVLCVout().detachViews();
        } catch (Throwable ignored) {
        }
    }

    /** 换条目时调用：停掉当前播放但保留 LibVLC 与播放器实例，省掉重复初始化。 */
    public void stop() {
        stopInternal();
    }

    /** 进程退出时调用。 */
    public void release() {
        stopInternal();
        if (player != null) {
            try {
                player.release();
            } catch (Throwable ignored) {
            }
            player = null;
        }
        callback = null;
    }

    private void stopInternal() {
        mainHandler.removeCallbacks(watchdog);
        started = false;
        pendingSeekMs = 0;
        if (player != null) {
            try {
                player.stop();
            } catch (Throwable ignored) {
            }
            try {
                player.getVLCVout().detachViews();
            } catch (Throwable ignored) {
            }
        }
        closeDescriptor();
    }

    private void closeDescriptor() {
        if (descriptor == null) return;
        try {
            descriptor.close();
        } catch (Throwable ignored) {
        }
        descriptor = null;
    }

    private void ensurePlayer(LibVLC libVlc) {
        if (player != null) return;
        player = new MediaPlayer(libVlc);
        // 画面左上角的标题/时间码叠加必须显式关掉：它是 vout 模块的 OSD，
        // 媒体级 option 在部分版本上不生效，这个 API 才是可靠的开关。
        try {
            player.setVideoTitleDisplay(0, 0);
        } catch (Throwable ignored) {
        }
        player.setEventListener(new MediaPlayer.EventListener() {
            @Override
            public void onEvent(MediaPlayer.Event event) {
                handleEvent(event);
            }
        });
    }

    private void attachVout() {
        if (player == null || holder == null) return;
        if (holder.getSurface() == null || !holder.getSurface().isValid()) return;
        IVLCVout vout = player.getVLCVout();
        // 必须先告诉 VLC 输出窗口的像素尺寸：它据此决定缩放与信箱化。
        // 不设时 AWindow 拿不到窗口大小，只能按视频原始像素摆放子 Surface，
        // 结果就是 720x405 的舞台上画面只占 640x360 的一角、其余留黑。
        Rect frame = holder.getSurfaceFrame();
        if (frame != null && frame.width() > 0 && frame.height() > 0) {
            vout.setWindowSize(frame.width(), frame.height());
        }
        vout.setVideoSurface(holder.getSurface(), holder);
        if (!vout.areViewsAttached()) {
            vout.attachViews();
        }
    }

    private void handleEvent(MediaPlayer.Event event) {
        switch (event.type) {
            case MediaPlayer.Event.Playing:
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        handleStarted();
                    }
                });
                break;
            case MediaPlayer.Event.Vout:
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        publishVideoSize();
                        // vout 建好才是「有画面可看」，比 Playing 更贴近真实首帧
                        if (callback != null) callback.onFirstFrame();
                    }
                });
                break;
            case MediaPlayer.Event.EndReached:
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        mainHandler.removeCallbacks(watchdog);
                        started = false;
                        if (callback != null) callback.onEnded();
                    }
                });
                break;
            case MediaPlayer.Event.EncounteredError:
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        dispatchError("软件解码失败，文件编码可能不受支持");
                    }
                });
                break;
            default:
                break;
        }
    }

    private void handleStarted() {
        if (player == null || started) return;
        mainHandler.removeCallbacks(watchdog);
        started = true;
        publishVideoSize();
        if (pendingSeekMs > 0) {
            seekTo((int) pendingSeekMs);
            pendingSeekMs = 0;
        }
        if (callback != null) callback.onStarted(getDuration(), videoWidth, videoHeight);
    }

    private void publishVideoSize() {
        if (player == null) return;
        IMedia.VideoTrack track;
        try {
            track = player.getCurrentVideoTrack();
        } catch (Throwable t) {
            return;
        }
        if (track == null || track.width <= 0 || track.height <= 0) return;

        int width = track.width;
        int height = track.height;
        // 竖拍视频的显示尺寸由容器里的旋转元数据决定，轨道尺寸是旋转前的
        int orientation = track.orientation % 360;
        if (orientation == 90 || orientation == 270 || orientation == -90 || orientation == -270) {
            int swap = width;
            width = height;
            height = swap;
        }
        if (width == videoWidth && height == videoHeight) return;
        videoWidth = width;
        videoHeight = height;
        if (callback != null) callback.onVideoSize(width, height);
    }

    private void dispatchError(final String message) {
        mainHandler.removeCallbacks(watchdog);
        started = false;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) callback.onError(message);
            }
        });
    }

    private LibVLC ensureLibVlc() {
        synchronized (VlcEngine.class) {
            if (sharedLibVlc != null) return sharedLibVlc;
            if (initFailed) return null;
            if (!initTried) {
                initTried = true;
                try {
                    List<String> options = new ArrayList<String>();
                    options.add("--no-video-title-show");
                    options.add("--no-snapshot-preview");
                    sharedLibVlc = new LibVLC(context, options);
                } catch (Throwable t) {
                    // 典型原因是 so 与 ABI 不匹配或系统禁止加载：降级到原有错误路径，不要让应用崩。
                    // 以前这里完全静默，装到一台加载不了 libVLC 的车机上只能看到「播放失败」，
                    // 连是解码不支持还是 so 加载失败都分不清，所以留一条日志。
                    Log.w(TAG, "libVLC 初始化失败，本次运行不再尝试软解", t);
                    initFailed = true;
                }
            }
            return sharedLibVlc;
        }
    }
}
