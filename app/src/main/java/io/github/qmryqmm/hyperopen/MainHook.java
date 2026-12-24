package io.github.qmryqmm.hyperopen;

import android.content.Context;
import android.util.Log;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.hook.HyperOpenHook;
import io.github.qmryqmm.hyperopen.safety.SafetyGuard;
import io.github.qmryqmm.hyperopen.util.IpcExecutor;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Xposed 模块主入口：负责自身进程自检激活，以及在 SystemUI 进程中经安全闸门异步部署 Hook。
 */
public class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "HyperOpen";
    public static final String TARGET_PACKAGE = "com.android.systemui";
    public static final String MODULE_PACKAGE = "io.github.qmryqmm.hyperopen";

    /** 是否已得出明确结论（允许或拒绝）；未决时才允许后续重试与解锁补装 */
    private static volatile boolean concluded = false;
    /** 防止多部署点与重试并发重入 */
    private static final AtomicBoolean deploying = new AtomicBoolean(false);
    /** 已排定一次重试，防止多个部署点重复排队 */
    private static final AtomicBoolean retryPending = new AtomicBoolean(false);
    /** 缓存加载参数，供异步重试与解锁广播补装使用 */
    private static volatile XC_LoadPackage.LoadPackageParam savedLpparam;
    private static volatile Context appContext;
    /** ACTION_USER_UNLOCKED 补装监听只注册一次 */
    private static final AtomicBoolean unlockReceiverArmed = new AtomicBoolean(false);
    /** Provider 未就绪时的后台重试上限，超限后等待用户解锁补装 */
    private static final int MAX_SAFETY_RETRY = 8;
    private static final AtomicInteger safetyRetry = new AtomicInteger(0);

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (MODULE_PACKAGE.equals(lpparam.packageName)) {
            try {
                XposedHelpers.findAndHookMethod(
                    "io.github.qmryqmm.hyperopen.safety.ModuleStatus",
                    lpparam.classLoader,
                    "isModuleActivated",
                    de.robv.android.xposed.XC_MethodReplacement.returnConstant(Boolean.TRUE)
                );
                Log.i(TAG, "已成功激活模块自身进程自检 Hook: " + lpparam.processName);
            } catch (Throwable t) {
                Log.w(TAG, "自检 Hook 挂载失败", t);
            }
            return;
        }

        if (!TARGET_PACKAGE.equals(lpparam.packageName) || !TARGET_PACKAGE.equals(lpparam.processName)) {
            return;
        }

        Log.i(TAG, "检测到小米 SystemUI 进程加载，开始部署指纹快捷方式增强 Hook: " + lpparam.processName);

        // 若 Application 已就绪则直接部署，否则挂载最早可用的 Context 回调
        Context ctx = currentApplication(lpparam);
        if (ctx != null) {
            deploy(lpparam, ctx);
            return;
        }

        if (!armContextCallbacks(lpparam)) {
            Log.e(TAG, "未能挂载任何 Context 回调点，本次启动放弃部署 Hook");
        }
    }

    /**
     * 安全模式闸门：经 SafetyGuard 异步检查通过后再切回主线程安装 Hook，避免阻塞主线程。
     */
    private static void deploy(final XC_LoadPackage.LoadPackageParam lpparam, Context ctx) {
        if (concluded || lpparam == null || ctx == null) {
            return;
        }
        Context app = null;
        try {
            app = ctx.getApplicationContext();
        } catch (Throwable ignored) {}
        final Context resolvedCtx = app != null ? app : ctx;

        savedLpparam = lpparam;
        appContext = resolvedCtx;

        // 先在当前线程同步安装本地崩溃哨兵（无 IPC）
        try {
            SafetyGuard.installCrashSentinel(resolvedCtx);
        } catch (Throwable ignored) {}

        armUnlockReceiver();

        if (!deploying.compareAndSet(false, true)) {
            return;
        }
        if (concluded) {
            deploying.set(false);
            return;
        }

        IpcExecutor.runAsync(new Runnable() {
            @Override
            public void run() {
                if (concluded) {
                    deploying.set(false);
                    return;
                }
                Boolean allowed;
                try {
                    allowed = SafetyGuard.install(resolvedCtx);
                } catch (Throwable t) {
                    Log.e(TAG, "安全模式检查异常，为保护 SystemUI 本次不安装 Hook", t);
                    deploying.set(false);
                    return;
                }

                if (allowed == null) {
                    // 状态暂不可查时在后台指数退避重试
                    deploying.set(false);
                    scheduleRetry();
                    return;
                }

                concluded = true;
                retryPending.set(false);

                if (!allowed) {
                    Log.e(TAG, "安全模式已激活或 Hook 开关已关闭 → 本次启动不安装任何 Hook，SystemUI 将以原生状态运行");
                    deploying.set(false);
                    return;
                }

                IpcExecutor.runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            // 注册运行期停用回调，供崩溃达阈值时立即卸载 Hook
                            SafetyGuard.setDeactivator(new Runnable() {
                                @Override
                                public void run() {
                                    HyperOpenHook.uninstall();
                                }
                            });
                            HyperOpenHook.hook(lpparam);
                            HyperOpenHook.ensureProcessReceivers(resolvedCtx);
                            HyperOpenConfig.refreshAsync(resolvedCtx);
                            HyperOpenHook.attachExistingQuickOpenView(lpparam.classLoader);
                            io.github.qmryqmm.hyperopen.hook.FodIconHook.attachExistingAnimView(lpparam.classLoader);
                            HyperOpenHook.reportInjectedStatus(resolvedCtx);
                            Log.i(TAG, "Hook 部署流程结束");
                        } catch (Throwable t) {
                            Log.e(TAG, "Hook 部署发生未预期异常", t);
                            IpcExecutor.runAsync(new Runnable() {
                                @Override
                                public void run() {
                                    try {
                                        SafetyGuard.reportDeployFailure(t);
                                    } catch (Throwable ignored) {}
                                }
                            });
                        } finally {
                            deploying.set(false);
                        }
                    }
                });
            }
        });
    }

    /**
     * Provider 暂不可达时的后台指数退避重试（1s 起，30s 封顶），超限后等待用户解锁事件补装。
     */
    private static void scheduleRetry() {
        if (!retryPending.compareAndSet(false, true)) {
            return;
        }
        int attempt = safetyRetry.get() + 1;
        if (attempt > MAX_SAFETY_RETRY) {
            retryPending.set(false);
            Log.e(TAG, "多次重试后仍无法确认安全模式状态，转入等待用户解锁事件（ACTION_USER_UNLOCKED）补装");
            return;
        }
        safetyRetry.set(attempt);
        final long delay = Math.min(500L << attempt, 30000L);
        Log.w(TAG, "安全模式状态暂不可查，第 " + attempt + " 次重试将在 " + delay + "ms 后进行（后台线程）");
        try {
            // 在后台线程执行重试，避免模块进程冷启动阻塞 SystemUI 主线程
            IpcExecutor.runAsyncDelayed(new Runnable() {
                @Override
                public void run() {
                    retryPending.set(false);
                    XC_LoadPackage.LoadPackageParam lp = savedLpparam;
                    Context c = appContext;
                    if (lp == null || c == null) {
                        return;
                    }
                    deploy(lp, c);
                }
            }, delay);
        } catch (Throwable t) {
            retryPending.set(false);
            Log.e(TAG, "安排安全模式重试失败", t);
        }
    }

    /**
     * 注册 ACTION_USER_UNLOCKED 监听（进程级一次）：Direct Boot 解锁后补装 Hook 并刷新真实配置。
     */
    private static void armUnlockReceiver() {
        if (!unlockReceiverArmed.compareAndSet(false, true)) {
            return;
        }
        try {
            final Context c = appContext;
            if (c == null) {
                unlockReceiverArmed.set(false);
                return;
            }
            android.content.IntentFilter filter =
                new android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED);
            android.content.BroadcastReceiver receiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, android.content.Intent intent) {
                    Log.i(TAG, "收到 ACTION_USER_UNLOCKED，尝试补装 Hook 并刷新配置");
                    try {
                        HyperOpenConfig.refreshAsync(c);
                    } catch (Throwable ignored) {}
                    XC_LoadPackage.LoadPackageParam lp = savedLpparam;
                    if (lp != null) {
                        deploy(lp, c);
                    }
                }
            };
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                c.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                c.registerReceiver(receiver, filter);
            }
            Log.i(TAG, "ACTION_USER_UNLOCKED 补装监听已注册");
        } catch (Throwable t) {
            unlockReceiverArmed.set(false);
            Log.w(TAG, "注册用户解锁广播失败", t);
        }
    }

    private static Context currentApplication(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> helper = XposedHelpers.findClass("android.app.AndroidAppHelper", lpparam.classLoader);
            Object ctx = XposedHelpers.callStaticMethod(helper, "currentApplication");
            return ctx instanceof Context ? (Context) ctx : null;
        } catch (Throwable t) {
            Log.w(TAG, "获取当前 Application 失败: " + t);
            return null;
        }
    }

    /**
     * 依次挂载 Application/Instrumentation 回调点，任一触发即完成部署。
     */
    private static boolean armContextCallbacks(XC_LoadPackage.LoadPackageParam lpparam) {
        boolean armed = false;

        try {
            XposedHelpers.findAndHookMethod("android.app.Application", lpparam.classLoader,
                "attachBaseContext", Context.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        Object self = param.thisObject;
                        Context ctx = self instanceof Context ? (Context) self : null;
                        if (ctx == null && param.args.length > 0 && param.args[0] instanceof Context) {
                            ctx = (Context) param.args[0];
                        }
                        if (ctx != null) {
                            deploy(lpparam, ctx);
                        }
                    }
                });
            armed = true;
            Log.i(TAG, "已挂载 Application#attachBaseContext 部署点");
        } catch (Throwable t) {
            Log.w(TAG, "挂载 Application#attachBaseContext 失败", t);
        }

        try {
            XposedHelpers.findAndHookMethod("android.app.Application", lpparam.classLoader,
                "onCreate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.thisObject instanceof Context) {
                            deploy(lpparam, (Context) param.thisObject);
                        }
                    }
                });
            armed = true;
            Log.i(TAG, "已挂载 Application#onCreate 部署点");
        } catch (Throwable t) {
            Log.w(TAG, "挂载 Application#onCreate 失败", t);
        }

        try {
            XposedHelpers.findAndHookMethod("android.app.Instrumentation", lpparam.classLoader,
                "callApplicationOnCreate", android.app.Application.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.args.length > 0 && param.args[0] instanceof Context) {
                            deploy(lpparam, (Context) param.args[0]);
                        }
                    }
                });
            armed = true;
            Log.i(TAG, "已挂载 Instrumentation#callApplicationOnCreate 部署点");
        } catch (Throwable t) {
            Log.w(TAG, "挂载 Instrumentation#callApplicationOnCreate 失败", t);
        }

        return armed;
    }
}
