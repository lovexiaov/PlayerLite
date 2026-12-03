package cn.lovexiaov.lite.player.core.manager;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;

import cn.lovexiaov.lite.player.core.manager.PlaybackController.State;

/**
 * 原生 MediaSession（API 21+）：让车机/HUD 看到「正在播什么」，并接收它的控制指令。
 *
 * <p>车机有两种发令方式：一是把方向盘按键包成 ACTION_MEDIA_BUTTON 广播，
 * 二是直接调 MediaSession 的 transport controls。这里两种都接，统一交给
 * {@link CarMediaKeys}，避免出现「车机屏幕上的下一集按钮没反应」。
 *
 * <p>API 19/20 没有 MediaSession，那边由 manifest 里静态注册的
 * CarMediaButtonReceiver + AudioManager.registerMediaButtonEventReceiver 兜底。
 * 进程级单例：旋转屏幕不释放 Session，车机连接不会因为转屏断一下。
 */
@SuppressLint("NewApi") // 所有新 API 调用都在 SDK_INT >= 21 的守卫内
public final class CarMediaSession {

    private static final long ACTIONS =
            PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_FAST_FORWARD
                    | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_STOP;

    private static CarMediaSession instance;

    private final Context context;
    private MediaSession session;
    private String lastMetaKey = "";
    private final StringBuilder metaKeyBuilder = new StringBuilder();
    private int lastPosition = -1;
    private State lastState = null;

    private CarMediaSession(Context context) {
        this.context = context.getApplicationContext();
    }

    public static synchronized CarMediaSession getInstance(Context context) {
        if (instance == null) instance = new CarMediaSession(context);
        return instance;
    }

    /** 可重复调用；Session 已存在时只保持激活，不重建。 */
    public synchronized void open(ComponentName buttonReceiver, final CarMediaKeys keys) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP || session != null) return;

        MediaSession created = new MediaSession(context, "PlayerLite");
        Intent buttonIntent = new Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(buttonReceiver);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_IMMUTABLE;
        created.setMediaButtonReceiver(PendingIntent.getBroadcast(context, 0, buttonIntent, flags));
        created.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        created.setCallback(new MediaSession.Callback() {
            @Override
            public boolean onMediaButtonEvent(Intent mediaButtonEvent) {
                return keys.handleIntent(mediaButtonEvent);
            }

            @Override
            public void onPlay() {
                keys.perform(CarMediaKeys.ACTION_PLAY);
            }

            @Override
            public void onPause() {
                keys.perform(CarMediaKeys.ACTION_PAUSE);
            }

            @Override
            public void onStop() {
                keys.perform(CarMediaKeys.ACTION_STOP);
            }

            @Override
            public void onSkipToNext() {
                keys.perform(CarMediaKeys.ACTION_NEXT);
            }

            @Override
            public void onSkipToPrevious() {
                keys.perform(CarMediaKeys.ACTION_PREV);
            }

            @Override
            public void onFastForward() {
                keys.perform(CarMediaKeys.ACTION_FORWARD);
            }

            @Override
            public void onRewind() {
                keys.perform(CarMediaKeys.ACTION_REWIND);
            }

            @Override
            public void onSeekTo(long pos) {
                PlaybackController.getInstance(context).seekTo((int) pos);
            }
        });
        created.setActive(true);
        session = created;
    }

    /** 真正退出应用时才释放；旋转不调用。 */
    public synchronized void close() {
        if (session == null) return;
        session.setActive(false);
        session.setCallback(null);
        session.release();
        session = null;
        lastMetaKey = "";
        lastPosition = -1;
        lastState = null;
    }

    /**
     * 同步车机屏幕上的标题/歌手/时长/进度与可用按钮。
     * 进度每 500ms 回调一次，按 1 秒粒度节流；元数据只在内容真正变化时重设。
     */
    public synchronized void update(String title, String artist, String album,
                                    boolean video, int durationMs, Bitmap artwork,
                                    State state, int positionMs) {
        if (session == null) return;

        // progress 每 500ms 会走到这里，元数据其实几秒才变一次。
        // 用同一个 StringBuilder 拼键，避免每次 tick 都产生 6 段短命字符串。
        metaKeyBuilder.setLength(0);
        metaKeyBuilder.append(title).append('\n').append(artist).append('\n')
                .append(album).append('\n').append(durationMs).append('\n')
                .append(video).append('\n').append(artwork != null);
        String metaKey = metaKeyBuilder.toString();
        if (!metaKey.equals(lastMetaKey)) {
            lastMetaKey = metaKey;
            MediaMetadataBuilder builder = new MediaMetadataBuilder(title, artist, album,
                    durationMs, video, artwork);
            session.setMetadata(builder.build());
        }

        if (state == lastState && lastPosition >= 0
                && Math.abs(positionMs - lastPosition) < 900) return;
        lastState = state;
        lastPosition = positionMs;

        PlaybackState.Builder playback = new PlaybackState.Builder();
        playback.setState(playbackState(state), Math.max(0, positionMs), 1f);
        playback.setActions(ACTIONS);
        session.setPlaybackState(playback.build());
    }

    /** 立刻把进度推给车机（快进/拖动之后用），绕过节流。 */
    public synchronized void forceRefreshPosition(int positionMs) {
        lastPosition = -1;
        if (session == null || lastState == null) return;
        PlaybackState.Builder playback = new PlaybackState.Builder();
        playback.setState(playbackState(lastState), Math.max(0, positionMs), 1f);
        playback.setActions(ACTIONS);
        session.setPlaybackState(playback.build());
        lastPosition = positionMs;
    }

    private static int playbackState(State state) {
        if (state == null) return PlaybackState.STATE_NONE;
        switch (state) {
            case PLAYING:
                return PlaybackState.STATE_PLAYING;
            case PAUSED:
                return PlaybackState.STATE_PAUSED;
            case PREPARING:
                return PlaybackState.STATE_BUFFERING;
            case ENDED:
                return PlaybackState.STATE_STOPPED;
            case ERROR:
                return PlaybackState.STATE_ERROR;
            case IDLE:
            default:
                return PlaybackState.STATE_NONE;
        }
    }

    /** 单独抽出来只是为了不让 update() 里出现大段 Builder 链。 */
    private static final class MediaMetadataBuilder {
        private final MediaMetadata.Builder builder;

        MediaMetadataBuilder(String title, String artist, String album, int durationMs,
                             boolean video, Bitmap artwork) {
            builder = new MediaMetadata.Builder();
            builder.putString(MediaMetadata.METADATA_KEY_TITLE, title);
            builder.putString(MediaMetadata.METADATA_KEY_ARTIST, artist);
            builder.putString(MediaMetadata.METADATA_KEY_ALBUM, album);
            builder.putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(0, durationMs));
            // 车机不会区分「歌曲/剧集」，用 mediaId 前缀标明来源，便于排查与联动
            builder.putString(MediaMetadata.METADATA_KEY_MEDIA_ID,
                    (video ? "v:" : "a:") + title);
            if (artwork != null) {
                builder.putBitmap(MediaMetadata.METADATA_KEY_ART, artwork);
            }
        }

        MediaMetadata build() {
            return builder.build();
        }
    }
}
