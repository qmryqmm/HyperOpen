package io.github.qmryqmm.hyperopen.hook;

import android.content.Context;
import android.graphics.Point;
import android.graphics.RectF;
import android.util.Log;
import android.util.SparseBooleanArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;

import de.robv.android.xposed.XposedHelpers;

/**
 * 跨版本 SystemUI 反射桥接与状态探测层：
 * 统一封装 20240808.0 / 20250121.0 / 17.03.260226.r（及 20230316.0 兜底）的
 * 类结构、字段名、签名探测、缓存与人脸/蓝牙/可信设备停留锁屏判定。
 */
final class SystemUiCompat {
    private static final String TAG = "HyperOpen_Hook";

    /** 缓存 MiuiGxzwUtils Class 引用，避免每次展开反射查找 */
    private static volatile Class<?> cachedGxzwUtilsClass;

    /**
     * 缓存 BlurUtils#applyBlur 的跨版本兼容解析结果。
     * 该方法签名随系统界面版本变化（2 参/3 参），见 {@link #applyBlurCompat}。
     */
    private static volatile Method cachedApplyBlurMethod;

    /** dismiss 签名解析缓存（跨版本：dismiss(I)V / dismiss()V），见 {@link #dismissCompat}。 */
    private static volatile Method cachedDismissMethod;

    /** BlurUtils 实例缓存（跨版本取链解析成功后写入），见 {@link #resolveBlurUtils}。 */
    private static volatile Object cachedBlurUtilsInstance;

    /** 缓存宿主 SystemUI 的 versionName，仅用于跨版本兼容诊断日志 */
    private static volatile String cachedHostVersionName;

    /**
     * KeyguardViewMediator#handleKeyguardDone() 同步执行期间的瞬态快照标记。
     * handleKeyguardDone() 会先调用 unregisterUnlockListener() 将 mBleUnlockState 清成 FAILED，
     * 再同步调用 handleHide() -> onKeyguardHide() -> dismissGxzwView()，
     * 用 ThreadLocal 跨越该同步窗口，afterHookedMethod 中精确还原/移除。
     */
    private static final ThreadLocal<Boolean> BLE_OR_TRUST_UNLOCKING_IN_DONE = new ThreadLocal<>();

    /** KeyguardViewMediator#handleKeyguardDone() Hook 是否已安装成功 */
    private static volatile boolean handleKeyguardDoneHooked = false;

    private SystemUiCompat() {}

    static void resetTransientState() {
        handleKeyguardDoneHooked = false;
        BLE_OR_TRUST_UNLOCKING_IN_DONE.remove();
    }

    static void resetMethodCachesForTest() {
        cachedApplyBlurMethod = null;
        cachedDismissMethod = null;
        cachedBlurUtilsInstance = null;
    }

    static Boolean getBleOrTrustUnlockingInDone() {
        return BLE_OR_TRUST_UNLOCKING_IN_DONE.get();
    }

    static void setBleOrTrustUnlockingInDone(Boolean value) {
        BLE_OR_TRUST_UNLOCKING_IN_DONE.set(value);
    }

    static void restoreBleOrTrustUnlockingInDone(Object prev) {
        if (prev instanceof Boolean) {
            BLE_OR_TRUST_UNLOCKING_IN_DONE.set((Boolean) prev);
        } else {
            BLE_OR_TRUST_UNLOCKING_IN_DONE.remove();
        }
    }

    static void setHandleKeyguardDoneHooked(boolean hooked) {
        handleKeyguardDoneHooked = hooked;
    }

    /**
     * 获取 FOD 精准指纹中心坐标：
     * 优先直接读取宿主在 initQuickViewParams 中已算好的 mFingerRect，
     * 避免每次展开调用 caculateGxzwIconSize；失败时按物理屏幕尺寸兜底。
     */
    static float[] resolveFodCenter(FrameLayout view, ClassLoader cl, Point fallbackDisplaySize) {
        float fodX = -1f;
        float fodY = -1f;
        try {
            Object fingerRectObj = XposedHelpers.getObjectField(view, "mFingerRect");
            if (fingerRectObj instanceof RectF) {
                RectF rect = (RectF) fingerRectObj;
                if (rect.width() > 0 && rect.height() > 0) {
                    fodX = rect.centerX();
                    fodY = rect.centerY();
                }
            }
        } catch (Throwable ignored) {}

        if (fodX <= 0f || fodY <= 0f) {
            try {
                Class<?> utilsClass = cachedGxzwUtilsClass;
                if (utilsClass == null) {
                    utilsClass = XposedHelpers.findClass(
                        "com.miui.keyguard.biometrics.fod.MiuiGxzwUtils", cl
                    );
                    cachedGxzwUtilsClass = utilsClass;
                }
                int iconX = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_X");
                int iconY = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_Y");
                int iconW = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_WIDTH");
                int iconH = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_HEIGHT");
                if (iconW <= 0 || iconH <= 0) {
                    XposedHelpers.callStaticMethod(utilsClass, "caculateGxzwIconSize", view.getContext());
                    iconX = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_X");
                    iconY = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_Y");
                    iconW = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_WIDTH");
                    iconH = XposedHelpers.getStaticIntField(utilsClass, "GXZW_ICON_HEIGHT");
                }
                fodX = iconX + iconW / 2.0f;
                fodY = iconY + iconH / 2.0f;
            } catch (Throwable t) {
                fodX = fallbackDisplaySize.x / 2.0f;
                fodY = fallbackDisplaySize.y * 0.795f;
            }
        }
        return new float[]{fodX, fodY};
    }

    /**
     * 判断当前是否处于「人脸 / 蓝牙 / Android 可信设备解锁成功停留在锁屏，且用户正按住指纹图标」的状态。
     * 必须同时满足 mTouchDown && isCatchDownEvent 才放行，确保：
     * 1. 短按轻触（< 等待时间即松手）：onTouchUp 已置 mTouchDown=false，原生直接进桌面；
     * 2. 持续长按（手指不松开）：dismissGxzwView 判定为有效解锁，顺利触发 postDelayed(mShowRunnable) 展开快捷面板；
     * 3. dismissGxzwView() 末尾置 isCatchDownEvent=false / onTouchUp(false) 后再次查询 isUnlockByGxzw() 时恢复 false，
     *    确保 MiuiGxzwOverlayView 正常 restoreScreenEffect() 并销毁，不残留屏幕高亮/覆盖层。
     */
    static boolean isStayScreenUnlockPressing(Object gxzwManager, HyperOpenConfig cfg) {
        if (gxzwManager == null || cfg == null || (!cfg.faceUnlockQuickOpen && !cfg.bleUnlockQuickOpen)) {
            return false;
        }
        try {
            Object iconView = XposedHelpers.getObjectField(gxzwManager, "mMiuiGxzwIconView");
            if (iconView == null) return false;
            boolean touchDown = XposedHelpers.getBooleanField(iconView, "mTouchDown");
            boolean catchDown = XposedHelpers.getBooleanField(iconView, "isCatchDownEvent");
            if (!touchDown || !catchDown) return false;

            ClassLoader cl = gxzwManager.getClass().getClassLoader();
            if (cfg.faceUnlockQuickOpen && isFaceStayScreenActive(cl)) {
                return true;
            }
            if (cfg.bleUnlockQuickOpen && isBleOrTrustStayScreenActive(gxzwManager, cl)) {
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "检查人脸/蓝牙解锁按下状态异常", t);
        }
        return false;
    }

    static boolean isStayScreenUnlockPressingGlobal(ClassLoader cl, HyperOpenConfig cfg) {
        try {
            Class<?> factoryClass = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiFingerPrintFactory", cl
            );
            Object mgr = XposedHelpers.callStaticMethod(factoryClass, "getFingerPrintManager");
            return isStayScreenUnlockPressing(mgr, cfg);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 跨版本判断是否处于「人脸识别成功停留在锁屏」状态（与蓝牙/密码解耦）：
     *   - 17.03 / 20250121：InterfacesImplManager.getImpl(IMiuiFaceUnlockManager)
     *   - 20240808：com.miui.systemui.MiuiDependency.get(MiuiFaceUnlockManager)
     */
    static boolean isFaceStayScreenActive(ClassLoader cl) {
        Object faceMgr = getImplIfExists(
            cl,
            "com.miui.systemui.interfacesmanager.InterfacesImplManager",
            "com.miui.interfaces.keyguard.IMiuiFaceUnlockManager"
        );
        if (faceMgr == null) {
            faceMgr = getMiuiDependencyIfExists(cl, "com.miui.keyguard.biometrics.faceunlock.MiuiFaceUnlockManager");
        }
        if (faceMgr == null) {
            faceMgr = getImplIfExists(
                cl,
                "com.miui.systemui.interfacesmanager.InterfacesImplManager",
                "com.miui.keyguard.biometrics.faceunlock.MiuiFaceUnlockManager"
            );
        }
        return callBooleanIfNonNull(faceMgr, "isFaceUnlockSuccessAndStayScreen");
    }

    /**
     * 跨版本判断是否处于「小米蓝牙设备解锁 / Android 可信设备解锁停留在锁屏」状态。
     */
    static boolean isBleOrTrustStayScreenActive(Object gxzwManager, ClassLoader cl) {
        if (Boolean.TRUE.equals(BLE_OR_TRUST_UNLOCKING_IN_DONE.get())) {
            return true;
        }
        Object injector = resolveInjectorFromGxzw(gxzwManager, cl);
        if (isBleUnlockStateSucceed(injector)) {
            return true;
        }
        Object um = resolveUpdateMonitorFromGxzw(gxzwManager, cl);
        if (isUserHasTrust(um, cl)) {
            return true;
        }
        // 仅当 handleKeyguardDone() Hook 未能成功安装时，才降级使用 userBleAuthenticated 兜底
        return !handleKeyguardDoneHooked && isUserBleAuthenticated(injector, um, cl);
    }

    static boolean isBleOrTrustActiveFromMediator(Object mediator, ClassLoader cl) {
        if (mediator == null) return false;
        try {
            Object um = tryGetField(mediator, "mUpdateMonitor");
            if (um == null) return false;
            Object injector = tryResolveLazy(tryGetField(um, "keyguardUpdateMonitorInjectorLazy"));
            if (injector == null) {
                injector = tryGetField(um, "mUpdateMonitorInjector");
            }
            return isBleUnlockStateSucceed(injector) || isUserHasTrust(um, cl);
        } catch (Throwable t) {
            Log.w(TAG, "检查 KeyguardViewMediator 蓝牙/可信解锁状态异常", t);
            return false;
        }
    }

    static int getCurrentUserIdCompat(ClassLoader cl) {
        try {
            Class<?> userUtilsClass = XposedHelpers.findClassIfExists("com.miui.systemui.utils.UserUtils", cl);
            if (userUtilsClass != null) {
                Object uid = XposedHelpers.callStaticMethod(userUtilsClass, "getCurrentUserId");
                if (uid instanceof Integer) {
                    return (Integer) uid;
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    static boolean isBleUnlockStateSucceed(Object injector) {
        if (injector == null) return false;
        Object state = tryGetField(injector, "mBleUnlockState");
        return state instanceof Enum && "SUCCEED".equals(((Enum<?>) state).name());
    }

    static boolean isUserHasTrust(Object updateMonitor, ClassLoader cl) {
        if (updateMonitor == null) return false;
        try {
            return Boolean.TRUE.equals(
                XposedHelpers.callMethod(updateMonitor, "getUserHasTrust", getCurrentUserIdCompat(cl))
            );
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isInEnterEditorMode(ClassLoader cl) {
        // 17.03: InterfacesImplManager.getImpl(KeyguardEditorHelper)
        Object editor = getImplIfExists(
            cl,
            "com.miui.systemui.interfacesmanager.InterfacesImplManager",
            "com.android.keyguard.editor.KeyguardEditorHelper"
        );
        // 20250121: InterfacesImplManager.getImpl(IKeyguardEditor)
        if (editor == null) {
            editor = getImplIfExists(
                cl,
                "com.miui.systemui.interfacesmanager.InterfacesImplManager",
                "com.miui.interfaces.keyguard.IKeyguardEditor"
            );
        }
        // 20240808: InterfacesImplManager.sClassContainer.get(KeyguardStub$registerKeyguardEditor$1)
        if (editor == null) {
            editor = getStubContainerImplIfExists(cl, "miui.stub.keyguard.KeyguardStub$registerKeyguardEditor$1");
        }
        return callBooleanIfNonNull(editor, "isInEnterEditorMode");
    }

    static Object resolveInjectorFromGxzw(Object gxzwManager, ClassLoader cl) {
        if (gxzwManager == null) return null;
        Object holder = tryGetField(gxzwManager, "mKeyguardUpdateMonitorInjector");
        if (holder != null) {
            if ("com.android.keyguard.injector.KeyguardUpdateMonitorInjector".equals(holder.getClass().getName())) {
                return holder;
            }
            // 17.03 / 20250121: MiuiKeyguardUpdateMonitorInjectorStub -> mKeyguardUpdateMonitorInjector(Lazy).get()
            Object injector = tryResolveLazy(tryGetField(holder, "mKeyguardUpdateMonitorInjector"));
            if (injector != null) return injector;

            // 20240808: KeyguardStub$registerKeyguardUpdateMonitorInjector$1 -> $miuiModuleProvider -> mKeyguardUpdateMonitorInjector(Lazy).get()
            Object miuiProvider = tryGetField(holder, "$miuiModuleProvider");
            if (miuiProvider != null) {
                injector = tryResolveLazy(tryGetField(miuiProvider, "mKeyguardUpdateMonitorInjector"));
                if (injector != null) return injector;
            }
        }
        Object stub = getImplIfExists(
            cl,
            "com.miui.systemui.interfacesmanager.InterfacesImplManager",
            "com.android.keyguard.stub.MiuiKeyguardUpdateMonitorInjectorStub"
        );
        return stub != null ? tryResolveLazy(tryGetField(stub, "mKeyguardUpdateMonitorInjector")) : null;
    }

    static Object resolveUpdateMonitorFromGxzw(Object gxzwManager, ClassLoader cl) {
        if (gxzwManager == null) return null;
        Object holder = tryGetField(gxzwManager, "mKeyguardUpdateMonitor");
        if (holder != null) {
            // 17.03 / 20250121: MiuiKeyguardUpdateMonitorStub -> keyguardUpdateMonitor(Lazy).get()
            Object um = tryResolveLazy(tryGetField(holder, "keyguardUpdateMonitor"));
            if (um != null) return um;

            // 20240808: KeyguardStub$registerKeyguardUpdateMonitor$1 -> $sysUIProvider -> mKeyguardUpdateMonitor(Lazy).get()
            Object sysProvider = tryGetField(holder, "$sysUIProvider");
            if (sysProvider != null) {
                um = tryResolveLazy(tryGetField(sysProvider, "mKeyguardUpdateMonitor"));
                if (um != null) return um;
            }
        }
        Object injector = resolveInjectorFromGxzw(gxzwManager, cl);
        return injector != null ? tryResolveLazy(tryGetField(injector, "keyguardUpdateMonitor")) : null;
    }

    static Object resolveUpdateMonitorFromWhenUnlockedThis(Object target) {
        if (target == null) return null;
        // 17.03 / 20250121: target is KeyguardUpdateMonitorInjector
        Object um = tryResolveLazy(tryGetField(target, "keyguardUpdateMonitor"));
        if (um != null) return um;
        // 20240808: target is KeyguardStub$registerKeyguardUpdateMonitorInjector$1
        Object miuiProvider = tryGetField(target, "$miuiModuleProvider");
        if (miuiProvider != null) {
            Object injector = tryResolveLazy(tryGetField(miuiProvider, "mKeyguardUpdateMonitorInjector"));
            if (injector != null) {
                return tryResolveLazy(tryGetField(injector, "keyguardUpdateMonitor"));
            }
        }
        return null;
    }

    static boolean isUserBleAuthenticated(Object injector, Object updateMonitor, ClassLoader cl) {
        int uid = getCurrentUserIdCompat(cl);
        if (injector != null) {
            Object arr = tryGetField(injector, "userBleAuthenticated");
            if (arr instanceof SparseBooleanArray && ((SparseBooleanArray) arr).get(uid)) {
                return true;
            }
        }
        if (updateMonitor != null) {
            Object arr = tryGetField(updateMonitor, "mUserBleAuthenticated");
            if (arr instanceof SparseBooleanArray && ((SparseBooleanArray) arr).get(uid)) {
                return true;
            }
            try {
                if (Boolean.TRUE.equals(XposedHelpers.callMethod(updateMonitor, "getUserUnlockedWithBle", uid))) {
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /**
     * 从 MiuiGxzwQuickOpenView$1$$ExternalSyntheticLambda0 实例跨版本解析宿主 MiuiGxzwQuickOpenView：
     * 17.03.260226.r / 20250121.0 / 20240808.0 均为 lambda.f$0 (MiuiGxzwQuickOpenView$1) -> this$0 (MiuiGxzwQuickOpenView)。
     */
    static Object resolveQuickOpenViewFromLoadingLambda(Object lambda) {
        if (lambda == null) return null;
        try {
            Object runnable1 = tryGetField(lambda, "f$0");
            if (runnable1 == null) {
                for (Field f : lambda.getClass().getDeclaredFields()) {
                    f.setAccessible(true);
                    Object v = f.get(lambda);
                    if (v != null) {
                        runnable1 = v;
                        break;
                    }
                }
            }
            if (runnable1 instanceof FrameLayout) {
                return runnable1;
            }
            if (runnable1 != null) {
                Object qov = tryGetField(runnable1, "this$0");
                if (qov instanceof FrameLayout) return qov;
                for (Field f : runnable1.getClass().getDeclaredFields()) {
                    f.setAccessible(true);
                    Object v = f.get(runnable1);
                    if (v instanceof FrameLayout) return v;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "解析 LoadingLambda 宿主失败", t);
        }
        return null;
    }

    /**
     * 跳过系统 600ms 圆环加载动画 (MiuiGxzwQuickLoadingView / mLoadingAnimator)，
     * 清理加载态并直接触发 startShowQuickOpenItemAnimation()。
     */
    static boolean skipLoadingAnimAndExpand(Object quickOpenView) {
        if (!(quickOpenView instanceof ViewGroup)) return false;
        try {
            ViewGroup vg = (ViewGroup) quickOpenView;
            try {
                Object loadingView = XposedHelpers.getObjectField(quickOpenView, "mQuickLoadingView");
                if (loadingView instanceof View) {
                    vg.removeView((View) loadingView);
                    XposedHelpers.setObjectField(quickOpenView, "mQuickLoadingView", null);
                }
            } catch (Throwable ignored) {}

            try {
                Object loadingAnim = XposedHelpers.getObjectField(quickOpenView, "mLoadingAnimator");
                if (loadingAnim instanceof android.animation.Animator) {
                    ((android.animation.Animator) loadingAnim).cancel();
                    XposedHelpers.setObjectField(quickOpenView, "mLoadingAnimator", null);
                }
            } catch (Throwable ignored) {}

            try {
                XposedHelpers.setBooleanField(quickOpenView, "mLoading", false);
            } catch (Throwable ignored) {}

            boolean showed = true;
            try {
                showed = XposedHelpers.getBooleanField(quickOpenView, "mShowed");
            } catch (Throwable ignored) {}

            if (showed) {
                XposedHelpers.callMethod(quickOpenView, "startShowQuickOpenItemAnimation");
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "跳过系统进入快捷方式加载动画失败", t);
            return false;
        }
    }

    static Object getImplIfExists(ClassLoader cl, String managerClassName, String keyClassName) {
        try {
            Class<?> mgrClass = XposedHelpers.findClassIfExists(managerClassName, cl);
            Class<?> keyClass = XposedHelpers.findClassIfExists(keyClassName, cl);
            if (mgrClass != null && keyClass != null) {
                return XposedHelpers.callStaticMethod(mgrClass, "getImpl", keyClass);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static Object getMiuiDependencyIfExists(ClassLoader cl, String keyClassName) {
        try {
            Class<?> depClass = XposedHelpers.findClassIfExists("com.miui.systemui.MiuiDependency", cl);
            Class<?> keyClass = XposedHelpers.findClassIfExists(keyClassName, cl);
            if (depClass != null && keyClass != null) {
                return XposedHelpers.callStaticMethod(depClass, "get", keyClass);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static Object getStubContainerImplIfExists(ClassLoader cl, String keyClassName) {
        try {
            Class<?> mgrClass = XposedHelpers.findClassIfExists(
                "com.miui.systemui.interfacesmanager.InterfacesImplManager", cl
            );
            Class<?> keyClass = XposedHelpers.findClassIfExists(keyClassName, cl);
            if (mgrClass != null && keyClass != null) {
                Object map = XposedHelpers.getStaticObjectField(mgrClass, "sClassContainer");
                if (map instanceof Map) {
                    return ((Map<?, ?>) map).get(keyClass);
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static boolean callBooleanIfNonNull(Object target, String methodName) {
        if (target == null) return false;
        try {
            return Boolean.TRUE.equals(XposedHelpers.callMethod(target, methodName));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static Object tryResolveLazy(Object lazy) {
        if (lazy == null) return null;
        try {
            return XposedHelpers.callMethod(lazy, "get");
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ──────────────────────────────────────────────────────────────
    // 跨版本兼容层：BlurUtils#applyBlur 签名适配
    // ──────────────────────────────────────────────────────────────

    /**
     * 跨版本兼容调用 {@code BlurUtils#applyBlur}。
     *
     * 该方法签名随系统界面版本变化（三份系统界面 APK 反编译核对）：
     * <ul>
     *   <li>17.03.x（17.03.260226.r 等新版）：{@code applyBlur(ViewRootImpl, int)} —— 2 参；</li>
     *   <li>20250121.x 及更早旧版：{@code applyBlur(ViewRootImpl, int, boolean)} —— 3 参，
     *       第 3 参直通 {@code SyncRtSurfaceTransactionApplier$SurfaceParams$Builder#withOpaque(Z)}，
     *       旧版原生调用惯例恒传 false。</li>
     * </ul>
     *
     * 按「方法名 + 参数个数」探测并缓存解析结果，不依赖版本号硬编码判断，对未来新版本同样健壮；
     * 旧版 3 参签名自动补 {@code withOpaque(false)}，与原生行为严格对齐。
     * 解析/调用失败向上抛，由各调用点既有的 try/catch 记录，不改变原有容错语义。
     */
    static void applyBlurCompat(Object blurUtils, Object vri, int radius) throws Throwable {
        Method m = cachedApplyBlurMethod;
        if (m == null) {
            m = resolveApplyBlur(blurUtils.getClass());
            cachedApplyBlurMethod = m;
        }
        try {
            if (m.getParameterTypes().length == 3) {
                // 旧版签名：第 3 参 withOpaque 恒传 false，对齐原生调用惯例
                m.invoke(blurUtils, vri, radius, Boolean.FALSE);
            } else {
                m.invoke(blurUtils, vri, radius);
            }
        } catch (InvocationTargetException e) {
            // 还原目标方法自身抛出的异常，保持与旧实现 callMethod 一致的异常语义
            throw e.getCause() != null ? e.getCause() : e;
        }
    }

    /** 解析 BlurUtils#applyBlur：优先新版 2 参签名，其次旧版 3 参签名；均不存在则抛 NoSuchMethodException。 */
    static Method resolveApplyBlur(Class<?> blurUtilsClass) throws NoSuchMethodException {
        Method twoArg = null;
        Method threeArg = null;
        for (Method m : blurUtilsClass.getMethods()) {
            if (!"applyBlur".equals(m.getName())) continue;
            Class<?>[] params = m.getParameterTypes();
            if (params.length == 2) twoArg = m;
            else if (params.length == 3) threeArg = m;
        }
        Method resolved = twoArg != null ? twoArg : threeArg;
        if (resolved == null) {
            throw new NoSuchMethodException("BlurUtils#applyBlur(ViewRootImpl,int[,boolean]) 不存在");
        }
        resolved.setAccessible(true);
        Log.i(TAG, "applyBlur 兼容签名已解析: " + resolved
            + (resolved.getParameterTypes().length == 3 ? "（旧版 3 参，自动补 withOpaque=false）" : "（新版 2 参）"));
        return resolved;
    }

    /** 宿主 SystemUI 的 versionName（仅用于跨版本兼容诊断日志；取不到时返回 unknown）。 */
    static String hostVersionName(Context context) {
        String v = cachedHostVersionName;
        if (v != null) return v;
        try {
            v = context.getPackageManager().getPackageInfo("com.android.systemui", 0).versionName;
        } catch (Throwable ignored) {
            v = "unknown";
        }
        cachedHostVersionName = v;
        return v;
    }

    // ──────────────────────────────────────────────────────────────
    // 跨版本兼容层：dismiss 双签名 + BlurUtils 取链（20240808.0 / 20230316.0 适配）
    // ──────────────────────────────────────────────────────────────

    /**
     * 调用宿主 dismiss：新版 {@code dismiss(I)V} 优先，无参 {@code dismiss()}V 降级。
     * 20240808.0 / 20230316.0 只有无参版本；带参调用会抛 NoSuchMethodError，此处捕获后重试无参。
     * 解析结果缓存到 {@link #cachedDismissMethod}，失败不缓存，交由调用点容错。
     */
    static void dismissCompat(Object host) throws Throwable {
        Method m = cachedDismissMethod;
        if (m == null) {
            m = resolveDismiss(host.getClass());
            cachedDismissMethod = m;
        }
        try {
            if (m.getParameterTypes().length == 1) {
                // 传 1 立即移除宿主窗口，避免 150ms 透明窗口残留阻塞后续点击
                m.invoke(host, 1);
            } else {
                m.invoke(host);
            }
        } catch (InvocationTargetException e) {
            throw e.getCause() != null ? e.getCause() : e;
        }
    }

    /** 解析 dismiss：优先 dismiss(I)V，其次 dismiss()V；均不存在则抛 NoSuchMethodException。 */
    static Method resolveDismiss(Class<?> hostClass) throws NoSuchMethodException {
        Method withInt = null;
        Method noArg = null;
        for (Method m : hostClass.getMethods()) {
            if (!"dismiss".equals(m.getName())) continue;
            Class<?>[] params = m.getParameterTypes();
            if (params.length == 1 && params[0] == int.class) withInt = m;
            else if (params.length == 0) noArg = m;
        }
        Method resolved = withInt != null ? withInt : noArg;
        if (resolved == null) {
            throw new NoSuchMethodException("MiuiGxzwQuickOpenView#dismiss(I)V / dismiss()V 不存在");
        }
        resolved.setAccessible(true);
        Log.i(TAG, "dismiss 兼容签名已解析: " + resolved);
        return resolved;
    }

    /**
     * 跨版本解析宿主的 BlurUtils 实例。三代取链殊途同归，终点都是
     * {@code com.android.systemui.statusbar.BlurUtils} 单例：
     * <ul>
     *   <li>HyperOS 族（17.03.x / 20250121.x / 20250121.0.8）：
     *       {@code mBlurUtils(BlurUtilsDelegate) → blurUtils(BlurUtils)} 直达；</li>
     *   <li>20240808.0：{@code mBlurUtils(CommonStub$registerBlur$1) → $sysUIProvider(SysUIProvider)}
     *       → {@code mBlurUtils(dagger.Lazy) → get()}；</li>
     *   <li>20230316.0：{@code mBlurUtils(MiuiStub$6) → this$0(MiuiStub) → mSysUIProvider(SysUIProvider)}
     *       → {@code mBlurUtils(dagger.Lazy) → get()}。</li>
     * </ul>
     * SysUIProvider 字段名两代不同（$sysUIProvider / mSysUIProvider），按字段类型
     * {@code miui.stub.MiuiStub$SysUIProvider} 查找而非按名字；直查失败再走 this$0 一跳。
     * 解析成功的实例缓存；失败返回 null（BlurUtils 为进程单例，缓存安全）。
     */
    static Object resolveBlurUtils(Object view) {
        Object cached = cachedBlurUtilsInstance;
        if (cached != null) return cached;
        try {
            Object holder = XposedHelpers.getObjectField(view, "mBlurUtils");
            if (holder == null) return null;

            // 1) HyperOS 直达：holder.blurUtils
            Object direct = tryGetField(holder, "blurUtils");
            if (direct != null) {
                cachedBlurUtilsInstance = direct;
                Log.i(TAG, "BlurUtils 取链已解析(HyperOS 直达): " + direct.getClass().getName());
                return direct;
            }

            // 2) MIUI stub 链：holder[.this$0] → SysUIProvider → mBlurUtils(Lazy).get()
            Object result = tryResolveViaSysUIProvider(holder);
            if (result == null) {
                Object outer = tryGetField(holder, "this$0");
                if (outer != null) result = tryResolveViaSysUIProvider(outer);
            }
            if (result != null) {
                cachedBlurUtilsInstance = result;
                Log.i(TAG, "BlurUtils 取链已解析(MIUI stub 链): " + result.getClass().getName());
            }
            return result;
        } catch (Throwable t) {
            Log.w(TAG, "解析 BlurUtils 取链失败", t);
            return null;
        }
    }

    /** 在给定对象上按类型找 MiuiStub$SysUIProvider 字段，再取 mBlurUtils(Lazy).get()。 */
    private static Object tryResolveViaSysUIProvider(Object holder) {
        try {
            for (Field f : holder.getClass().getDeclaredFields()) {
                if (!"miui.stub.MiuiStub$SysUIProvider".equals(f.getType().getName())) continue;
                f.setAccessible(true);
                Object provider = f.get(holder);
                if (provider == null) return null;
                Object lazy = tryGetField(provider, "mBlurUtils");
                if (lazy == null) return null;
                return XposedHelpers.callMethod(lazy, "get");
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static Object tryGetField(Object obj, String name) {
        try {
            return XposedHelpers.getObjectField(obj, name);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
