package cn.lovexiaov.lite.player.core.model;

import android.content.ContentUris;
import android.net.Uri;
import android.provider.MediaStore;

import cn.lovexiaov.lite.player.core.util.TimeFormatter;

/**
 * 本地媒体条目的最小元数据集合。
 *
 * <p>刻意不保存封面、文件路径等字段：列表用 id 派生绘制封面，播放用 content Uri，
 * 既减少内存占用，也避开 Android 10+ 直接文件路径访问的限制。
 *
 * <p>唯一的例外是 {@link #getFilePath()}：它是 MediaStore 里的 DATA 列，
 * 用来定位「歌曲同级目录」里的歌词文件与外链元数据，播放本身仍走 content Uri。
 */
public final class MediaItem {

    /** 常见短边档位，用于把像素高度折算成「1080p」这类可读标签。 */
    private static final int[] SHORT_SIDE_STEPS = {240, 360, 480, 720, 1080, 1440, 2160};

    private final long id;
    private final String title;
    private final String subtitle;
    private final int durationMs;
    private final long dateAdded;
    private final boolean video;
    private final int width;
    private final int height;
    private final String filePath;

    /**
     * 时长与分辨率标签由不可变字段派生，按需算一次后驻留。
     *
     * <p>列表快速滚动时一个可见行每次 bind 都会要这两个文本；放在条目上缓存，
     * 让滚动路径只剩引用读取。多两个引用对几千首歌只是几十 KB。
     */
    private String durationText;
    private String resolutionLabel;

    public MediaItem(long id, String title, String subtitle, int durationMs,
                     long dateAdded, boolean video, int width, int height) {
        this(id, title, subtitle, durationMs, dateAdded, video, width, height, null);
    }

    public MediaItem(long id, String title, String subtitle, int durationMs,
                     long dateAdded, boolean video, int width, int height, String filePath) {
        this.id = id;
        this.title = title;
        this.subtitle = subtitle;
        this.durationMs = durationMs;
        this.dateAdded = dateAdded;
        this.video = video;
        this.width = width;
        this.height = height;
        this.filePath = filePath;
    }

    /**
     * 文件在外部存储里的真实路径（MediaStore 的 DATA 列）。
     *
     * <p>只用于「找同级目录的歌词」和「读标签」这类定位工作，
     * 不用于播放——播放走 {@link #getContentUri()}，不受分区存储限制。
     */
    public String getFilePath() {
        return filePath;
    }

    public long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getSubtitle() {
        return subtitle;
    }

    public int getDurationMs() {
        return durationMs;
    }

    public long getDateAdded() {
        return dateAdded;
    }

    public boolean isVideo() {
        return video;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    /**
     * 舞台宽高比；未取到尺寸时退回 16:9，保证首帧前后不跳版。
     */
    public float getAspectRatio() {
        if (width <= 0 || height <= 0) return 16f / 9f;
        return (float) width / (float) height;
    }

    /** 「720p」「1080p」；取不到尺寸返回空串，由调用方决定是否拼接。 */
    public String getResolutionLabel() {
        if (width <= 0 || height <= 0) return "";
        if (resolutionLabel == null) {
            int shortSide = Math.min(width, height);
            int nearest = SHORT_SIDE_STEPS[0];
            int bestDiff = Math.abs(shortSide - nearest);
            for (int i = 1; i < SHORT_SIDE_STEPS.length; i++) {
                int diff = Math.abs(shortSide - SHORT_SIDE_STEPS[i]);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    nearest = SHORT_SIDE_STEPS[i];
                }
            }
            resolutionLabel = nearest + "p";
        }
        return resolutionLabel;
    }

    /** 时长文本只由 durationMs 决定，缓存后在列表滚动路径上不再做字符串拼接。 */
    public String getDurationText() {
        if (durationText == null) durationText = TimeFormatter.format(durationMs);
        return durationText;
    }

    /** 用 MediaStore 的 content Uri 播放，避免依赖可能被回收的文件路径。 */
    public Uri getContentUri() {
        Uri root = video
                ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        return ContentUris.withAppendedId(root, id);
    }
}
