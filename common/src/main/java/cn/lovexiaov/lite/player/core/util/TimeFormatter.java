package cn.lovexiaov.lite.player.core.util;

/** 播放时间格式化；不依赖 Locale/Formatter，避免列表绑定时反复创建格式化对象。 */
public final class TimeFormatter {

    private TimeFormatter() {
    }

    /** 毫秒转 m:ss 或 h:mm:ss。非法值按 0 处理。 */
    public static String format(long durationMs) {
        long totalSeconds = durationMs > 0 ? durationMs / 1000L : 0L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0) {
            return hours + ":" + two(minutes) + ":" + two(seconds);
        }
        return minutes + ":" + two(seconds);
    }

    private static String two(long value) {
        return value < 10 ? "0" + value : String.valueOf(value);
    }
}
