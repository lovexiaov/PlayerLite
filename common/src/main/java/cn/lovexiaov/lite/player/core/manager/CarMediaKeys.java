package cn.lovexiaov.lite.player.core.manager;

import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/**
 * 车机/方向盘/耳机线控的物理媒体键 → 播放动作。
 *
 * <p>Android 上这些按键最终都会变成 {@link KeyEvent}：前台时直接投递给 Activity，
 * 后台时以 {@link Intent#ACTION_MEDIA_BUTTON} 广播或 MediaSession 回调送达。
 * 三条入口全部汇聚到这里，保证「上一集/下一集」在任何路径下都是同一套语义——
 * 复用 {@link PlaybackController} 的当前队列，音乐切歌、视频切集，不需要各自再实现一遍。
 *
 * <p>只有 ACTION_DOWN 会真正执行动作，ACTION_UP 只负责消费，避免一次按键触发两次。
 * 长按连发对切集/播放暂停无效（否则一按就是十几集），快进快退允许连发。
 */
public final class CarMediaKeys {

    public static final String ACTION_NEXT = "next";
    public static final String ACTION_PREV = "prev";
    public static final String ACTION_PLAY = "play";
    public static final String ACTION_PAUSE = "pause";
    public static final String ACTION_TOGGLE = "toggle";
    public static final String ACTION_FORWARD = "forward";
    public static final String ACTION_REWIND = "rewind";
    public static final String ACTION_STOP = "stop";

    private static final int SEEK_STEP_MS = 10000;

    public interface Listener {
        /** 动作已执行（或队列为空被忽略），UI 可据此播报反馈。 */
        void onAction(String action);
    }

    private static CarMediaKeys instance;

    private final Context context;
    private final PlaybackController controller;
    private Listener listener;

    private CarMediaKeys(Context context) {
        this.context = context.getApplicationContext();
        this.controller = PlaybackController.getInstance(context);
    }

    public static synchronized CarMediaKeys getInstance(Context context) {
        if (instance == null) instance = new CarMediaKeys(context);
        return instance;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 前台 Activity 收到的按键；返回 true 表示已消费，不要再交给系统默认处理。 */
    public boolean handleKeyEvent(KeyEvent event) {
        if (event == null) return false;
        int keyCode = event.getKeyCode();
        // 线控单击/双击/三击由系统层判定，Activity 不抢 HEADSETHOOK；
        // 系统随后会把单击转成媒体按钮事件回到 MediaSession / 接收器。
        if (keyCode == KeyEvent.KEYCODE_HEADSETHOOK) return false;
        String action = map(keyCode);
        if (action == null) return false;

        int eventAction = event.getAction();
        if (eventAction != KeyEvent.ACTION_DOWN) return true;
        if (event.getRepeatCount() > 0 && !ACTION_FORWARD.equals(action)
                && !ACTION_REWIND.equals(action)) {
            return true; // 长按切集没有意义，忽略连发
        }
        perform(action);
        return true;
    }

    /** 后台广播与 MediaSession 收到的媒体按钮 Intent。 */
    public boolean handleIntent(Intent intent) {
        if (intent == null) return false;
        KeyEvent event = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        return handleKeyEvent(event);
    }

    /** MediaSession 的 transport controls 直接调用，绕过 KeyEvent。 */
    public void perform(String action) {
        if (action == null) return;
        PlaybackController.State state = controller.getState();
        if (ACTION_NEXT.equals(action)) {
            controller.playNext();
        } else if (ACTION_PREV.equals(action)) {
            controller.playPrev();
        } else if (ACTION_PLAY.equals(action)) {
            if (state != PlaybackController.State.PLAYING) controller.togglePlayPause();
        } else if (ACTION_PAUSE.equals(action) || ACTION_STOP.equals(action)) {
            // STOP 按暂停处理：保留队列与进度，车机上再按一次播放就能接着听/看
            if (state == PlaybackController.State.PLAYING) controller.togglePlayPause();
        } else if (ACTION_TOGGLE.equals(action)) {
            controller.togglePlayPause();
        } else if (ACTION_FORWARD.equals(action)) {
            controller.seekTo(controller.getPosition() + SEEK_STEP_MS);
        } else if (ACTION_REWIND.equals(action)) {
            controller.seekTo(controller.getPosition() - SEEK_STEP_MS);
        } else {
            return;
        }
        if (listener != null) listener.onAction(action);
    }

    private static String map(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                return ACTION_NEXT;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                return ACTION_PREV;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                return ACTION_PLAY;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                return ACTION_PAUSE;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
                return ACTION_TOGGLE;
            case KeyEvent.KEYCODE_MEDIA_STOP:
                return ACTION_STOP;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                return ACTION_FORWARD;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                return ACTION_REWIND;
            default:
                return null;
        }
    }
}
