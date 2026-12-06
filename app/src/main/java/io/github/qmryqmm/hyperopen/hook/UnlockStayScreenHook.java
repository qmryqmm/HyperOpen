package io.github.qmryqmm.hyperopen.hook;

import android.content.Context;
import android.os.Handler;
import android.os.Vibrator;
import android.util.Log;
import android.view.View;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper;
import io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * 解锁停留与展开调度 Hook 集合：负责展开延迟重调度、人脸/蓝牙/可信设备停留长按放行、
 * 解锁触觉反馈及跳过系统 600ms 加载动画，兼容新旧多版本 SystemUI 类与签名差异。
 */
final class UnlockStayScreenHook {
    private static final String TAG = "HyperOpen_Hook";

    private UnlockStayScreenHook() {}

    static void install(final ClassLoader cl) {
        hookDelayReschedule(cl);
        hookStayScreenUnlockBypass(cl);
        hookUnlockHaptic(cl);
        hookSkipSystemLoadingAnim(cl);
        hookKeyguardDoneSnapshot(cl);
        hookTrustAgentShouldListen(cl);
    }

    // Hook MiuiGxzwManager#dismissGxzwView()：仅在本次刚触发 mShowed=true 且自定义了非 500ms 延迟时，
    // 重新调度 QuickOpenView.mHandler 上的 mShowRunnable，避免全局 Hook Handler#postDelayed。
    private static void hookDelayReschedule(final ClassLoader cl) {
        try {
            Class<?> gxzwManagerForDelayClass = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiGxzwManager", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                gxzwManagerForDelayClass, "dismissGxzwView", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        try {
                            Object iconView = SystemUiCompat.tryGetField(param.thisObject, "mMiuiGxzwIconView");
                            Object quickOpenView = iconView != null
                                ? SystemUiCompat.tryGetField(iconView, "mMiuiGxzwQuickOpenView")
                                : null;
                            if (quickOpenView == null) return;
                            boolean wasShowed = XposedHelpers.getBooleanField(quickOpenView, "mShowed");
                            param.setObjectExtra("hyperopen_qov", quickOpenView);
                            param.setObjectExtra("hyperopen_was_showed", wasShowed);
                            if (!wasShowed) {
                                int staySource = SystemUiCompat.detectStayScreenUnlockSource(
                                        param.thisObject, HyperOpenConfig.getCached());
                                param.setObjectExtra("hyperopen_stay_source", staySource);
                            }
                        } catch (Throwable ignored) {}
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        try {
                            Object quickOpenView = param.getObjectExtra("hyperopen_qov");
                            Object wasShowedObj = param.getObjectExtra("hyperopen_was_showed");
                            if (quickOpenView == null || Boolean.TRUE.equals(wasShowedObj)) {
                                return;
                            }
                            boolean nowShowed = XposedHelpers.getBooleanField(quickOpenView, "mShowed");
                            if (!nowShowed) {
                                return;
                            }
                            int fingerId = SystemUiCompat.readAuthFingerId(quickOpenView);
                            if (fingerId != 0) {
                                SystemUiCompat.setStayScreenUnlockSource(
                                        quickOpenView, AppLockLinkageHelper.AUTH_SOURCE_NONE);
                            } else {
                                Object stayObj = param.getObjectExtra("hyperopen_stay_source");
                                int staySource = stayObj instanceof Integer
                                        ? (Integer) stayObj
                                        : AppLockLinkageHelper.AUTH_SOURCE_NONE;
                                SystemUiCompat.setStayScreenUnlockSource(quickOpenView, staySource);
                            }
                            HyperOpenConfig cfg = HyperOpenConfig.getCached();
                            int userDelay = cfg != null ? Math.max(0, cfg.showDelayMs) : 500;
                            if (userDelay == 500) {
                                return;
                            }
                            Object handlerObj = SystemUiCompat.tryGetField(quickOpenView, "mHandler");
                            Object runnableObj = SystemUiCompat.tryGetField(quickOpenView, "mShowRunnable");
                            if (!(handlerObj instanceof Handler) || !(runnableObj instanceof Runnable)) {
                                return;
                            }
                            Handler handler = (Handler) handlerObj;
                            Runnable showRunnable = (Runnable) runnableObj;
                            if (!handler.hasCallbacks(showRunnable)) {
                                return;
                            }
                            handler.removeCallbacks(showRunnable);
                            if (userDelay == 0) {
                                handler.post(showRunnable);
                            } else {
                                handler.postDelayed(showRunnable, userDelay);
                            }
                            Log.i(TAG, "快捷面板展开：dismissGxzwView 重调度等待阈值 → " + userDelay + "ms");
                        } catch (Throwable t) {
                            Log.w(TAG, "dismissGxzwView 重调度 mShowRunnable 失败", t);
                        }
                    }
                }
            ));
            Log.i(TAG, "已成功安装 MiuiGxzwManager#dismissGxzwView 等待阈值局部拦截 Hook！");
        } catch (Throwable t) {
            Log.e(TAG, "Hook MiuiGxzwManager#dismissGxzwView 失败", t);
        }
    }

    // Hook 解锁判定方法：当人脸/蓝牙/可信设备解锁停留在锁屏且用户按住指纹时放行，
    // 使系统触发进桌面与长按展开流程。
    private static void hookStayScreenUnlockBypass(final ClassLoader cl) {
        try {
            Class<?> gxzwManagerClass = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiGxzwManager", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                gxzwManagerClass, "isUnlockByGxzw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg == null || (!cfg.faceUnlockQuickOpen && !cfg.bleUnlockQuickOpen)) return;
                        if (SystemUiCompat.isStayScreenUnlockPressing(param.thisObject, cfg)) {
                            param.setResult(Boolean.TRUE);
                        }
                    }
                }
            ));
            Log.i(TAG, "已成功安装 MiuiGxzwManager.isUnlockByGxzw 人脸/蓝牙解锁长按放行 Hook！");
        } catch (Throwable t) {
            Log.e(TAG, "Hook MiuiGxzwManager.isUnlockByGxzw 失败", t);
        }

        try {
            Class<?> stubClass = XposedHelpers.findClass(
                "com.android.keyguard.stub.MiuiKeyguardUpdateMonitorInjectorStub", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                stubClass, "isFingerprintUnlock", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg == null || (!cfg.faceUnlockQuickOpen && !cfg.bleUnlockQuickOpen)) return;
                        if (SystemUiCompat.isStayScreenUnlockPressingGlobal(cl, cfg)) {
                            param.setResult(Boolean.TRUE);
                        }
                    }
                }
            ));
            Log.i(TAG, "已成功安装 MiuiKeyguardUpdateMonitorInjectorStub.isFingerprintUnlock 人脸/蓝牙解锁长按放行 Hook！");
        } catch (Throwable t) {
            Log.w(TAG, "Hook MiuiKeyguardUpdateMonitorInjectorStub.isFingerprintUnlock 失败 (可能为旧版 MIUI)", t);
        }

        // 兼容未采用 Stub 体系的旧版系统：直接 Hook 底层 KeyguardUpdateMonitorInjector.isFingerprintUnlock()
        try {
            Class<?> injectorClass = XposedHelpers.findClass(
                "com.android.keyguard.injector.KeyguardUpdateMonitorInjector", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                injectorClass, "isFingerprintUnlock", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg == null || (!cfg.faceUnlockQuickOpen && !cfg.bleUnlockQuickOpen)) return;
                        if (SystemUiCompat.isStayScreenUnlockPressingGlobal(cl, cfg)) {
                            param.setResult(Boolean.TRUE);
                        }
                    }
                }
            ));
            Log.i(TAG, "已成功安装 KeyguardUpdateMonitorInjector.isFingerprintUnlock 跨版本底层兼容 Hook！");
        } catch (Throwable t) {
            Log.w(TAG, "Hook KeyguardUpdateMonitorInjector.isFingerprintUnlock 失败", t);
        }
    }

    // Hook MiuiGxzwIconView$1.run()（进桌面回调）：在人脸/蓝牙/可信设备停留锁屏按指纹进桌面时，
    // 按模块配置补充触觉震动。
    private static void hookUnlockHaptic(final ClassLoader cl) {
        try {
            Class<?> gotoUnlockClass = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiGxzwIconView$1", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                gotoUnlockClass, "run", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg == null || !cfg.hapticEnabled) return;
                        try {
                            Object iconView = XposedHelpers.getObjectField(param.thisObject, "this$0");
                            if (iconView instanceof View) {
                                Context ctx = ((View) iconView).getContext();
                                Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
                                CustomHyperOpenContainer.performConfiguredHaptic(ctx, v, cfg);
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            ));
            Log.i(TAG, "已成功安装 MiuiGxzwIconView$1.run 解锁按指纹进桌面触觉震动 Hook！");
        } catch (Throwable t) {
            Log.w(TAG, "Hook MiuiGxzwIconView$1 失败", t);
        }
    }

    // Hook 快捷方式加载圆环 Lambda（不可用时降级 Hook startLoadingAnimation）：
    // 开启「跳过系统进入动画」后，直接取消 600ms 原生加载圆环并立即展开面板。
    private static void hookSkipSystemLoadingAnim(final ClassLoader cl) {
        try {
            Class<?> loadingLambdaClass = XposedHelpers.findClass(
                "com.miui.keyguard.biometrics.fod.MiuiGxzwQuickOpenView$1$$ExternalSyntheticLambda0", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                loadingLambdaClass, "run", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg == null || !cfg.disableSystemEnterAnim) return;
                        Object quickOpenView = SystemUiCompat.resolveQuickOpenViewFromLoadingLambda(param.thisObject);
                        if (quickOpenView != null && SystemUiCompat.skipLoadingAnimAndExpand(quickOpenView)) {
                            param.setResult(null);
                        }
                    }
                }
            ));
            Log.i(TAG, "已成功安装 MiuiGxzwQuickOpenView$1$$ExternalSyntheticLambda0.run 跳过系统进入动画 Hook（三版本通用）！");
        } catch (Throwable t) {
            Log.w(TAG, "未找到 MiuiGxzwQuickOpenView$1$$ExternalSyntheticLambda0，尝试降级 Hook startLoadingAnimation", t);
            try {
                Class<?> qovClass = XposedHelpers.findClass(
                    "com.miui.keyguard.biometrics.fod.MiuiGxzwQuickOpenView", cl
                );
                HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    qovClass, "startLoadingAnimation", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            if (!HyperOpenHook.isActive()) return;
                            HyperOpenConfig cfg = HyperOpenConfig.getCached();
                            if (cfg == null || !cfg.disableSystemEnterAnim) return;
                            if (SystemUiCompat.skipLoadingAnimAndExpand(param.thisObject)) {
                                param.setResult(null);
                            }
                        }
                    }
                ));
                Log.i(TAG, "已成功安装 MiuiGxzwQuickOpenView#startLoadingAnimation 降级 Hook！");
            } catch (Throwable ignored) {}
        }
    }

    // Hook KeyguardViewMediator#handleKeyguardDone()：在内部清空 mBleUnlockState 前保存瞬态快照并在退出时还原，
    // 避免蓝牙/可信设备状态在 dismissGxzwView() 判定前丢失。
    private static void hookKeyguardDoneSnapshot(final ClassLoader cl) {
        try {
            Class<?> mediatorClass = XposedHelpers.findClass(
                "com.android.systemui.keyguard.KeyguardViewMediator", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                mediatorClass, "handleKeyguardDone", new XC_MethodHook() {
                    private static final String EXTRA_PREV_BLE_DONE = "hyperOpenPrevBleDone";

                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        Boolean prev = SystemUiCompat.getBleOrTrustUnlockingInDone();
                        param.setObjectExtra(EXTRA_PREV_BLE_DONE, prev);
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg != null && cfg.bleUnlockQuickOpen
                                && SystemUiCompat.isBleOrTrustActiveFromMediator(param.thisObject, cl)) {
                            SystemUiCompat.setBleOrTrustUnlockingInDone(Boolean.TRUE);
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        Object prev = param.getObjectExtra(EXTRA_PREV_BLE_DONE);
                        SystemUiCompat.restoreBleOrTrustUnlockingInDone(prev);
                    }
                }
            ));
            SystemUiCompat.setHandleKeyguardDoneHooked(true);
            Log.i(TAG, "已成功安装 KeyguardViewMediator.handleKeyguardDone 蓝牙/可信解锁快照 Hook！");
        } catch (Throwable t) {
            SystemUiCompat.setHandleKeyguardDoneHooked(false);
            Log.w(TAG, "Hook KeyguardViewMediator.handleKeyguardDone 失败，将启用残留状态兜底", t);
        }
    }

    // Hook shouldListenForFingerprintWhenUnlocked()（兼容新旧类路径）：
    // 在蓝牙长按功能开启且处于 Android 原生可信设备解锁态（非编辑模式）时，放行指纹监听。
    private static void hookTrustAgentShouldListen(final ClassLoader cl) {
        XC_MethodHook trustShouldListenHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (!HyperOpenHook.isActive() || Boolean.TRUE.equals(param.getResult())) return;
                HyperOpenConfig cfg = HyperOpenConfig.getCached();
                if (cfg == null || !cfg.bleUnlockQuickOpen) return;
                Object um = SystemUiCompat.resolveUpdateMonitorFromWhenUnlockedThis(param.thisObject);
                if (SystemUiCompat.isUserHasTrust(um, cl) && !SystemUiCompat.isInEnterEditorMode(cl)) {
                    param.setResult(Boolean.TRUE);
                }
            }
        };
        try {
            Class<?> injectorClass = XposedHelpers.findClassIfExists(
                "com.android.keyguard.injector.KeyguardUpdateMonitorInjector", cl
            );
            boolean installed = false;
            if (injectorClass != null) {
                try {
                    HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                        injectorClass, "shouldListenForFingerprintWhenUnlocked", trustShouldListenHook
                    ));
                    installed = true;
                    Log.i(TAG, "已成功安装 KeyguardUpdateMonitorInjector.shouldListenForFingerprintWhenUnlocked 可信设备放行 Hook！");
                } catch (NoSuchMethodError ignored) {}
            }
            if (!installed) {
                Class<?> oldStubClass = XposedHelpers.findClass(
                    "miui.stub.keyguard.KeyguardStub$registerKeyguardUpdateMonitorInjector$1", cl
                );
                HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    oldStubClass, "shouldListenForFingerprintWhenUnlocked", trustShouldListenHook
                ));
                Log.i(TAG, "已成功安装 KeyguardStub.shouldListenForFingerprintWhenUnlocked 可信设备放行 Hook (旧版 MIUI)！");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Hook shouldListenForFingerprintWhenUnlocked 失败", t);
        }
    }
}
