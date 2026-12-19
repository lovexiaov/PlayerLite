package cn.lovexiaov.lite.player.core.manager;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.SystemClock;

/**
 * 监听存储设备接入 / 弹出，以及系统媒体扫描完成。
 *
 * <p>媒体库的刷新入口原本只有「启动 / 回前台 / 手动重扫 / 授权成功」四处，
 * 插上 SD 卡、弹出设备、往设备里拷完文件都不会通知界面，列表会一直停在旧状态。
 * 这里补上系统广播这条通路。
 *
 * <p>动态注册而非 Manifest 静态注册：这些是隐式广播，Android 8+ 静态注册无效；
 * 动态注册还能随页面生命周期走，页面不在时不产生无谓扫描。
 */
public final class MediaMountReceiver extends BroadcastReceiver {

    public interface Listener {
        /** 存储设备接入或弹出，path 为卷路径（可能为 null）。removed=true 表示弹出。 */
        void onStorageChanged(boolean removed, String path);

        /** 系统媒体扫描完成（拷贝新文件后由系统发出）。 */
        void onMediaScanFinished();
    }

    /** 批量拷贝时系统会按文件逐个发 MEDIA_SCANNER_FINISHED，节流避免扫描风暴。 */
    private static final long SCAN_FINISHED_THROTTLE_MS = 2000L;

    private final Listener listener;
    private long lastScanFinishedMs;

    public MediaMountReceiver(Listener listener) {
        this.listener = listener;
    }

    /** 注册；filter 必须带 file scheme，否则收不到存储广播。 */
    public void register(Context context) {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_MEDIA_MOUNTED);
        filter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        filter.addAction(Intent.ACTION_MEDIA_REMOVED);
        filter.addAction(Intent.ACTION_MEDIA_EJECT);
        filter.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        filter.addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED);
        filter.addDataScheme("file");
        context.registerReceiver(this, filter);
    }

    public void unregister(Context context) {
        try {
            context.unregisterReceiver(this);
        } catch (IllegalArgumentException ignored) {
            // 未注册或重复注销，忽略
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || listener == null) return;
        String action = intent.getAction();
        if (action == null) return;
        Uri data = intent.getData();
        String path = data != null ? data.getPath() : null;

        if (Intent.ACTION_MEDIA_MOUNTED.equals(action)) {
            listener.onStorageChanged(false, path);
        } else if (Intent.ACTION_MEDIA_UNMOUNTED.equals(action)
                || Intent.ACTION_MEDIA_REMOVED.equals(action)
                || Intent.ACTION_MEDIA_EJECT.equals(action)
                || Intent.ACTION_MEDIA_BAD_REMOVAL.equals(action)) {
            listener.onStorageChanged(true, path);
        } else if (Intent.ACTION_MEDIA_SCANNER_FINISHED.equals(action)) {
            long now = SystemClock.elapsedRealtime();
            if (now - lastScanFinishedMs < SCAN_FINISHED_THROTTLE_MS) return;
            lastScanFinishedMs = now;
            listener.onMediaScanFinished();
        }
    }
}
