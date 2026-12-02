package cn.lovexiaov.lite.player.ui;

import android.content.Context;

/**
 * 尺寸资源读取入口。
 *
 * <p>布局里的 dp 全部收敛到各 res/values 目录下的 dimens.xml；自绘 View 与浮层代码
 * 也走这里，避免各处再写「数字 * density」。这样屏幕档位只维护一份尺寸表，
 * 旋转或换设备时不会出现资源变了、Canvas 里还是旧值的错位。
 */
final class UiDimens {

    private UiDimens() {
    }

    /** 读取 dp 资源并转成取整后的像素，用于 View 布局参数。 */
    static int px(Context context, int resId) {
        return context.getResources().getDimensionPixelSize(resId);
    }

    /** 读取 dp 资源并还原成 dp 浮点值，用于自绘类的构造参数。 */
    static float dp(Context context, int resId) {
        return context.getResources().getDimension(resId)
                / context.getResources().getDisplayMetrics().density;
    }
}
