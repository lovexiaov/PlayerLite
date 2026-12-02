package cn.lovexiaov.lite.player.core.data;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 应用级开关。目前只有「显示封面」一项，用 SharedPreferences 持久化。
 *
 * <p>值同时缓存在静态字段里：列表滚动时每行都要问一次「要不要加载封面」，
 * 每次都读 prefs 会在滚动路径上多一次 IPC。
 */
public final class Settings {

    private static final String PREFS = "player_lite_settings";
    private static final String KEY_ARTWORK = "show_artwork";

    /** 默认开启：有封面的媒体本来就该显示封面，关掉是用户的显式选择。 */
    private static final boolean DEFAULT_ARTWORK = true;

    private static Boolean artworkCache;

    private Settings() {
    }

    public static boolean isArtworkEnabled(Context context) {
        Boolean cached = artworkCache;
        if (cached != null) return cached;
        boolean value = prefs(context).getBoolean(KEY_ARTWORK, DEFAULT_ARTWORK);
        artworkCache = value;
        return value;
    }

    public static void setArtworkEnabled(Context context, boolean enabled) {
        artworkCache = enabled;
        prefs(context).edit().putBoolean(KEY_ARTWORK, enabled).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
