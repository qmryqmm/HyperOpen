package io.github.qmryqmm.hyperopen.util;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * SystemUI 进程内专用的跨进程与后台任务调度器。
 * ContentResolver.call() 等跨进程调用可能因模块进程被冻结而阻塞，严禁在主线程或手势线程执行。
 */
public final class IpcExecutor {
    private static final String TAG = "HyperOpen_Ipc";

    private static volatile Handler sBg;
    private static volatile Handler sMain;
    private static volatile ExecutorService sShortcutPool;

    private IpcExecutor() {}

    private static Handler bg() {
        Handler h = sBg;
        if (h == null) {
            synchronized (IpcExecutor.class) {
                h = sBg;
                if (h == null) {
                    HandlerThread t = new HandlerThread("HyperOpen-IPC", Process.THREAD_PRIORITY_BACKGROUND);
                    t.start();
                    h = new Handler(t.getLooper());
                    sBg = h;
                }
            }
        }
        return h;
    }

    private static ExecutorService shortcutPool() {
        ExecutorService pool = sShortcutPool;
        if (pool == null) {
            synchronized (IpcExecutor.class) {
                pool = sShortcutPool;
                if (pool == null) {
                    ThreadFactory tf = new ThreadFactory() {
                        private final AtomicInteger seq = new AtomicInteger(1);

                        @Override
                        public Thread newThread(Runnable runnable) {
                            Thread t = new Thread(runnable, "HyperOpen-Shortcut-" + seq.getAndIncrement());
                            t.setDaemon(true);
                            return t;
                        }
                    };
                    ThreadPoolExecutor executor = new ThreadPoolExecutor(
                            2,
                            4,
                            30L,
                            TimeUnit.SECONDS,
                            new LinkedBlockingQueue<Runnable>(32),
                            tf,
                            new ThreadPoolExecutor.CallerRunsPolicy() {
                                @Override
                                public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
                                    // 拒绝回退到调用线程（主线程/手势线程）执行，改由溢出守护线程处理
                                    if (!e.isShutdown()) {
                                        Thread fallback = new Thread(r, "HyperOpen-Shortcut-Overflow");
                                        fallback.setDaemon(true);
                                        fallback.start();
                                    }
                                }
                            }
                    );
                    executor.allowCoreThreadTimeOut(true);
                    pool = executor;
                    sShortcutPool = pool;
                }
            }
        }
        return pool;
    }

    private static Handler main() {
        Handler h = sMain;
        if (h == null) {
            h = new Handler(Looper.getMainLooper());
            sMain = h;
        }
        return h;
    }

    /** 在后台控制 IPC 单线程执行（串行，异常被吞掉并记录，绝不外抛）。 */
    public static void runAsync(final Runnable r) {
        runAsyncDelayed(r, 0);
    }

    /** 延迟指定毫秒后在后台串行 IPC 线程执行任务。 */
    public static void runAsyncDelayed(final Runnable r, long delayMs) {
        if (r == null) {
            return;
        }
        try {
            bg().postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        r.run();
                    } catch (Throwable t) {
                        Log.w(TAG, "后台任务异常", t);
                    }
                }
            }, Math.max(0, delayMs));
        } catch (Throwable t) {
            Log.w(TAG, "投递后台任务失败", t);
        }
    }

    /** 在独立的快捷方式执行线程池中异步运行，防止慢快捷方式阻塞 15s 安全心跳与配置同步。 */
    public static void runShortcutAsync(final Runnable r) {
        if (r == null) {
            return;
        }
        try {
            shortcutPool().execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        r.run();
                    } catch (Throwable t) {
                        Log.w(TAG, "快捷方式后台任务异常", t);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "投递快捷方式任务失败", t);
        }
    }

    /** 切回主线程执行；若当前已在主线程则直接执行。 */
    public static void runOnMain(final Runnable r) {
        if (r == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                r.run();
            } catch (Throwable t) {
                Log.w(TAG, "主线程任务异常", t);
            }
            return;
        }
        try {
            main().post(new Runnable() {
                @Override
                public void run() {
                    try {
                        r.run();
                    } catch (Throwable t) {
                        Log.w(TAG, "主线程任务异常", t);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "投递主线程任务失败", t);
        }
    }
}
