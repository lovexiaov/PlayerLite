package cn.lovexiaov.lite.player.core.manager;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 全应用共享的线程入口：一个 IO 线程做扫描与 MediaPlayer.prepare，主线程做状态分发。
 *
 * <p>单线程是刻意选择：本地媒体库扫描和 prepare 都不需要并发，少一个线程就少一份内存与竞争。
 *
 * <p>另有一条独立的回收线程：{@code MediaPlayer.release()} 是同步 binder 调用，mediaserver
 * 卡住时（车机切音频路由、HAL 掉线）会一直不返回。这种释放只能丢给专门的线程，既不能压主线程
 * （直接 ANR），也不能压在 IO 线程上（后面排队的 prepare 全被堵死，换歌永远停在“准备中”）。
 */
public final class AppExecutor {

    private static AppExecutor instance;

    private final ExecutorService ioExecutor;
    private final ExecutorService recycleExecutor;
    private final Handler mainHandler;

    private AppExecutor() {
        ioExecutor = Executors.newSingleThreadExecutor(new NamedThreadFactory("pl-io"));
        recycleExecutor = Executors.newSingleThreadExecutor(new NamedThreadFactory("pl-recycle"));
        mainHandler = new Handler(Looper.getMainLooper());
    }

    public static synchronized AppExecutor getInstance() {
        if (instance == null) {
            instance = new AppExecutor();
        }
        return instance;
    }

    public void io(Runnable task) {
        ioExecutor.execute(task);
    }

    /** 释放播放器的专用入口：允许卡住，绝不占用主线程与 IO 线程。 */
    public void recycle(Runnable task) {
        recycleExecutor.execute(task);
    }

    public void main(Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            mainHandler.post(task);
        }
    }

    public Handler mainHandler() {
        return mainHandler;
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final String prefix;
        private final AtomicInteger sequence = new AtomicInteger();

        NamedThreadFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, prefix + "-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
