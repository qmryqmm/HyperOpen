package io.github.qmryqmm.hyperopen.safety;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.qmryqmm.hyperopen.util.IpcExecutor;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * SystemUI 进程内的安全模式守卫：负责启动期安全闸门查询、未捕获异常哨兵上报及延迟存活确认。
 * 所有跨进程与反射调用均做异常隔离，防止安全机制自身引发宿主崩溃。
 */
public final class SafetyGuard {
    private static final String TAG = "HyperOpen_Safety";

    private static final Uri PROVIDER_URI = Uri.parse("content://io.github.qmryqmm.hyperopen.provider");
    private static final String M_PROVIDER_CHECK  = "safety_check";
    private static final String M_PROVIDER_REPORT = "safety_report_crash";
    private static final String M_PROVIDER_HEART  = "safety_heartbeat";
    private static final String M_PROVIDER_STATE  = "safety_state";
    private static final String M_PROVIDER_MARK   = "safety_mark_hooked";

    /** 堆栈命中这些特征时判定为 Hook 相关崩溃 */
    private static final String[] HOOK_SIGNATURES = {
        "io.github.qmryqmm.hyperopen",
        "MiuiGxzwQuickOpenView",
        "MiuiGxzwIconView",
        "CustomHyperOpenContainer",
        "CircularBubbleView",
        "CircularRegionBackdropView",
        "de.robv.android.xposed"
    };

    private static volatile boolean hookAllowed = false;
    private static Context appContext;
    private static final AtomicBoolean crashReported = new AtomicBoolean(false);
    private static boolean sentinelInstalled = false;

    /** 运行期即时停用执行器（由 Hook 侧注册），触发安全模式时立即卸载全部 Hook */
    private static volatile Runnable deactivator;
    /** 保证停用动作仅执行一次 */
    private static final AtomicBoolean deactivated = new AtomicBoolean(false);

    public static void setDeactivator(Runnable r) {
        deactivator = r;
    }

    /** 运行期即时停用全部已安装 Hook（线程安全，仅执行一次） */
    private static void deactivateNow(String why) {
        if (!deactivated.compareAndSet(false, true)) {
            return;
        }
        hookAllowed = false;
        Log.e(TAG, "!!! 安全模式生效（" + why + "），立即停用本进程内全部 Hook !!!");
        final Runnable r = deactivator;
        if (r == null) {
            // Hook 尚未部署或已自行退出：没有可拆的钩子，仅保持 hookAllowed=false
            Log.w(TAG, "当前无已部署的 Hook 需要卸载，本进程后续 Hook 逻辑一律拒绝执行");
            return;
        }
        IpcExecutor.runOnMain(new Runnable() {
            @Override
            public void run() {
                try {
                    r.run();
                } catch (Throwable t) {
                    Log.e(TAG, "即时停用 Hook 时发生异常（安全模式标志已生效，Hook 逻辑已全部关闭）", t);
                }
            }
        });
    }

    /** 进程内启动闸门结论缓存，防止重复调用 safety_check 误把当前会话记为崩溃 */
    private static Boolean decided = null;

    private SafetyGuard() {}

    /**
     * 执行安全闸门检查（需在后台线程调用）；返回 true 允许安装，false 拒绝，null 表示 Provider 暂不可达需重试。
     */
    public static synchronized Boolean install(Context ctx) {
        if (decided != null) {
            return decided;
        }
        if (ctx == null) {
            Log.e(TAG, "无法获取 SystemUI Context，出于安全考虑本次不安装 Hook");
            decided = Boolean.FALSE;
            return decided;
        }
        appContext = ctx;

        // 先安装崩溃哨兵，确保 Provider 暂不可达期间的异常也能被捕获
        installCrashSentinel();

        Bundle state = call(ctx, M_PROVIDER_CHECK, null);
        if (state == null) {
            Log.w(TAG, "无法查询安全模式状态（Provider 不可达），稍后重试");
            return null; // 不写 decided，允许后续重试
        }
        if (state.getBoolean("storage_unavailable", false)) {
            // 存储暂不可用不等于安全模式，不缓存结论以便后续重试
            Log.w(TAG, "安全模式状态存储暂不可用，稍后重试（不视为安全模式）");
            return null;
        }

        boolean safeMode = state.getBoolean("safe_mode", false);
        boolean allowed = state.getBoolean("allowed", !safeMode);
        hookAllowed = allowed;
        decided = allowed;

        if (state.getBoolean("just_triggered", false)) {
            Log.e(TAG, "!!! SystemUI 连续崩溃达阈值，本次启动已自动进入安全模式，全部 Hook 停用 !!!");
        } else if (safeMode) {
            Log.e(TAG, "安全模式处于激活状态，跳过全部 Hook 安装（崩溃计数 "
                + state.getInt("crash_count", 0) + "/" + state.getInt("threshold", 2) + "）");
        } else if (!allowed) {
            Log.i(TAG, "Hook 总开关处于关闭状态，跳过全部 Hook 安装");
        } else {
            Log.i(TAG, "安全模式检查通过，准备安装 Hook（当前崩溃计数 "
                + state.getInt("crash_count", 0) + "/" + state.getInt("threshold", 2) + "）");
            // 安装 Hook 前先登记会话并预约存活心跳，保证安装期崩溃可归因
            call(ctx, M_PROVIDER_MARK, null);
            scheduleHeartbeat();
        }

        return allowed;
    }

    /** 主动拉取一次安全状态；若外部改为停用或进入安全模式，则在主线程立即卸载 Hook。 */
    public static boolean refresh() {
        if (appContext == null) {
            return hookAllowed;
        }
        Bundle state = call(appContext, M_PROVIDER_STATE, null);
        if (state != null && state.getBoolean("storage_unavailable", false)) {
            // 存储暂不可用时维持现状，不误拆已安装的 Hook
            Log.w(TAG, "巡检读到状态存储暂不可用，保持当前 Hook 状态不变");
            return hookAllowed;
        }
        if (state != null) {
            boolean allowed = state.getBoolean("allowed", !state.getBoolean("safe_mode", false));
            hookAllowed = allowed;
            if (!allowed) {
                final String why = "外部状态变更: " + (state.getBoolean("safe_mode", false) ? "安全模式" : "Hook 总开关关闭");
                // 卸载涉及视图树操作，切回主线程执行
                IpcExecutor.runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        deactivateNow(why);
                    }
                });
            }
        }
        return hookAllowed;
    }

    /**
     * 上报 Hook 部署阶段捕获的异常；若因此触发安全模式阈值，立即卸载已安装的 Hook。
     */
    public static void reportDeployFailure(Throwable t) {
        if (appContext == null) {
            Log.e(TAG, "Hook 部署失败，且无 Context 可上报", t);
            return;
        }
        if (!crashReported.compareAndSet(false, true)) {
            return;
        }
        try {
            String reason = "Hook 部署阶段异常: " + describe(t);
            Log.e(TAG, "上报 Hook 部署失败: " + reason);
            Bundle res = call(appContext, M_PROVIDER_REPORT, reason);
            // 达阈值后立即清理半成品 Hook
            if (res != null && res.getBoolean("just_triggered", false)) {
                deactivateNow("Hook 部署异常达阈值");
            }
        } catch (Throwable ignored) {}
    }

    // 崩溃哨兵

    /** 供 MainHook 在首次部署入口同步安装本地崩溃哨兵（纯本地无 IPC）。 */
    public static synchronized void installCrashSentinel(Context ctx) {
        if (ctx != null && appContext == null) {
            Context app = ctx.getApplicationContext();
            appContext = app != null ? app : ctx;
        }
        installCrashSentinel();
    }

    /**
     * 安装未捕获异常哨兵：优先链式挂载 Thread.uncaughtExceptionPreHandler（保留原有日志行为），
     * 不可用时回退 Hook Thread#setDefaultUncaughtExceptionHandler。
     */
    private static synchronized void installCrashSentinel() {
        if (sentinelInstalled) {
            return;
        }
        sentinelInstalled = true;

        Object original = getPreHandler();

        try {
            Method setter = Thread.class.getDeclaredMethod(
                "setUncaughtExceptionPreHandler", Thread.UncaughtExceptionHandler.class);
            setter.setAccessible(true);
            setter.invoke(null, buildSentinel(original));
            Log.i(TAG, "崩溃哨兵已安装 (Thread.setUncaughtExceptionPreHandler)");
            return;
        } catch (Throwable ignored) {}

        try {
            Field field = Thread.class.getDeclaredField("uncaughtExceptionPreHandler");
            field.setAccessible(true);
            field.set(null, buildSentinel(original));
            Log.i(TAG, "崩溃哨兵已安装 (uncaughtExceptionPreHandler 字段)");
            return;
        } catch (Throwable t) {
            Log.w(TAG, "preHandler 路径均不可用，回退 setDefaultUncaughtExceptionHandler: " + t);
        }

        installDefaultHandlerSentinel();
    }

    private static Object getPreHandler() {
        try {
            Method getter = Thread.class.getDeclaredMethod("getUncaughtExceptionPreHandler");
            getter.setAccessible(true);
            return getter.invoke(null);
        } catch (Throwable t) {
            try {
                Field field = Thread.class.getDeclaredField("uncaughtExceptionPreHandler");
                field.setAccessible(true);
                return field.get(null);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    private static Thread.UncaughtExceptionHandler buildSentinel(final Object original) {
        return new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                reportIfHookRelated(e);
                // 链式调用原处理器，保留系统崩溃日志行为
                if (original instanceof Thread.UncaughtExceptionHandler) {
                    try {
                        ((Thread.UncaughtExceptionHandler) original).uncaughtException(t, e);
                    } catch (Throwable ignored) {}
                }
            }
        };
    }

    /** 仅上报与本模块/Hook 目标相关的未捕获异常（每次崩溃仅一次）；达阈值时立即卸载 Hook。 */
    private static void reportIfHookRelated(Throwable e) {
        try {
            if (!isHookRelated(e)) {
                Log.w(TAG, "捕获到与 Hook 无关的未捕获异常，不上报: " + describe(e));
                return;
            }
            if (!crashReported.compareAndSet(false, true)) {
                return;
            }
            String reason = describe(e);
            Log.e(TAG, "捕获到 Hook 相关未捕获异常，立即上报崩溃: " + reason);
            Bundle res = call(appContext, M_PROVIDER_REPORT, reason);
            if (res != null && res.getBoolean("just_triggered", false)) {
                // 连续崩溃已达阈值：不等下次启动，此刻就停用全部 Hook
                deactivateNow("连续崩溃达阈值");
            }
        } catch (Throwable ignored) {}
    }

    private static void installDefaultHandlerSentinel() {
        try {
            XposedHelpers.findAndHookMethod(
                Thread.class, "setDefaultUncaughtExceptionHandler",
                Thread.UncaughtExceptionHandler.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        Object arg = param.args[0];
                        if (arg == null || arg.getClass().getName().contains("SafetyGuard")) {
                            return;
                        }
                        param.args[0] = wrap(arg);
                    }
                }
            );
            Log.i(TAG, "崩溃哨兵已安装 (setDefaultUncaughtExceptionHandler 回退路径)");
        } catch (Throwable t) {
            Log.w(TAG, "回退崩溃哨兵安装失败，仅依赖启动期启发式判定", t);
        }
    }

    private static Thread.UncaughtExceptionHandler wrap(final Object original) {
        return new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                reportIfHookRelated(e);
                if (original instanceof Thread.UncaughtExceptionHandler) {
                    try {
                        ((Thread.UncaughtExceptionHandler) original).uncaughtException(t, e);
                    } catch (Throwable ignored) {}
                }
            }
        };
    }

    private static boolean isHookRelated(Throwable e) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        Throwable cur = e;
        while (cur != null && depth < 8) {
            sb.append(cur.getClass().getName()).append('\n');
            StackTraceElement[] st = cur.getStackTrace();
            if (st != null) {
                for (StackTraceElement el : st) {
                    sb.append(el.getClassName()).append('.').append(el.getMethodName()).append('\n');
                }
            }
            cur = cur.getCause();
            depth++;
        }
        String blob = sb.toString();
        for (String sig : HOOK_SIGNATURES) {
            if (blob.contains(sig)) {
                return true;
            }
        }
        return false;
    }

    private static String describe(Throwable e) {
        if (e == null) {
            return "未知崩溃";
        }
        StackTraceElement[] st = e.getStackTrace();
        StackTraceElement top = (st != null && st.length > 0) ? st[0] : null;
        String head = e.getClass().getName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        return top == null ? head
            : (head + "  @  " + top.getClassName() + "." + top.getMethodName() + ":" + top.getLineNumber());
    }

    // 存活确认

    private static void scheduleHeartbeat() {
        try {
            IpcExecutor.runAsyncDelayed(new Runnable() {
                @Override
                public void run() {
                    call(appContext, M_PROVIDER_HEART, null);
                }
            }, SafetyStore.HEARTBEAT_DELAY_MS);
        } catch (Throwable t) {
            Log.w(TAG, "安排存活确认失败", t);
        }
    }

    // Provider 调用

    private static Bundle call(Context ctx, String method, String arg) {
        if (ctx == null) {
            return null;
        }
        try {
            ContentResolver cr = ctx.getContentResolver();
            if (cr == null) {
                return null;
            }
            return cr.call(PROVIDER_URI, method, arg, null);
        } catch (Throwable t) {
            Log.w(TAG, "调用 Provider 方法 " + method + " 失败: " + t);
            return null;
        }
    }
}
