package io.github.qmryqmm.hyperopen.hook;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Point;
import android.os.Build;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.Member;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * SystemUI 指纹快捷面板核心 Hook 入口与生命周期编排器：
 * 负责核心容器注入/展开/触摸/退场/广播/安全模式卸载，并将跨版本反射、
 * 延迟重调度/停留锁屏放行与蓝牙解锁 Toast 拦截分别委托给
 * {@link SystemUiCompat}、{@link UnlockStayScreenHook} 与 {@link BleUnlockToastHook}。
 */
public class HyperOpenHook {
    private static final String TAG = "HyperOpen_Hook";
    private static final String CONTAINER_TAG = "hyperos_custom_hyperopen_container";

    /** 宿主 View 上的附加字段：本模块额外加到窗口上的 flag（用于复位时精确还原，不误删原生 flag） */
    private static final String FIELD_ADDED_FLAGS = "hyperOpenAddedWindowFlags";
    /** 宿主 View 上的附加字段：attach 状态监听器（卸载时摘除） */
    private static final String FIELD_ATTACH_LISTENER = "hyperOpenAttachListener";

    /** 本模块在展开时为窗口追加的 flag */
    private static final int OUR_WINDOW_FLAGS =
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_BLUR_BEHIND;

    /**
     * 全部已安装 Hook 的卸载句柄。
     *
     * 安全模式在运行期被触发时，必须能立刻把已经装上去的 Hook 全部拆掉 ——
     * 只靠「下次启动不装」是不够的：用户此刻的 SystemUI 仍在崩溃，等待重启
     * 意味着还要再崩若干次。因此这里保存每一个 Unhook，供 {@link #uninstall()} 使用。
     */
    private static final List<XC_MethodHook.Unhook> HANDLES =
        Collections.synchronizedList(new ArrayList<XC_MethodHook.Unhook>());

    /**
     * Hook 是否处于生效状态。
     *
     * 所有回调入口都先查这个 volatile 标志：安全模式一旦触发，标志立刻置 false，
     * 即使某个回调正在执行、或卸载句柄尚未全部处理完，也不会再有任何本模块逻辑
     * 作用于 SystemUI。这是一次内存读取，不产生跨进程开销。
     */
    private static volatile boolean active = false;

    /** 已被注入 CustomHyperOpenContainer 的宿主 View（弱引用，避免拖住 SystemUI 视图树） */
    private static final List<WeakReference<FrameLayout>> HOSTS =
        Collections.synchronizedList(new ArrayList<WeakReference<FrameLayout>>());

    /**
     * 进程级广播接收器（配置热重载 / 息屏复位）。
     * 只注册一次：旧实现每构造一个 QuickOpenView 就注册一个接收器，既泄漏又会重复刷新。
     */
    private static Context receiverContext;
    private static BroadcastReceiver configReceiver;
    private static BroadcastReceiver screenReceiver;

    /** 当前活跃主指 ID（防止第二指搭边再抬主指导致触点瞬间跳变） */
    private static volatile int activePointerId = MotionEvent.INVALID_POINTER_ID;

    /** UP/CANCEL 收尾任务已投递到主线程但尚未执行的跨线程竞态标记 */
    private static volatile boolean sFinishPosted = false;

    static boolean isActive() {
        return active;
    }

    public static void hook(XC_LoadPackage.LoadPackageParam lpparam) {
        final ClassLoader cl = lpparam.classLoader;

        // 每次部署前清空历史句柄，避免重复部署时句柄表里混入上一轮的失效项
        HANDLES.clear();
        SystemUiCompat.resetTransientState();
        BleUnlockToastHook.reset();
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        sFinishPosted = false;
        active = true;

        // 配置异步刷新完成后（主线程回调），把新配置推给所有未处于展示态的容器。
        // 展示中的容器不热替换配置，避免手势进行中几何参数突变；下次展开会自动取最新缓存。
        HyperOpenConfig.setOnConfigUpdatedListener(new HyperOpenConfig.OnConfigUpdatedListener() {
            @Override
            public void onConfigUpdated(HyperOpenConfig config) {
                if (!active) return;
                for (FrameLayout host : snapshotHosts()) {
                    try {
                        CustomHyperOpenContainer c = getContainer(host);
                        if (c != null && c.getVisibility() != View.VISIBLE) {
                            c.updateConfig(config);
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "推送新配置到容器失败", t);
                    }
                }
            }
        });

        try {
            final Class<?> quickOpenViewClass = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiGxzwQuickOpenView", cl
            );

            // 1. Hook 构造函数：注入 CustomHyperOpenContainer 并挂载到 view 上
            record(XposedBridge.hookAllConstructors(quickOpenViewClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    if (!active) return;
                    if (param.thisObject instanceof FrameLayout) {
                        attachToHostViewIfNeeded((FrameLayout) param.thisObject, cl);
                    }
                }
            }));

            // 2. Hook startShowQuickOpenItemAnimation：完全接管展开流程，阻止系统默认5项图标与扇形黑底
            record(XposedHelpers.findAndHookMethod(quickOpenViewClass, "startShowQuickOpenItemAnimation", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (!active) return;
                    FrameLayout view = (FrameLayout) param.thisObject;

                    // 完全阻止系统原生 startShowQuickOpenItemAnimation 执行 (避免创建原生5项View、动画和扇形黑底)
                    param.setResult(null);

                    // 展开路径只读进程内缓存：绝不在手势线程上同步调用 ContentProvider。
                    // 模块进程常被系统冻结，同步 call() 需先解冻，秒级阻塞会直接导致 SystemUI 输入 ANR。
                    // 配置变更由广播实时推送，这里仅做节流的后台兜底刷新。
                    HyperOpenConfig latestConfig = HyperOpenConfig.getCached();
                    HyperOpenConfig.refreshAsyncThrottled(view.getContext());

                    // 获取或创建 CustomHyperOpenContainer
                    CustomHyperOpenContainer container = (CustomHyperOpenContainer)
                        XposedHelpers.getAdditionalInstanceField(view, "customContainer");

                    // 若容器已处于展示状态且未在退场中，则无需重复初始化（也不重复下发模糊 / 窗口事务）；
                    // 若正处于退场动画收尾期被新一轮展开打断，则放行进入后续 setupAndExpand 抢救并重开面板。
                    if (container != null && container.getVisibility() == View.VISIBLE && !container.isDismissing()) {
                        return;
                    }

                    // 全屏高斯模糊与全屏压暗独立渲染：模糊受 fullscreenBlurMaskAlpha 调控，压暗受 fullscreenDimAlpha 调控
                    // 两者分别容错：applyBlur 签名随系统界面版本变化（见 SystemUiCompat.applyBlurCompat），
                    // 绝不能因模糊解析/调用失败而连带丢掉全屏压暗。
                    float appliedFullscreenBlurPx = -1f;
                    if (latestConfig.fullscreenBlurMaskAlpha <= 0.001f) {
                        appliedFullscreenBlurPx = 0f;
                    }
                    try {
                        Object blurUtils = SystemUiCompat.resolveBlurUtils(view);
                        if (blurUtils != null) {
                            Object vri = XposedHelpers.callMethod(view, "getViewRootImpl");
                            if (latestConfig.fullscreenBlurMaskAlpha <= 0.001f) {
                                // 用户关闭全屏模糊：彻底移除全屏高斯模糊
                                if (vri != null) {
                                    SystemUiCompat.applyBlurCompat(blurUtils, vri, 0);
                                }
                            } else {
                                // 用户开启全屏模糊：根据比例动态设置全屏高斯模糊半径
                                float blurRatio = Math.max(0.0f, Math.min(1.0f, latestConfig.fullscreenBlurMaskAlpha));
                                float blurRadius = (float) XposedHelpers.callMethod(blurUtils, "blurRadiusOfRatio", blurRatio);
                                appliedFullscreenBlurPx = blurRadius;
                                if (vri != null) {
                                    SystemUiCompat.applyBlurCompat(blurUtils, vri, (int) blurRadius);
                                }
                            }
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "设置全屏背景模糊失败(SystemUI " + SystemUiCompat.hostVersionName(view.getContext()) + ")", t);
                    }

                    // 全屏压暗背景（0% ~ 100% 独立控制，与预览界面 Color.Black.copy(alpha = fullscreenDimAlpha) 1:1 严格对齐）
                    try {
                        float dimRatio = Math.max(0.0f, Math.min(1.0f, latestConfig.fullscreenDimAlpha));
                        if (dimRatio <= 0.001f) {
                            view.setBackground(null);
                        } else {
                            int dimAlpha = Math.max(0, Math.min(255, Math.round(dimRatio * 255f)));
                            view.setBackgroundColor(android.graphics.Color.argb(dimAlpha, 0, 0, 0));
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "设置全屏压暗背景失败(SystemUI " + SystemUiCompat.hostVersionName(view.getContext()) + ")", t);
                    }

                    // 允许触摸穿透并更新 WindowManager 布局标记 (开启 FLAG_BLUR_BEHIND 赋能局部模糊)
                    // 与原生 MiuiGxzwQuickOpenView.startShowQuickOpenItemAnimation 严格对齐：
                    // 若当前尚未 attach 到窗口，则置 mPendingUpdateLp = true，交由原生 onAttachedToWindow() 统一提交。
                    try {
                        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) XposedHelpers.getObjectField(view, "mLayoutParams");
                        if (lp != null) {
                            int missing = OUR_WINDOW_FLAGS & ~lp.flags;
                            if (missing != 0) {
                                lp.flags |= missing;
                                Object prev = XposedHelpers.getAdditionalInstanceField(view, FIELD_ADDED_FLAGS);
                                int added = (prev instanceof Integer ? (Integer) prev : 0) | missing;
                                XposedHelpers.setAdditionalInstanceField(view, FIELD_ADDED_FLAGS, added);
                                if (view.isAttachedToWindow()) {
                                    WindowManager wm = (WindowManager) XposedHelpers.getObjectField(view, "mWindowManager");
                                    if (wm != null) {
                                        wm.updateViewLayout(view, lp);
                                    }
                                } else {
                                    try {
                                        XposedHelpers.setBooleanField(view, "mPendingUpdateLp", true);
                                    } catch (Throwable ignored) {}
                                }
                            }
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "更新 LayoutParams 失败", t);
                    }

                    // 清理可能残余的原生 item 数据
                    try {
                        XposedHelpers.callMethod(view, "cleanQuickOpenItemList");
                    } catch (Throwable ignored) {}

                    // 移除并置空宿主 mQuickLoadingView（三版本通用）：
                    // 阻止原生加载圆环残留，并避免旧版 dismiss() 因 mQuickLoadingView 非空走 150ms 渐隐阻塞窗口。
                    try {
                        Object loadingView = XposedHelpers.getObjectField(view, "mQuickLoadingView");
                        if (loadingView instanceof View) {
                            View lv = (View) loadingView;
                            if (lv.getParent() instanceof ViewGroup) {
                                ((ViewGroup) lv.getParent()).removeView(lv);
                            }
                        }
                        XposedHelpers.setObjectField(view, "mQuickLoadingView", null);
                    } catch (Throwable ignored) {}

                    // 隐藏原生的所有其它子 View (标题、副标题、教学提示等)
                    for (int i = 0; i < view.getChildCount(); i++) {
                        View child = view.getChildAt(i);
                        if (!CONTAINER_TAG.equals(child.getTag()) && child.getVisibility() != View.GONE) {
                            child.setVisibility(View.GONE);
                        }
                    }

                    if (container == null) {
                        container = new CustomHyperOpenContainer(view.getContext(), latestConfig, cl);
                        container.setTag(CONTAINER_TAG);
                        view.addView(container, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                        ));
                        XposedHelpers.setAdditionalInstanceField(view, "customContainer", container);
                        rememberHost(view);
                        armDetachReset(view);
                    }

                    // 每次展开前，热更新容器配置！
                    // 先注入真实全屏模糊半径：组件 blur drawable 会按
                    // sqrt(全屏² + 组件²) 组合，避免小半径组件在面板上挖出清晰的洞。
                    container.setFullscreenBlurRadiusPx(appliedFullscreenBlurPx);
                    container.updateConfig(latestConfig);

                    float[] fod = SystemUiCompat.resolveFodCenter(view, cl, getDisplaySize(view.getContext()));
                    float fodX = fod[0];
                    float fodY = fod[1];

                    // 异步上报实机真实 FOD 中心坐标至模块配置，供 App 预览 1:1 绝对对齐
                    HyperOpenConfig.reportRealFodCenterAsync(view.getContext(), fodX, fodY);

                    sFinishPosted = false;
                    container.setVisibility(View.VISIBLE);
                    container.bringToFront();
                    container.setupAndExpand(fodX, fodY);
                    Log.i(TAG, "CustomHyperOpenContainer 展开成功，指纹中心: (" + fodX + ", " + fodY + ")");

                    // 在指纹快捷面板完全展开展示的这一瞬间，后台轻量唤醒/解冻模块 App 进程（纯粹 Provider 探活，零前台弹窗）
                    // 若用户随后滑动选中了依赖 Root 的快捷方式，模块已被解冻处于活跃态，am start 命令可秒级响应
                    warmupModuleProcessAsync(view.getContext());
                }
            }));

            // 3. Hook dismiss：退出并复位自定义容器。
            // 跨版本签名：17.03.x / 20250121.x 为 dismiss(I)V；20240808.0 / 20230316.0 为无参 dismiss()V。
            // 先装带参签名，NoSuchMethodError 时降级装无参签名，after 语义一致。
            XC_MethodHook dismissResetHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    if (!active) return;
                    resetHostState((FrameLayout) param.thisObject, "dismiss");
                }
            };
            try {
                record(XposedHelpers.findAndHookMethod(quickOpenViewClass, "dismiss", int.class, dismissResetHook));
            } catch (NoSuchMethodError e) {
                Log.i(TAG, "未找到 dismiss(I)V，降级安装无参 dismiss()V（20240808.0 / 20230316.0）");
                record(XposedHelpers.findAndHookMethod(quickOpenViewClass, "dismiss", dismissResetHook));
            }

            Log.i(TAG, "已成功安装 MiuiGxzwQuickOpenView 核心生命周期接管 Hook！");

        } catch (Throwable t) {
            Log.e(TAG, "Hook MiuiGxzwQuickOpenView 异常", t);
        }

        // 4. Hook MiuiGxzwIconView$2.onPointerEvent(MotionEvent) 拦截手势事件并驱动蜂窝鱼眼
        try {
            Class<?> iconView2Class = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiGxzwIconView$2", cl
            );
            record(XposedHelpers.findAndHookMethod(iconView2Class, "onPointerEvent", MotionEvent.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (!active) return;
                    try {
                        Object listener = param.thisObject;
                        final Object iconView = XposedHelpers.getObjectField(listener, "this$0");
                        if (iconView == null) return;

                        final Object quickOpenView = XposedHelpers.getObjectField(iconView, "mMiuiGxzwQuickOpenView");
                        if (quickOpenView == null) return;

                        final FrameLayout frameLayout = (FrameLayout) quickOpenView;
                        final CustomHyperOpenContainer container = (CustomHyperOpenContainer)
                            XposedHelpers.getAdditionalInstanceField(frameLayout, "customContainer");

                        MotionEvent event = (MotionEvent) param.args[0];
                        int action = event.getActionMasked();

                        // 无论面板是否已展开，先记录并追踪主指 activePointerId；
                        // 收到 ACTION_DOWN 时绝不拦截，并在退场期优先终止/完成旧退场再交由宿主响应。
                        if (action == MotionEvent.ACTION_DOWN) {
                            activePointerId = event.getPointerId(0);
                            if (container != null && (container.isDismissing() || sFinishPosted)) {
                                io.github.qmryqmm.hyperopen.util.IpcExecutor.runOnMain(new Runnable() {
                                    @Override
                                    public void run() {
                                        sFinishPosted = false;
                                        container.forceFinishPendingDismiss();
                                    }
                                });
                            }
                            return;
                        }

                        // 只有在自定义快捷面板处于展示态时，才拦截后续手势
                        if (container == null || container.getVisibility() != View.VISIBLE) {
                            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                                activePointerId = MotionEvent.INVALID_POINTER_ID;
                            }
                            return;
                        }

                        // 退场期间：绝不拦截 ACTION_DOWN（已在上方放行），仅吞掉 MOVE/UP/CANCEL 及多余多指事件
                        if (container.isDismissing() || sFinishPosted) {
                            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                                activePointerId = MotionEvent.INVALID_POINTER_ID;
                                try {
                                    XposedHelpers.setBooleanField(iconView, "isCatchDownEvent", false);
                                } catch (Throwable ignored) {}
                            }
                            if (action == MotionEvent.ACTION_MOVE
                                    || action == MotionEvent.ACTION_UP
                                    || action == MotionEvent.ACTION_CANCEL
                                    || action == MotionEvent.ACTION_POINTER_DOWN
                                    || action == MotionEvent.ACTION_POINTER_UP) {
                                param.setResult(null);
                            }
                            return;
                        }

                        if (action == MotionEvent.ACTION_POINTER_DOWN) {
                            if (activePointerId == MotionEvent.INVALID_POINTER_ID && event.getPointerCount() > 0) {
                                activePointerId = event.getPointerId(event.getActionIndex());
                            }
                            param.setResult(null);
                            return;
                        }

                        if (action == MotionEvent.ACTION_MOVE) {
                            int pointerIndex = activePointerId != MotionEvent.INVALID_POINTER_ID
                                ? event.findPointerIndex(activePointerId) : -1;
                            if (pointerIndex < 0) {
                                if (event.getPointerCount() <= 0) {
                                    param.setResult(null);
                                    return;
                                }
                                pointerIndex = 0;
                                activePointerId = event.getPointerId(0);
                            }
                            final float rawX = event.getRawX(pointerIndex);
                            final float rawY = event.getRawY(pointerIndex);
                            // 折叠 120Hz/240Hz 高频触摸采样：每帧最多在主线程执行一次鱼眼计算，零 Runnable 分配
                            container.scheduleFingerMove(rawX, rawY);
                            param.setResult(null); // 拦截原生滑动处理，避免原生逻辑干扰
                        } else if (action == MotionEvent.ACTION_POINTER_UP) {
                            int actionIndex = event.getActionIndex();
                            int upPointerId = event.getPointerId(actionIndex);
                            if (upPointerId != activePointerId) {
                                // 第二指搭边后先抬起：吞掉事件，继续精确追踪原主指，防止提前关窗或跳变
                                param.setResult(null);
                                return;
                            }
                            // 主指抬起（第二指仍搭边）：立即以主指结束本次选择并退场，绝不切换到边缘手指造成触点跳变
                            activePointerId = MotionEvent.INVALID_POINTER_ID;
                            dispatchHookFinish(iconView, quickOpenView, container, true);
                            param.setResult(null);
                        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                            final boolean isUp = (action == MotionEvent.ACTION_UP);
                            activePointerId = MotionEvent.INVALID_POINTER_ID;
                            dispatchHookFinish(iconView, quickOpenView, container, isUp);
                            param.setResult(null);
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "onPointerEvent hook error", t);
                    }
                }
            }));
            Log.i(TAG, "已成功安装 MiuiGxzwIconView$2.onPointerEvent 触摸拦截 Hook！");
        } catch (Throwable t) {
            Log.e(TAG, "Hook MiuiGxzwIconView$2 失败", t);
        }

        // 5–10. 延迟重调度 / 人脸蓝牙可信设备停留长按 / 跳过系统进入圆环动画 Hook
        UnlockStayScreenHook.install(cl);

        // 11. 蓝牙解锁成功 Toast 拦截 Hook
        BleUnlockToastHook.install();
    }

    private static void dispatchHookFinish(
            final Object iconView,
            final Object quickOpenView,
            final CustomHyperOpenContainer container,
            final boolean isUp) {
        // 对齐原生 MiuiGxzwIconView$2：松手或取消时必须将 isCatchDownEvent 复位为 false
        try {
            XposedHelpers.setBooleanField(iconView, "isCatchDownEvent", false);
        } catch (Throwable ignored) {}

        Runnable finishTask = new Runnable() {
            @Override
            public void run() {
                sFinishPosted = false;
                if (!active || container.getVisibility() != View.VISIBLE || container.isDismissing()) {
                    return;
                }
                // 对齐原生 Lambda4：通知 MiuiGxzwIconView 手指已抬起，确保传感器/动画状态完整收尾
                try {
                    XposedHelpers.callMethod(iconView, "onTouchUp", true);
                } catch (Throwable ignored) {}

                container.startDismiss(isUp, new Runnable() {
                    @Override
                    public void run() {
                        try {
                            SystemUiCompat.dismissCompat(quickOpenView);
                        } catch (Throwable t) {
                            Log.e(TAG, "调用 dismiss 异常", t);
                        }
                    }
                });
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            finishTask.run();
        } else {
            sFinishPosted = true;
            io.github.qmryqmm.hyperopen.util.IpcExecutor.runOnMain(finishTask);
        }
    }

    /**
     * 向指定的 MiuiGxzwQuickOpenView 实例注入 CustomHyperOpenContainer（幂等）。
     * 供构造函数 Hook 与异步延迟部署后对已存在单例的回溯挂载共用。
     */
    private static void attachToHostViewIfNeeded(FrameLayout view, ClassLoader cl) {
        if (!active || view == null || cl == null) return;
        if (getContainer(view) != null || view.findViewWithTag(CONTAINER_TAG) != null) {
            rememberHost(view);
            return;
        }
        Context context = view.getContext();
        // 仅读进程内缓存（首轮以 XSharedPreferences 本地文件兜底），不做跨进程调用；
        // 最新配置由后台线程异步拉取后再推送进来。
        HyperOpenConfig config = HyperOpenConfig.getCached();
        final CustomHyperOpenContainer container = new CustomHyperOpenContainer(context, config, cl);
        container.setTag(CONTAINER_TAG);
        container.setVisibility(View.GONE);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        );
        view.addView(container, lp);
        XposedHelpers.setAdditionalInstanceField(view, "customContainer", container);
        rememberHost(view);

        // 宿主窗口被移除（息屏、锁屏重建、指纹图层销毁等）时立刻复位，
        // 绝不让 VISIBLE 容器 / 追加的窗口 flag 残留到下一次 attach。
        armDetachReset(view);

        // 注册配置实时更新与息屏复位广播监听（进程级，只注册一次）
        ensureProcessReceivers(context);

        // 后台异步预取最新配置
        HyperOpenConfig.refreshAsync(context);

        Log.i(TAG, "已成功向 MiuiGxzwQuickOpenView 注入 CustomHyperOpenContainer！");
    }

    /**
     * Hook 安装完成后，经 MiuiFingerPrintFactory 反射链回溯查找进程内已先期构造的
     * MiuiGxzwQuickOpenView 单例并补挂载容器，防止异步安全门放行前宿主已完成构造。
     */
    public static void attachExistingQuickOpenView(final ClassLoader cl) {
        if (!active || cl == null) return;
        try {
            Class<?> factoryClass = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiFingerPrintFactory", cl
            );
            Object mgr = XposedHelpers.callStaticMethod(factoryClass, "getFingerPrintManager");
            if (mgr == null) return;
            Object iconView = SystemUiCompat.tryGetField(mgr, "mMiuiGxzwIconView");
            Object quickOpenView = iconView != null ? SystemUiCompat.tryGetField(iconView, "mMiuiGxzwQuickOpenView") : null;
            if (quickOpenView instanceof FrameLayout) {
                final FrameLayout host = (FrameLayout) quickOpenView;
                io.github.qmryqmm.hyperopen.util.IpcExecutor.runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        attachToHostViewIfNeeded(host, cl);
                    }
                });
            }
        } catch (Throwable t) {
            Log.d(TAG, "回溯绑定已有 MiuiGxzwQuickOpenView 跳过或未就绪: " + t.getMessage());
        }
    }

    // ──────────────────────────────────────────────────────────────
    // 状态复位：dismiss / 息屏 / 窗口移除 统一走这里
    // ──────────────────────────────────────────────────────────────

    private static CustomHyperOpenContainer getContainer(FrameLayout host) {
        Object o = XposedHelpers.getAdditionalInstanceField(host, "customContainer");
        return o instanceof CustomHyperOpenContainer ? (CustomHyperOpenContainer) o : null;
    }

    /**
     * 把宿主恢复到「从未展开过」的状态：容器隐藏复位、全屏模糊清零、
     * 本模块追加的窗口 flag 精确还原。操作幂等，可重复调用。
     * 必须在主线程调用。
     */
    private static void resetHostState(FrameLayout view, String why) {
        if (view == null) return;
        sFinishPosted = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;

        CustomHyperOpenContainer container = getContainer(view);
        if (container != null) {
            try {
                if ("uninstall".equals(why)) {
                    container.discardPendingDismissOnUninstall();
                }
                container.resetBubbles();
            } catch (Throwable t) {
                Log.w(TAG, "复位气泡失败(" + why + ")", t);
            }
            if (container.getVisibility() != View.GONE) {
                container.setVisibility(View.GONE);
            }
        }

        try {
            view.setBackground(null);
        } catch (Throwable ignored) {}

        // 原生 removeQuickView() 在移除窗口时已经调用过 applyBlur(vri, 0)；
        // 仅当宿主仍附着在窗口上时才补充清零全屏模糊，避免冗余跨线程/渲染调用。
        if (view.isAttachedToWindow()) {
            try {
                Object blurUtils = SystemUiCompat.resolveBlurUtils(view);
                if (blurUtils != null) {
                    Object vri = XposedHelpers.callMethod(view, "getViewRootImpl");
                    if (vri != null) {
                        SystemUiCompat.applyBlurCompat(blurUtils, vri, 0);
                    }
                }
            } catch (Throwable ignored) {}
        }

        restoreWindowFlags(view, why);
    }

    /**
     * 还原本模块在展开时追加到窗口 LayoutParams 上的 flag（FLAG_BLUR_BEHIND / FLAG_NOT_TOUCH_MODAL）。
     *
     * 只在窗口仍附着且可见时才下发 updateViewLayout；窗口已移除/不可见时仅修改
     * LayoutParams 对象本身，下次 addView / relayout 自然使用干净的 flag，
     * 不额外给 system_server 增加窗口事务。
     */
    private static void restoreWindowFlags(FrameLayout view, String why) {
        try {
            Object saved = XposedHelpers.getAdditionalInstanceField(view, FIELD_ADDED_FLAGS);
            if (!(saved instanceof Integer)) return;
            XposedHelpers.removeAdditionalInstanceField(view, FIELD_ADDED_FLAGS);
            int added = (Integer) saved;
            if (added == 0) return;

            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) XposedHelpers.getObjectField(view, "mLayoutParams");
            if (lp == null || (lp.flags & added) == 0) return;
            lp.flags &= ~added;

            if (view.isAttachedToWindow() && view.getWindowVisibility() == View.VISIBLE) {
                WindowManager wm = (WindowManager) XposedHelpers.getObjectField(view, "mWindowManager");
                if (wm != null) {
                    wm.updateViewLayout(view, lp);
                }
            }
            Log.i(TAG, "已还原窗口 flag(" + why + "): 0x" + Integer.toHexString(added));
        } catch (Throwable t) {
            Log.w(TAG, "还原窗口 flag 失败(" + why + ")", t);
        }
    }

    /** 宿主窗口被移除时立即复位，防止 VISIBLE 容器 / 追加 flag 残留到下一次 attach */
    private static void armDetachReset(final FrameLayout view) {
        try {
            if (XposedHelpers.getAdditionalInstanceField(view, FIELD_ATTACH_LISTENER) != null) {
                return;
            }
            View.OnAttachStateChangeListener l = new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {}

                @Override
                public void onViewDetachedFromWindow(View v) {
                    if (!active) return;
                    try {
                        resetHostState((FrameLayout) v, "detached");
                    } catch (Throwable t) {
                        Log.w(TAG, "窗口移除复位失败", t);
                    }
                }
            };
            view.addOnAttachStateChangeListener(l);
            XposedHelpers.setAdditionalInstanceField(view, FIELD_ATTACH_LISTENER, l);
        } catch (Throwable t) {
            Log.w(TAG, "挂载窗口移除复位监听失败", t);
        }
    }

    /** 息屏时：若面板仍处于展示态，先走原生 dismiss 收尾，再无条件复位本模块状态 */
    private static void onScreenOff() {
        if (!active) return;
        for (FrameLayout host : snapshotHosts()) {
            try {
                CustomHyperOpenContainer c = getContainer(host);
                if (c != null && c.getVisibility() == View.VISIBLE) {
                    try {
                        SystemUiCompat.dismissCompat(host);
                    } catch (Throwable t) {
                        Log.w(TAG, "息屏时调用原生 dismiss 失败", t);
                    }
                }
                resetHostState(host, "screen_off");
            } catch (Throwable t) {
                Log.w(TAG, "息屏复位失败", t);
            }
        }
    }

    /**
     * 注册进程级广播：
     *   - 配置变更：仅触发后台异步拉取，主线程不做任何跨进程调用；
     *   - 息屏：复位所有宿主，杜绝预览状态直接锁屏后的残留。
     */
    public static synchronized void ensureProcessReceivers(Context context) {
        if (configReceiver != null || context == null) return;
        Context app = context.getApplicationContext();
        final Context ctx = app != null ? app : context;

        BroadcastReceiver cfg = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (!active) return;
                String act = intent != null ? intent.getAction() : null;
                if (io.github.qmryqmm.hyperopen.safety.ModuleStatus.ACTION_PING_HOOK.equals(act)) {
                    reportInjectedStatus(c);
                    return;
                }
                Log.i(TAG, "收到模块配置变更广播，后台异步热重载！");
                io.github.qmryqmm.hyperopen.util.IpcExecutor.runAsync(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            io.github.qmryqmm.hyperopen.safety.SafetyGuard.refresh();
                        } catch (Throwable ignored) {}
                    }
                });
                HyperOpenConfig.refreshAsync(c);
                reportInjectedStatus(c);
            }
        };
        BroadcastReceiver screen = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    onScreenOff();
                }
            }
        };

        try {
            IntentFilter f = new IntentFilter();
            f.addAction(HyperOpenConfig.ACTION_CONFIG_CHANGED);
            f.addAction(io.github.qmryqmm.hyperopen.safety.ModuleStatus.ACTION_PING_HOOK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(cfg, f, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(cfg, f);
            }
            configReceiver = cfg;
        } catch (Throwable t) {
            Log.w(TAG, "注册配置变更广播失败", t);
        }

        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(screen, f, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(screen, f);
            }
            screenReceiver = screen;
        } catch (Throwable t) {
            Log.w(TAG, "注册息屏广播失败", t);
        }

        receiverContext = ctx;
    }

    private static synchronized void releaseProcessReceivers() {
        if (receiverContext == null) return;
        if (configReceiver != null) {
            try { receiverContext.unregisterReceiver(configReceiver); } catch (Throwable ignored) {}
        }
        if (screenReceiver != null) {
            try { receiverContext.unregisterReceiver(screenReceiver); } catch (Throwable ignored) {}
        }
        configReceiver = null;
        screenReceiver = null;
        receiverContext = null;
    }

    private static List<FrameLayout> snapshotHosts() {
        List<FrameLayout> out = new ArrayList<>();
        synchronized (HOSTS) {
            for (WeakReference<FrameLayout> ref : HOSTS) {
                FrameLayout h = ref.get();
                if (h != null) out.add(h);
            }
        }
        return out;
    }

    // ──────────────────────────────────────────────────────────────
    // Hook 卸载：安全模式运行期即时停用
    // ──────────────────────────────────────────────────────────────

    /**
     * 把一次 hook 安装返回的句柄全部登记下来。
     * hookAllMethods / hookAllConstructors 返回的是句柄集合，hookMethod /
     * findAndHookMethod 返回单个句柄，这里统一收口，保证没有漏网的 Hook。
     */
    static void record(Object result) {
        if (result == null) {
            return;
        }
        if (result instanceof XC_MethodHook.Unhook) {
            HANDLES.add((XC_MethodHook.Unhook) result);
        } else if (result instanceof Set) {
            for (Object o : (Set<?>) result) {
                if (o instanceof XC_MethodHook.Unhook) {
                    HANDLES.add((XC_MethodHook.Unhook) o);
                }
            }
        }
    }

    private static void rememberHost(FrameLayout view) {
        synchronized (HOSTS) {
            for (WeakReference<FrameLayout> ref : HOSTS) {
                if (ref.get() == view) {
                    return;
                }
            }
            HOSTS.add(new WeakReference<>(view));
        }
    }

    /**
     * 立刻停用全部 Hook —— 安全模式的执行端。
     *
     * 做三件事，缺一不可：
     *   1. 先把 active 置 false：从这一刻起所有回调直接 return，不再干预 SystemUI；
     *   2. 逐个 unhook：把回调从 Xposed 的钩子链上摘掉，彻底消除调用开销；
     *   3. 把已注入的 CustomHyperOpenContainer 从视图树里摘除并复位，
     *      否则界面上会残留一个半展开的自定义面板。
     *
     * 整个过程被 try/catch 逐项包裹：任何一步失败都不能影响其余步骤，
     * 更不能让清理动作本身成为新的崩溃源。
     *
     * @return 实际卸载成功的 Hook 数量
     */
    public static int uninstall() {
        // 1. 先断逻辑，后拆钩子：避免卸载过程中仍有回调进入本模块代码
        boolean wasActive = active;
        active = false;
        SystemUiCompat.resetTransientState();
        BleUnlockToastHook.reset();
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        sFinishPosted = false;

        if (!wasActive && HANDLES.isEmpty()) {
            return 0;
        }
        Log.e(TAG, "!!! 安全模式触发：正在即时停用全部 Hook !!!");

        HyperOpenConfig.setOnConfigUpdatedListener(null);
        final Context ctx = receiverContext;
        releaseProcessReceivers();

        // 2. 拆除视图树上已注入的自定义容器
        synchronized (HOSTS) {
            for (WeakReference<FrameLayout> ref : HOSTS) {
                FrameLayout host = ref.get();
                if (host == null) continue;
                try {
                    // 先还原模糊与窗口 flag，再摘除容器
                    resetHostState(host, "uninstall");
                    CustomHyperOpenContainer container = getContainer(host);
                    if (container != null) {
                        if (container.getParent() instanceof ViewGroup) {
                            ((ViewGroup) container.getParent()).removeView(container);
                        }
                    }
                    XposedHelpers.removeAdditionalInstanceField(host, "customContainer");
                    Object l = XposedHelpers.getAdditionalInstanceField(host, FIELD_ATTACH_LISTENER);
                    if (l instanceof View.OnAttachStateChangeListener) {
                        host.removeOnAttachStateChangeListener((View.OnAttachStateChangeListener) l);
                    }
                    XposedHelpers.removeAdditionalInstanceField(host, FIELD_ATTACH_LISTENER);
                } catch (Throwable t) {
                    Log.w(TAG, "移除已注入的自定义容器失败", t);
                }
            }
            HOSTS.clear();
        }

        // 3. 逐个卸载 Hook
        int removed = 0;
        List<XC_MethodHook.Unhook> snapshot;
        synchronized (HANDLES) {
            snapshot = new ArrayList<>(HANDLES);
            HANDLES.clear();
        }
        for (XC_MethodHook.Unhook u : snapshot) {
            try {
                Member m = u.getHookedMethod();
                u.unhook();
                removed++;
                if (m != null) {
                    Log.i(TAG, "已卸载 Hook: " + m.getDeclaringClass().getName() + "#" + m.getName());
                }
            } catch (Throwable t) {
                Log.w(TAG, "卸载 Hook 失败", t);
            }
        }

        Log.e(TAG, "安全模式已停用全部 Hook，共卸载 " + removed + " 个回调，SystemUI 已恢复原生行为");
        reportInjectedStatus(ctx);
        return removed;
    }

    /**
     * 异步上报当前 SystemUI Hook 注入状态给模块 Provider
     */
    public static void reportInjectedStatus(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        final int pid = android.os.Process.myPid();
        final int hookCount = HANDLES.size();
        final String ver = SystemUiCompat.hostVersionName(appCtx);
        final boolean isAct = active;
        io.github.qmryqmm.hyperopen.util.IpcExecutor.runAsync(() -> {
            try {
                android.os.Bundle extras = new android.os.Bundle();
                extras.putInt("pid", pid);
                extras.putBoolean("active", isAct);
                extras.putInt("hook_count", hookCount);
                extras.putString("version", ver);
                appCtx.getContentResolver().call(
                    android.net.Uri.parse("content://io.github.qmryqmm.hyperopen.provider"),
                    "safety_report_injected", null, extras
                );
            } catch (Throwable ignored) {}
        });
    }

    /**
     * 在指纹面板完全展开时后台静默唤醒模块进程（通过纯粹的 ContentProvider ping 探活，不展示任何 Activity）。
     * 消除系统 Linux cgroup v2 Freezer 挂起导致的跨进程延迟，为潜在的 Root 动作提前预热解冻。
     */
    private static void warmupModuleProcessAsync(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        io.github.qmryqmm.hyperopen.util.IpcExecutor.runAsync(() -> {
            try {
                appCtx.getContentResolver().call(
                    android.net.Uri.parse("content://io.github.qmryqmm.hyperopen.provider"),
                    "ping", null, null
                );
            } catch (Throwable ignored) {}
        });
    }

    private static Point getDisplaySize(Context context) {
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        Point size = new Point();
        if (wm != null) {
            Display display = wm.getDefaultDisplay();
            display.getRealSize(size);
        }
        return size;
    }
}
