package cn.lovexiaov.lite.player.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import cn.lovexiaov.lite.player.core.manager.CarMediaKeys;

/**
 * 媒体键广播入口：车机、蓝牙耳机、线控在后台发出的按键会到这里。
 *
 * <p>API 21+ 系统会优先把按键投递给活跃的 MediaSession，此接收器是低版本兜底
 * 以及 Session 未激活时的第二通道；两条路都汇聚到同一个分发器，不会重复执行。
 */
public final class CarMediaButtonReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) return;
        CarMediaKeys.getInstance(context).handleIntent(intent);
    }
}
