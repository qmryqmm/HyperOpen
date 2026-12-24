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
import io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper;
import io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * SystemUI 指纹快捷面板核心 Hook 编排器：负责容器注入、展开接管、触摸处理、状态复位与安全模式卸载，
 * 并将跨版本反射、延迟调度与蓝牙解锁 Toast 拦截委托给对应辅助类。
 */
public class HyperOpenHook {
    private static final String TAG = "HyperOpen_Hook";
    private static final String CONTAINER_TAG = "hyperos_custom_hyperopen_container";

    /** 宿主 View 附加字段：本模块追加的窗口 flag，用于精确还原 */
    private static final String FIELD_ADDED_FLAGS = "hyperOpenAddedWindowFlags";
    /** 宿主 View 附加字段：attach 状态监听器 */
    private static final String FIELD_ATTACH_LISTENER = "hyperOpenAttachListener";

    /** 展开时为宿主窗口追加的 flag */
    private static final int OUR_WINDOW_FLAGS =
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_BLUR_BEHIND;

    /** 已安装的 Hook 卸载句柄集合，供安全模式触发时即时全部卸载 */
    private static final List<XC_MethodHook.Unhook> HANDLES =
        Collections.synchronizedList(new ArrayList<XC_MethodHook.Unhook>());

    /** Hook 生效标志；安全模式触发时立即置 false，确保回调快速退出 */
    private static volatile boolean active = false;

    /** 已注入容器的宿主 View（弱引用，避免泄漏 SystemUI 视图树） */
    private static final List<WeakReference<FrameLayout>> HOSTS =
        Collections.synchronizedList(new ArrayList<WeakReference<FrameLayout>>());

    /** 进程级广播接收器（配置热重载与息屏复位），全进程仅注册一次 */
    private static Context receiverContext;
    private static BroadcastReceiver configReceiver;
    private static BroadcastReceiver screenReceiver;

    /** 当前活跃主指 ID，防止多指边缘抬起导致触点跳变 */
    private static volatile int activePointerId = MotionEvent.INVALID_POINTER_ID;

    /** 收尾任务已投递主线程但尚未执行的标记 */
    private static volatile boolean sFinishPosted = false;

    static boolean isActive() {
        return active;
    }

    public static void hook(XC_LoadPackage.LoadPackageParam lpparam) {
        final ClassLoader cl = lpparam.classLoader;

        // 每次部署前清空历史句柄，避免混入上一轮失效项
        HANDLES.clear();
        SystemUiCompat.resetTransientState();
        BleUnlockToastHook.reset();
        FodIconHook.uninstall();
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        sFinishPosted = false;
        active = true;

        // 配置异步刷新完成后，仅更新未处于展示态的容器，避免手势进行中参数突变
        HyperOpenConfig.setOnConfigUpdatedListener(new HyperOpenConfig.OnConfigUpdatedListener() {
            @Override
            public void onConfigUpdated(HyperOpenConfig config) {
                if (!active) return;
                FodIconHook.onConfigUpdated(receiverContext, config);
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

            // Hook 构造函数：注入自定义容器
            record(XposedBridge.hookAllConstructors(quickOpenViewClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    if (!active) return;
                    if (param.thisObject instanceof FrameLayout) {
                        attachToHostViewIfNeeded((FrameLayout) param.thisObject, cl);
                    }
                }
            }));

            // Hook 展开方法：接管展开流程，屏蔽系统默认面板与动画
            record(XposedHelpers.findAndHookMethod(quickOpenViewClass, "startShowQuickOpenItemAnimation", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (!active) return;
                    FrameLayout view = (FrameLayout) param.thisObject;

                    // 阻止原生面板与动画执行
                    param.setResult(null);

                    // 展开路径仅读进程内缓存并异步节流刷新，不在手势线程同步跨进程调用
                    HyperOpenConfig latestConfig = HyperOpenConfig.getCached();
                    HyperOpenConfig.refreshAsyncThrottled(view.getContext());

                    // 获取或创建 CustomHyperOpenContainer
                    CustomHyperOpenContainer container = (CustomHyperOpenContainer)
                        XposedHelpers.getAdditionalInstanceField(view, "customContainer");

                    // 已展示且未在退场时不重复初始化；若退场中被再次按住，则放行重开
                    if (container != null && container.getVisibility() == View.VISIBLE && !container.isDismissing()) {
                        return;
                    }

                    // 独立渲染全屏模糊与全屏压暗并分别容错，避免模糊签名异常连带影响压暗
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

                    // 追加触摸穿透与模糊窗口 flag；未 attach 时置 mPendingUpdateLp 由宿主统一提交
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

                    // 移除原生加载视图，防止加载圆环残留或旧版 dismiss 走 150ms 渐隐阻塞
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

                    // 展开前注入全屏模糊半径与最新配置，确保组件模糊按平方和正确叠加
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

                    // 面板展开时在后台轻量探活模块进程，提前解冻以加速后续 Root 快捷方式响应
                    warmupModuleProcessAsync(view.getContext());
                }
            }));

            // Hook dismiss：跨版本适配 dismiss(int) 与无参 dismiss()，退场时复位宿主状态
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

        // 安装息屏/亮屏自定义指纹图标 Hook
        try {
            FodIconHook.hook(cl);
        } catch (Throwable t) {
            Log.e(TAG, "Hook 自定义指纹图标异常", t);
        }

        // Hook 指纹图标触摸监听，拦截手势并驱动鱼眼交互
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

                        // 记录主指 ID；ACTION_DOWN 时不拦截，若旧退场未完成则先强制收尾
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

                        // 退场期间放行 ACTION_DOWN，吞掉后续移动与抬起事件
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
                            // 合并高频采样：每帧最多在主线程执行一次鱼眼计算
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

        // 安装延迟重调度、停留锁屏放行与跳过系统进入动画 Hook
        UnlockStayScreenHook.install(cl);

        // 安装蓝牙解锁 Toast 拦截 Hook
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
                // dismissCompat 会清零宿主 mFingerID，因此必须在退场/清零前预先快照指纹与停留解锁来源
                final int authFingerId = isUp ? SystemUiCompat.readAuthFingerId(quickOpenView) : 0;
                final int stayUnlockSource = isUp
                        ? SystemUiCompat.consumeStayScreenUnlockSource(quickOpenView)
                        : AppLockLinkageHelper.AUTH_SOURCE_NONE;
                if (!isUp) {
                    SystemUiCompat.clearStayScreenUnlockSource(quickOpenView);
                }

                // 对齐原生 Lambda4：通知 MiuiGxzwIconView 手指已抬起，确保传感器/动画状态完整收尾
                try {
                    XposedHelpers.callMethod(iconView, "onTouchUp", true);
                } catch (Throwable ignored) {}

                container.startDismiss(isUp, authFingerId, stayUnlockSource, new Runnable() {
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

    /** 向 MiuiGxzwQuickOpenView 幂等注入自定义容器，供构造 Hook 与回溯绑定共用。 */
    private static void attachToHostViewIfNeeded(FrameLayout view, ClassLoader cl) {
        if (!active || view == null || cl == null) return;
        if (getContainer(view) != null || view.findViewWithTag(CONTAINER_TAG) != null) {
            rememberHost(view);
            return;
        }
        Context context = view.getContext();
        // 仅读本地缓存，最新配置由后台异步拉取后更新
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

        // 窗口移除时立即复位，防止容器或追加 flag 残留
        armDetachReset(view);

        // 注册配置实时更新与息屏复位广播监听（进程级，只注册一次）
        ensureProcessReceivers(context);

        // 后台异步预取最新配置
        HyperOpenConfig.refreshAsync(context);

        Log.i(TAG, "已成功向 MiuiGxzwQuickOpenView 注入 CustomHyperOpenContainer！");
    }

    /** Hook 安装后通过反射链回溯绑定已创建的 MiuiGxzwQuickOpenView 单例。 */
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

    // 状态复位：dismiss / 息屏 / 窗口移除统一入口

    private static CustomHyperOpenContainer getContainer(FrameLayout host) {
        Object o = XposedHelpers.getAdditionalInstanceField(host, "customContainer");
        return o instanceof CustomHyperOpenContainer ? (CustomHyperOpenContainer) o : null;
    }

    /** 将宿主视图恢复为未展开状态（隐藏容器、清零模糊并还原窗口 flag，需在主线程调用）。 */
    private static void resetHostState(FrameLayout view, String why) {
        if (view == null) return;
        SystemUiCompat.clearStayScreenUnlockSource(view);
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

        // 仅当宿主仍附着窗口时清零全屏模糊，避免与原生 removeQuickView() 重复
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

    /** 还原展开时追加的窗口 flag；仅在窗口可见时调用 updateViewLayout，避免多余窗口事务。 */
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
        Context clearCtx = receiverContext;
        for (FrameLayout host : snapshotHosts()) {
            try {
                if (clearCtx == null && host != null) {
                    clearCtx = host.getContext();
                }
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
        AppLockLinkageHelper.clearPendingAuthAsync(clearCtx);
    }

    /** 注册进程级配置变更与息屏广播（仅触发后台刷新或宿主复位）。 */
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
                if (io.github.qmryqmm.hyperopen.util.SystemShortcutBridge.ACTION_SHORTCUT_CMD.equals(act)) {
                    SystemShortcutHostHandler.handleBroadcast(c, intent);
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
            f.addAction(io.github.qmryqmm.hyperopen.util.SystemShortcutBridge.ACTION_SHORTCUT_CMD);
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

    // Hook 卸载：安全模式运行期即时停用

    /** 登记已安装的单个或集合 Hook 句柄，供运行期统一卸载。 */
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
     * 安全模式运行期停用入口：置 active=false、摘除已注入容器与监听，并逐个卸载已登记的 Hook。
     *
     * @return 实际卸载成功的 Hook 数量
     */
    public static int uninstall() {
        // 1. 先置标志位再卸载，防止清理期间仍有回调进入
        boolean wasActive = active;
        active = false;
        SystemUiCompat.resetTransientState();
        BleUnlockToastHook.reset();
        FodIconHook.uninstall();
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        sFinishPosted = false;

        if (!wasActive && HANDLES.isEmpty()) {
            return 0;
        }
        Log.e(TAG, "!!! 安全模式触发：正在即时停用全部 Hook !!!");

        HyperOpenConfig.setOnConfigUpdatedListener(null);
        final Context ctx = receiverContext;
        AppLockLinkageHelper.clearPendingAuthAsync(ctx);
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

    /** 在指纹面板展开时静默探活模块进程，消除进程冻结导致的跨进程延迟。 */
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
