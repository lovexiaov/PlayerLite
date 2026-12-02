package cn.lovexiaov.lite.player.core.data;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;

import cn.lovexiaov.lite.player.core.model.MediaItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 音视频封面读取：音频取内嵌封面，视频取首帧缩略图。
 *
 * <p>三条路径，都是为了在 API 19 上也能跑：
 * <ul>
 *   <li>API 29+ 优先 {@code ContentResolver.loadThumbnail}——由 MediaProvider 缓存并生成，
 *       音频返回专辑封面、视频返回首帧，是系统给的正路；</li>
 *   <li>API 19-28 的视频退回 {@code MediaStore.Video.Thumbnails}（32 位时代的标准做法）；</li>
 *   <li>音频在所有版本都用 {@code MediaMetadataRetriever} 读内嵌图——对 4.4 有效，
 *       也不依赖媒体库是否收录了专辑封面字段。</li>
 * </ul>
 *
 * <p>线程模型：调用方全在主线程，解码在自己的一条低优先级线程上，
 * 结果回主线程。之所以不复用 {@code AppExecutor} 的单条 IO 线程，
 * 是因为扫描与 prepare 不能被封面解码堵住。
 *
 * <p>缓存分两层：{@link LruCache} 存已解码位图（按字节计数），
 * 另有一个「确定没有封面」的负缓存，避免每次滚回同一行都重新解一遍文件。
 */
public final class ArtworkLoader {

    /** 结果回调；{@code bitmap} 为 null 表示该条目没有可用封面。 */
    public interface Callback {
        void onLoaded(long id, Bitmap bitmap);
    }

    /** 超过这个像素再解码只是浪费内存：268dp 的封面在 3x 屏上也只有 804px。 */
    private static final int MAX_REQUEST_PX = 640;

    private static final int MIN_CACHE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_CACHE_BYTES = 16 * 1024 * 1024;

    /** 负缓存只用来挡住重复 IO，不追求完整；超出后丢掉最旧的那些。 */
    private static final int MAX_MISSING = 512;

    /**
     * 「判定为没有封面」的保留时长。
     *
     * <p>取不到封面未必是文件真没有：媒体库刚收录时缩略图还没生成、
     * MediaProvider 正在转码、或系统正忙，都会让这一次请求失败。
     * 如果把这条判定永久记下来，这个条目就再也拿不到封面了。
     * 所以负缓存带一个冷却期，过了就允许再试一次。
     */
    private static final long MISSING_TTL_MS = 60_000L;

    /** MINI_KIND 缩略图的典型宽度，用于算降采样倍数。 */
    private static final int MINI_THUMB_WIDTH = 512;

    /** 大尺寸缩略图失败时的回退尺寸：MediaProvider 更容易给出现成的小图。 */
    private static final int SMALL_THUMB_PX = 256;

    private static ArtworkLoader instance;

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor;
    private final LruCache<String, Bitmap> cache;
    /** key -> 判定为「没有封面」的时刻。accessOrder=true 让最旧的最先被淘汰。 */
    private final Map<String, Long> missing =
            new LinkedHashMap<String, Long>(16, 0.75f, true);
    private final Map<String, List<Callback>> pending = new HashMap<String, List<Callback>>();

    private ArtworkLoader(Context context) {
        this.context = context.getApplicationContext();
        this.executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "pl-artwork");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            }
        });
        int maxBytes = (int) Math.min(MAX_CACHE_BYTES,
                Math.max(MIN_CACHE_BYTES, Runtime.getRuntime().maxMemory() / 8));
        this.cache = new LruCache<String, Bitmap>(maxBytes) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
    }

    public static synchronized ArtworkLoader getInstance(Context context) {
        if (instance == null) {
            instance = new ArtworkLoader(context);
        }
        return instance;
    }

    /**
     * 同步取缓存：{@code ListView} 复用行时先问这个，命中就不用等一次主线程往返。
     */
    public Bitmap cached(MediaItem item, int targetPx) {
        if (item == null || targetPx <= 0) return null;
        return cache.get(keyOf(item, targetPx));
    }

    /**
     * 异步加载；只有真的取到封面才会回调（没有封面不回调，调用方继续用几何封面）。
     * 命中缓存、已知无封面、开关关闭时直接返回，不产生任何 IO。
     *
     * @param targetPx 期望的边长上限（像素），会被 {@link #MAX_REQUEST_PX} 截断
     */
    public void load(MediaItem item, int targetPx, Callback callback) {
        if (item == null || targetPx <= 0 || callback == null) return;
        if (!Settings.isArtworkEnabled(context)) return;

        final int px = Math.min(targetPx, MAX_REQUEST_PX);
        final String key = keyOf(item, px);
        if (cache.get(key) != null) return;
        if (isRecentlyMissing(key)) return;

        synchronized (pending) {
            List<Callback> waiting = pending.get(key);
            if (waiting != null) {
                waiting.add(callback);
                return;
            }
            waiting = new ArrayList<Callback>(2);
            waiting.add(callback);
            pending.put(key, waiting);
        }

        final MediaItem target = item;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap result = null;
                try {
                    // 开关可能在排队期间被关掉，解码前再确认一次
                    if (Settings.isArtworkEnabled(context)) result = loadBlocking(target, px);
                } catch (Throwable ignored) {
                }
                if (result != null) {
                    cache.put(key, result);
                } else {
                    rememberMissing(key);
                }

                List<Callback> waiting;
                synchronized (pending) {
                    waiting = pending.remove(key);
                }
                if (waiting == null || result == null) return;
                final Bitmap bitmap = result;
                final long id = target.getId();
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        for (Callback cb : waiting) {
                            cb.onLoaded(id, bitmap);
                        }
                    }
                });
            }
        });
    }

    /**
     * 关闭封面开关时清空位图。
     *
     * <p>负缓存刻意保留：开关关掉再打开，不必把上百个条目重新读一遍文件。
     * 它的有效期由 {@link #MISSING_TTL_MS} 兜底，冷却期一过仍会重试。
     */
    public void clear() {
        cache.evictAll();
    }

    /** 是否刚刚判定过「没有封面」；冷却期内的不再重复读文件。 */
    private boolean isRecentlyMissing(String key) {
        synchronized (missing) {
            Long at = missing.get(key);
            if (at == null) return false;
            if (System.currentTimeMillis() - at < MISSING_TTL_MS) return true;
            missing.remove(key);
            return false;
        }
    }

    private void rememberMissing(String key) {
        synchronized (missing) {
            if (missing.size() >= MAX_MISSING) {
                Iterator<String> it = missing.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            missing.put(key, System.currentTimeMillis());
        }
    }

    /** 音频与视频的 MediaStore id 是各自独立编号的，键里必须带类型前缀。 */
    private static String keyOf(MediaItem item, int px) {
        return (item.isVideo() ? "v" : "a") + item.getId() + "@" + px;
    }

    private Bitmap loadBlocking(MediaItem item, int px) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Bitmap thumbnail = loadPlatformThumbnail(item, px);
            if (thumbnail != null) return thumbnail;
            // 视频在 Q+ 上只有 loadThumbnail 一条正路（ProRes 这类解不了的返回空，回退几何封面）；
            // 大尺寸请求 MediaProvider 需要现场转码，容易失败，退回小尺寸再试一次
            if (item.isVideo()) {
                Bitmap small = loadPlatformThumbnail(item, SMALL_THUMB_PX);
                return small;
            }
            // 音频再补一次内嵌图，防止媒体库缩略图尚未生成时误判「没有封面」
            return loadEmbeddedArtwork(item, px);
        }
        if (item.isVideo()) return loadLegacyVideoThumbnail(item, px);
        return loadEmbeddedArtwork(item, px);
    }

    @SuppressLint("NewApi") // 只在 SDK_INT >= 29 的分支调用
    private Bitmap loadPlatformThumbnail(MediaItem item, int px) {
        try {
            return context.getContentResolver()
                    .loadThumbnail(item.getContentUri(), new Size(px, px), null);
        } catch (Throwable t) {
            // 没有封面/缩略图不可用时系统抛 IOException，按「没有封面」处理
            return null;
        }
    }

    @SuppressWarnings("deprecation") // API 19-28 没有 loadThumbnail，这里只能用旧接口
    private Bitmap loadLegacyVideoThumbnail(MediaItem item, int px) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize(MINI_THUMB_WIDTH, px);
            options.inPreferredConfig = px >= 320 ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
            return MediaStore.Video.Thumbnails.getThumbnail(context.getContentResolver(),
                    item.getId(), MediaStore.Video.Thumbnails.MINI_KIND, options);
        } catch (Throwable t) {
            return null;
        }
    }

    private Bitmap loadEmbeddedArtwork(MediaItem item, int px) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, item.getContentUri());
            byte[] picture = retriever.getEmbeddedPicture();
            if (picture == null || picture.length == 0) return null;
            return decodeBounded(picture, px);
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 先量尺寸再按需降采样，避免把 3000px 的内嵌图整张解进内存。 */
    private static Bitmap decodeBounded(byte[] data, int px) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        options.inSampleSize = sampleSize(Math.max(options.outWidth, options.outHeight), px);
        options.inJustDecodeBounds = false;
        // 小图用 565 省一半内存，大图（播放页）保 8888 避免渐变色带
        options.inPreferredConfig = px >= 320 ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    /** 保证解码结果不小于目标尺寸，同时不做无意义的超采样。 */
    private static int sampleSize(int source, int target) {
        if (target <= 0 || source <= target) return 1;
        int sample = 1;
        while (source / (sample * 2) >= target) {
            sample *= 2;
        }
        return sample;
    }
}
