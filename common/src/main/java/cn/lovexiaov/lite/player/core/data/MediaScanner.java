package cn.lovexiaov.lite.player.core.data;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.provider.MediaStore;

import cn.lovexiaov.lite.player.core.manager.AppExecutor;
import cn.lovexiaov.lite.player.core.model.MediaItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 只读扫描 MediaStore 中的音频与视频。
 *
 * <p>每次扫描只发两条查询（audio + video），投影列只包含列表真正要显示的字段；
 * 结果缓存在内存中，切 tab / 旋转屏幕不重复查库。
 */
public final class MediaScanner {

    public interface ScanCallback {
        void onScanResult(List<MediaItem> audio, List<MediaItem> video);

        void onScanError(String message, boolean permissionIssue);
    }

    /**
     * audio 与 video 必须用各自的投影：低版本（API 19/21 实测）的 audio 表
     * 没有 width/height 列，共用投影会让 MediaStore 抛
     * "no such column: width"，被当成扫描失败，进而误报成「授予权限」。
     */
    private static final String[] AUDIO_PROJECTION = {
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.Audio.AudioColumns.DURATION,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM
    };

    private static final String[] VIDEO_PROJECTION = {
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATA,
            MediaStore.Audio.AudioColumns.DURATION,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT
    };

    private static final String SORT_ORDER = MediaStore.MediaColumns.DATE_ADDED + " DESC";

    /**
     * 部分机型（含 ColorOS）会把带音轨的视频文件也索引进 Audio 表，
     * 且 MIME 记为 audio/*，单靠 MediaStore 的表分类挡不住；
     * 扫描音频时按文件后缀 + MIME 双重兜底剔除。
     */
    private static final String[] VIDEO_SUFFIXES = {
            ".mp4", ".mkv", ".avi", ".mov", ".wmv", ".flv", ".webm", ".m4v",
            ".3gp", ".3g2", ".mpg", ".mpeg", ".ts", ".m2ts", ".vob", ".rmvb",
            ".rm", ".asf", ".f4v", ".mts", ".ogv", ".divx", ".m2v"
    };

    /** 纯 JVM 可测：仅依赖字符串，不触碰 Android 类。 */
    static boolean isVideoFile(String path) {
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        for (String suffix : VIDEO_SUFFIXES) {
            if (lower.endsWith(suffix)) return true;
        }
        return false;
    }

    /** MIME 兜底：有些条目拿不到 DATA 路径，但 MIME 明确标成 video/*。 */
    static boolean isVideoMime(String mime) {
        return mime != null && mime.toLowerCase(Locale.ROOT).startsWith("video/");
    }

    private static MediaScanner instance;

    private final Context context;
    private final AppExecutor executor = AppExecutor.getInstance();
    private final AtomicInteger generation = new AtomicInteger();

    private volatile List<MediaItem> audioCache;
    private volatile List<MediaItem> videoCache;

    private MediaScanner(Context context) {
        this.context = context.getApplicationContext();
    }

    public static synchronized MediaScanner getInstance(Context context) {
        if (instance == null) {
            instance = new MediaScanner(context);
        }
        return instance;
    }

    /**
     * @param force true 时重新查库；false 时命中内存缓存直接回调主线程
     */
    public void scan(boolean force, final ScanCallback callback) {
        final int currentGeneration = generation.incrementAndGet();
        if (!force && audioCache != null && videoCache != null) {
            deliverResult(currentGeneration, callback, audioCache, videoCache);
            return;
        }

        executor.io(new Runnable() {
            @Override
            public void run() {
                final List<MediaItem> audio;
                final List<MediaItem> video;
                try {
                    ContentResolver resolver = context.getContentResolver();
                    audio = query(resolver, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, false);
                    video = query(resolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true);
                } catch (SecurityException e) {
                    deliverError(currentGeneration, callback, "没有读取存储的权限", true);
                    return;
                } catch (Exception e) {
                    deliverError(currentGeneration, callback, "扫描本地媒体失败", false);
                    return;
                }

                audioCache = audio;
                videoCache = video;
                deliverResult(currentGeneration, callback, audio, video);
            }
        });
    }

    private void deliverResult(final int currentGeneration, final ScanCallback callback,
                               final List<MediaItem> audio, final List<MediaItem> video) {
        executor.main(new Runnable() {
            @Override
            public void run() {
                if (callback == null || currentGeneration != generation.get()) return;
                // 缓存里的列表本来就只读使用（接收方只做 clear+addAll），
                // 没必要在交付时再全量复制一遍——几千首歌时那两份拷贝就是一次 GC 峰值。
                // 用 unmodifiableList 包一层，防止将来调用方误改污染缓存。
                callback.onScanResult(
                        Collections.unmodifiableList(audio),
                        Collections.unmodifiableList(video));
            }
        });
    }

    private void deliverError(final int currentGeneration, final ScanCallback callback,
                              final String message, final boolean permissionIssue) {
        executor.main(new Runnable() {
            @Override
            public void run() {
                if (callback == null || currentGeneration != generation.get()) return;
                callback.onScanError(message, permissionIssue);
            }
        });
    }

    private List<MediaItem> query(ContentResolver resolver, android.net.Uri uri, boolean video) {
        List<MediaItem> result = new ArrayList<MediaItem>();
        Cursor cursor = resolver.query(uri, video ? VIDEO_PROJECTION : AUDIO_PROJECTION,
                null, null, SORT_ORDER);
        if (cursor == null) return result;
        try {
            int idIndex = cursor.getColumnIndex(MediaStore.MediaColumns._ID);
            int titleIndex = cursor.getColumnIndex(MediaStore.MediaColumns.TITLE);
            int dateIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED);
            int dataIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA);
            int mimeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);
            int durationIndex = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.DURATION);
            int widthIndex = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH);
            int heightIndex = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT);
            int artistIndex = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST);
            int albumIndex = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM);

            while (cursor.moveToNext()) {
                if (idIndex < 0) continue;
                String path = dataIndex >= 0 ? cursor.getString(dataIndex) : null;
                // 有些机型把带音轨的视频也塞进 Audio 表且标成 audio/*，
                // 单靠表分类挡不住；后缀 + MIME 双保险，避免视频混进音乐列表。
                if (!video) {
                    if (isVideoFile(path)) continue;
                    String mime = mimeIndex >= 0 ? cursor.getString(mimeIndex) : null;
                    if (isVideoMime(mime)) continue;
                }
                long id = cursor.getLong(idIndex);
                String title = titleIndex >= 0 ? cursor.getString(titleIndex) : null;
                if (title == null || title.trim().isEmpty()) title = "未知标题";
                long dateAdded = dateIndex >= 0 ? cursor.getLong(dateIndex) : 0L;
                int durationMs = durationIndex >= 0 ? cursor.getInt(durationIndex) : 0;
                int width = widthIndex >= 0 ? cursor.getInt(widthIndex) : 0;
                int height = heightIndex >= 0 ? cursor.getInt(heightIndex) : 0;

                String subtitle;
                if (video) {
                    subtitle = "本地视频";
                } else {
                    String artist = artistIndex >= 0 ? cursor.getString(artistIndex) : null;
                    String album = albumIndex >= 0 ? cursor.getString(albumIndex) : null;
                    boolean hasArtist = artist != null && !artist.trim().isEmpty()
                            && !"<unknown>".equals(artist);
                    boolean hasAlbum = album != null && !album.trim().isEmpty()
                            && !"<unknown>".equals(album);
                    if (hasArtist && hasAlbum) {
                        subtitle = artist + " · " + album;
                    } else if (hasArtist) {
                        subtitle = artist;
                    } else if (hasAlbum) {
                        subtitle = album;
                    } else {
                        subtitle = "本地音频";
                    }
                }
                result.add(new MediaItem(id, title, subtitle, durationMs, dateAdded, video,
                        width, height, dataIndex >= 0 ? cursor.getString(dataIndex) : null));
            }
        } finally {
            cursor.close();
        }
        return result;
    }
}
