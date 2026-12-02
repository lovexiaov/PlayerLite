package cn.lovexiaov.lite.player.core.data;

import android.content.Context;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

import cn.lovexiaov.lite.player.core.data.meta.MetadataExtractor;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.model.SongMeta;

/**
 * 歌曲元信息的缓存与后台加载。
 *
 * <p>什么时候解析：只在「当前播放的这首歌」上解析。给整个媒体库逐个读标签
 * 看着像件nice-to-have，实际是几百次文件 IO——手机存储慢的时候能卡住好几秒，
 * 而列表上的标题本来就来自媒体库（媒体库抄的就是标签）。真正需要文件原话的是
 * 正在播放的那一首，以及它的技术参数与内嵌歌词。
 *
 * <p>缓存按媒体 id 保留最近几十条，来回切歌不用重复读文件。
 */
public final class SongMetaStore {

    public interface Callback {
        void onMeta(MediaItem item, SongMeta meta);
    }

    /** 缓存条目上限：一百首歌的标签也就几十 KB。 */
    private static final int MAX_CACHED = 64;

    private static SongMetaStore instance;

    private final Context context;
    private final ExecutorService executor;
    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Map<String, SongMeta> cache =
            new LinkedHashMap<String, SongMeta>(16, 0.75f, true);

    private SongMetaStore(Context context) {
        this.context = context.getApplicationContext();
        this.executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "pl-tag");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            }
        });
    }

    public static synchronized SongMetaStore getInstance(Context context) {
        if (instance == null) {
            instance = new SongMetaStore(context);
        }
        return instance;
    }

    /** 同步取缓存；没解析过返回 null。 */
    public SongMeta cached(MediaItem item) {
        if (item == null) return null;
        synchronized (cache) {
            return cache.get(key(item));
        }
    }

    /**
     * 后台解析元信息，结果回主线程。
     * 已经解析过的直接回缓存，不再读文件。
     */
    public void load(final MediaItem item, final Callback callback) {
        if (item == null || callback == null) return;
        SongMeta cached = cached(item);
        if (cached != null) {
            callback.onMeta(item, cached);
            return;
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final SongMeta meta = MetadataExtractor.extract(context, item);
                synchronized (cache) {
                    if (cache.size() >= MAX_CACHED) {
                        java.util.Iterator<String> it = cache.keySet().iterator();
                        if (it.hasNext()) {
                            it.next();
                            it.remove();
                        }
                    }
                    cache.put(key(item), meta);
                }
                mainPost(new Runnable() {
                    @Override
                    public void run() {
                        callback.onMeta(item, meta);
                    }
                });
            }
        });
    }

    /** 主动丢弃缓存（重新扫描媒体库后调用，避免显示旧标签）。 */
    public void clear() {
        synchronized (cache) {
            cache.clear();
        }
    }

    private void mainPost(Runnable task) {
        mainHandler.post(task);
    }

    /** 音频与视频的 id 各自独立编号，键里要带类型前缀。 */
    private static String key(MediaItem item) {
        return (item.isVideo() ? "v" : "a") + item.getId();
    }
}
