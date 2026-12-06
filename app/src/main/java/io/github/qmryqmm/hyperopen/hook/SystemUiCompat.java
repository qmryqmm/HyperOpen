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
import java.util.WeakHashMap;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper;

import de.robv.android.xposed.XposedHelpers;

/**
 * 跨版本 SystemUI 反射桥接与状态探测层：
 * 兼容新旧版本在类路径、字段名、方法签名与人脸/蓝牙/可信设备停留锁屏判定上的差异。
 */
final class SystemUiCompat {
    private static final String TAG = "HyperOpen_Hook";

    /** 缓存 MiuiGxzwUtils 类引用，避免重复反射查找 */
    private static volatile Class<?> cachedGxzwUtilsClass;

    /** 缓存 BlurUtils#applyBlur 兼容签名（新旧版本存在 2 参与 3 参差异），见 {@link #applyBlurCompat} */
    private static volatile Method cachedApplyBlurMethod;

    /** 缓存 dismiss 兼容签名（新版 dismiss(int) 与旧版无参 dismiss()），见 {@link #dismissCompat} */
    private static volatile Method cachedDismissMethod;

    /** 缓存 BlurUtils 单例（兼容 HyperOS 直达与旧版 MIUI stub 取链），见 {@link #resolveBlurUtils} */
    private static volatile Object cachedBlurUtilsInstance;

    /** 缓存宿主 SystemUI 版本号，仅用于兼容诊断日志 */
    private static volatile String cachedHostVersionName;

    /**
     * handleKeyguardDone() 同步执行期间的瞬态状态快照：
     * 该方法会先清空 mBleUnlockState 再触发隐藏与 dismissGxzwView()，用 ThreadLocal 跨越此同步窗口。
     */
    private static final ThreadLocal<Boolean> BLE_OR_TRUST_UNLOCKING_IN_DONE = new ThreadLocal<>();

    /** KeyguardViewMediator#handleKeyguardDone() Hook 是否已安装成功 */
    private static volatile boolean handleKeyguardDoneHooked = false;

    /** 按 QuickOpenView 实例记录本次人脸/蓝牙/可信设备停留锁屏解锁来源，松手时一次性消费并清零 */
    private static final WeakHashMap<Object, Integer> STAY_SCREEN_UNLOCK_SOURCES = new WeakHashMap<>();

    private SystemUiCompat() {}

    static void resetTransientState() {
        handleKeyguardDoneHooked = false;
        BLE_OR_TRUST_UNLOCKING_IN_DONE.remove();
        synchronized (STAY_SCREEN_UNLOCK_SOURCES) {
            STAY_SCREEN_UNLOCK_SOURCES.clear();
        }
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
     * 获取 FOD 指纹中心坐标：优先读取宿主 mFingerRect，失败时回退工具类计算或屏幕比例兜底。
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
     * 判断是否处于「人脸/蓝牙/可信设备解锁停留在锁屏且正按住指纹图标」的状态。
     * 需同时满足 mTouchDown 与 isCatchDownEvent，确保短按直接进桌面、长按展开面板且退场不残留高亮。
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

    /**
     * 探测当前是否处于人脸/蓝牙/可信设备解锁停留在锁屏并正按住指纹图标的状态，
     * 返回对应的解锁来源位掩码（AUTH_SOURCE_FACE / AUTH_SOURCE_BLE），都不满足返回 AUTH_SOURCE_NONE。
     */
    static int detectStayScreenUnlockSource(Object gxzwManager, HyperOpenConfig cfg) {
        if (gxzwManager == null || cfg == null || (!cfg.faceUnlockQuickOpen && !cfg.bleUnlockQuickOpen)) {
            return AppLockLinkageHelper.AUTH_SOURCE_NONE;
        }
        try {
            Object iconView = XposedHelpers.getObjectField(gxzwManager, "mMiuiGxzwIconView");
            if (iconView == null) return AppLockLinkageHelper.AUTH_SOURCE_NONE;
            boolean touchDown = XposedHelpers.getBooleanField(iconView, "mTouchDown");
            boolean catchDown = XposedHelpers.getBooleanField(iconView, "isCatchDownEvent");
            if (!touchDown || !catchDown) return AppLockLinkageHelper.AUTH_SOURCE_NONE;

            ClassLoader cl = gxzwManager.getClass().getClassLoader();
            int source = AppLockLinkageHelper.AUTH_SOURCE_NONE;
            if (cfg.faceUnlockQuickOpen && isFaceStayScreenActive(cl)) {
                source |= AppLockLinkageHelper.AUTH_SOURCE_FACE;
            }
            if (cfg.bleUnlockQuickOpen && isBleOrTrustStayScreenActive(gxzwManager, cl)) {
                source |= AppLockLinkageHelper.AUTH_SOURCE_BLE;
            }
            return source;
        } catch (Throwable t) {
            Log.w(TAG, "探测人脸/蓝牙解锁来源异常", t);
            return AppLockLinkageHelper.AUTH_SOURCE_NONE;
        }
    }

    static void setStayScreenUnlockSource(Object quickOpenView, int source) {
        if (quickOpenView == null) return;
        synchronized (STAY_SCREEN_UNLOCK_SOURCES) {
            if (source == AppLockLinkageHelper.AUTH_SOURCE_NONE) {
                STAY_SCREEN_UNLOCK_SOURCES.remove(quickOpenView);
            } else {
                STAY_SCREEN_UNLOCK_SOURCES.put(quickOpenView, source);
            }
        }
    }

    static int consumeStayScreenUnlockSource(Object quickOpenView) {
        if (quickOpenView == null) return AppLockLinkageHelper.AUTH_SOURCE_NONE;
        synchronized (STAY_SCREEN_UNLOCK_SOURCES) {
            Integer prev = STAY_SCREEN_UNLOCK_SOURCES.remove(quickOpenView);
            return prev != null ? prev : AppLockLinkageHelper.AUTH_SOURCE_NONE;
        }
    }

    static void clearStayScreenUnlockSource(Object quickOpenView) {
        if (quickOpenView == null) return;
        synchronized (STAY_SCREEN_UNLOCK_SOURCES) {
            STAY_SCREEN_UNLOCK_SOURCES.remove(quickOpenView);
        }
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

    /** 跨版本判断是否处于人脸解锁停留锁屏状态（兼容 InterfacesImplManager 与旧版 MiuiDependency 取链）。 */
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

    /** 跨版本判断是否处于蓝牙或可信设备解锁停留锁屏状态。 */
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
        // 仅当 handleKeyguardDone() Hook 未安装时，才降级用 userBleAuthenticated 兜底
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
        // 新版通过 KeyguardEditorHelper 获取
        Object editor = getImplIfExists(
            cl,
            "com.miui.systemui.interfacesmanager.InterfacesImplManager",
            "com.android.keyguard.editor.KeyguardEditorHelper"
        );
        // 过渡版本通过 IKeyguardEditor 接口获取
        if (editor == null) {
            editor = getImplIfExists(
                cl,
                "com.miui.systemui.interfacesmanager.InterfacesImplManager",
                "com.miui.interfaces.keyguard.IKeyguardEditor"
            );
        }
        // 旧版通过 Stub 容器获取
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
            // 新版从 Stub 的 Lazy 字段解析
            Object injector = tryResolveLazy(tryGetField(holder, "mKeyguardUpdateMonitorInjector"));
            if (injector != null) return injector;

            // 旧版经 $miuiModuleProvider 解析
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
            // 新版从 Stub 的 Lazy 字段解析
            Object um = tryResolveLazy(tryGetField(holder, "keyguardUpdateMonitor"));
            if (um != null) return um;

            // 旧版经 $sysUIProvider 解析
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
        // 新版 target 为 KeyguardUpdateMonitorInjector
        Object um = tryResolveLazy(tryGetField(target, "keyguardUpdateMonitor"));
        if (um != null) return um;
        // 旧版 target 为 KeyguardStub 包装对象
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

    /** 从加载圆环 Lambda 实例跨版本反查宿主 MiuiGxzwQuickOpenView。 */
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

    /** 跳过系统 600ms 加载圆环动画并直接触发展开。 */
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

    // 跨版本兼容：BlurUtils#applyBlur 签名适配

    /**
     * 跨版本兼容调用 BlurUtils#applyBlur：新版为 2 参，旧版为 3 参（自动补第 3 参 withOpaque=false）。
     */
    static void applyBlurCompat(Object blurUtils, Object vri, int radius) throws Throwable {
        Method m = cachedApplyBlurMethod;
        if (m == null) {
            m = resolveApplyBlur(blurUtils.getClass());
            cachedApplyBlurMethod = m;
        }
        try {
            if (m.getParameterTypes().length == 3) {
                // 旧版 3 参签名自动补 false
                m.invoke(blurUtils, vri, radius, Boolean.FALSE);
            } else {
                m.invoke(blurUtils, vri, radius);
            }
        } catch (InvocationTargetException e) {
            // 还原目标方法自身抛出的异常
            throw e.getCause() != null ? e.getCause() : e;
        }
    }

    /** 按参数个数解析 BlurUtils#applyBlur（优先 2 参，其次 3 参）。 */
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

    /** 获取宿主 SystemUI 版本名，仅用于兼容诊断日志；取不到返回 unknown。 */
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

    // 跨版本兼容：dismiss 双签名与 BlurUtils 取链

    /**
     * 跨版本调用宿主 dismiss：新版优先带参 dismiss(1) 立即移除窗口，旧版降级无参 dismiss()。
     */
    static void dismissCompat(Object host) throws Throwable {
        Method m = cachedDismissMethod;
        if (m == null) {
            m = resolveDismiss(host.getClass());
            cachedDismissMethod = m;
        }
        try {
            if (m.getParameterTypes().length == 1) {
                // 传 1 立即移除窗口，避免透明窗口残留阻塞点击
                m.invoke(host, 1);
            } else {
                m.invoke(host);
            }
        } catch (InvocationTargetException e) {
            throw e.getCause() != null ? e.getCause() : e;
        }
    }

    /** 解析宿主 dismiss 方法（优先 dismiss(int)，其次无参 dismiss()）。 */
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
     * 跨版本解析 BlurUtils 单例：兼容 HyperOS 直达字段与旧版 MIUI 经 SysUIProvider(Lazy) 两级取链。
     */
    static Object resolveBlurUtils(Object view) {
        Object cached = cachedBlurUtilsInstance;
        if (cached != null) return cached;
        try {
            Object holder = XposedHelpers.getObjectField(view, "mBlurUtils");
            if (holder == null) return null;

            // HyperOS 直达：holder.blurUtils
            Object direct = tryGetField(holder, "blurUtils");
            if (direct != null) {
                cachedBlurUtilsInstance = direct;
                Log.i(TAG, "BlurUtils 取链已解析(HyperOS 直达): " + direct.getClass().getName());
                return direct;
            }

            // 旧版 MIUI stub 链：按 SysUIProvider 类型查找后取 mBlurUtils(Lazy)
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

    /**
     * 读取本次指纹识别命中的生物特征 ID：优先读取宿主 MiuiGxzwQuickOpenView.mFingerID（纯反射以兼容 JVM 单测），
     * 缺失时按 MiuiFingerPrintFactory -> KeyguardUpdateMonitorInjector.mAuthFingerprintId 兜底；
     * 人脸/蓝牙/可信设备停留锁屏或失败时恒返回 0，绝不放行应用锁联动。
     */
    static int readAuthFingerId(Object quickOpenView) {
        if (quickOpenView == null) {
            return 0;
        }
        Integer direct = readIntFieldCompat(quickOpenView, "mFingerID");
        if (direct != null) {
            return direct;
        }
        try {
            ClassLoader cl = quickOpenView.getClass().getClassLoader();
            if (cl != null) {
                Class<?> factoryClass = Class.forName(
                    "com.miui.keyguard.biometrics.fod.MiuiFingerPrintFactory", false, cl
                );
                Object mgr = factoryClass.getMethod("getFingerPrintManager").invoke(null);
                Object injector = resolveInjectorFromGxzw(mgr, cl);
                if (injector != null) {
                    Integer fallback = readIntFieldCompat(injector, "mAuthFingerprintId");
                    if (fallback != null) {
                        return fallback;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    /** 沿继承链用标准 Java 反射读取整型字段（不依赖 XposedHelpers，便于 JVM 单测直接覆盖）。 */
    static Integer readIntFieldCompat(Object target, String fieldName) {
        if (target == null || fieldName == null || fieldName.isEmpty()) {
            return null;
        }
        Class<?> cls = target.getClass();
        while (cls != null && cls != Object.class) {
            try {
                Field f = cls.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.getInt(target);
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }
}
