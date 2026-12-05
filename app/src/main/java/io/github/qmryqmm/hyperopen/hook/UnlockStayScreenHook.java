package io.github.qmryqmm.hyperopen.hook;

import android.content.Context;
import android.os.Handler;
import android.os.Vibrator;
import android.util.Log;
import android.view.View;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * 展开调度延迟、人脸/蓝牙/可信设备停留锁屏长按展开、以及跳过系统 600ms 圆环加载动画 Hook 集合。
 * 全量兼容 17.03.260226.r / 20250121.0 / 20240808.0 三套系统界面类签名。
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

    // 5. Hook com.miui.keyguard.biometrics.fod.MiuiGxzwManager#dismissGxzwView()：
    //    局部接管 mShowRunnable 的调度延迟（避免全局 Hook android.os.Handler#postDelayed 带来全进程性能开销）。
    //    仅当本次 dismissGxzwView() 使 mShowed 由 false 变为 true 且用户设置了非默认 500ms 延迟时，
    //    重新调度 QuickOpenView.mHandler 上的 mShowRunnable。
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

    // 6. Hook MiuiGxzwManager.isUnlockByGxzw() 与 KeyguardUpdateMonitorInjector.isFingerprintUnlock()：
    //    人脸 / 蓝牙 / Android 可信设备解锁成功停留在锁屏时，用户按指纹图标会先进入桌面（触发 onKeyguardHide -> dismissGxzwView）；
    //    若用户继续保持按住指纹，放行解锁判定为 true，驱动系统安排 mShowRunnable 从而在桌面上唤出快捷面板。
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

        // 跨版本兼容：直接 Hook 底层实体类 KeyguardUpdateMonitorInjector.isFingerprintUnlock()，
        // 彻底覆盖 20240808.0 / 20250121.0 等未采用新 Stub 体系或使用 KeyguardStub 包装的旧版本。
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

    // 7. Hook MiuiGxzwIconView$1.run() (mGotoUnlockRunnable)：
    //    在人脸 / 蓝牙 / Android 可信设备解锁停留在锁屏时，用户按指纹图标进入桌面时添加震动，
    //    震动反馈与正常指纹解锁一致，且跟随模块震动参数（模式、强度、时长与总开关）。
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

    // 8. Hook MiuiGxzwQuickOpenView$1$$ExternalSyntheticLambda0.run()：
    //    支持关闭系统界面进入指纹快捷方式时的 600ms 原生圆环加载动画 (mQuickLoadingView / mLoadingAnimator)。
    //    经逆向核对 17.03.260226.r、20250121.0、20240808.0 三个版本系统界面：
    //    mShowRunnable (MiuiGxzwQuickOpenView$1, classId=0) 执行后会 postDelayed(MiuiGxzwQuickOpenView$1$$ExternalSyntheticLambda0, 1L)，
    //    在其中创建 MiuiGxzwQuickLoadingView 并启动 600ms 的 mLoadingAnimator，动画结束后才调用 startShowQuickOpenItemAnimation()。
    //    开启「关闭系统进入快捷方式动画」后，直接跳过 600ms 加载圆环并立即触发 startShowQuickOpenItemAnimation()。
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

    // 9. Hook KeyguardViewMediator#handleKeyguardDone()（三版本同签名 ()V）：
    //    handleKeyguardDone() 会先调用 unregisterUnlockListener() 将 mBleUnlockState 置为 FAILED，
    //    再同步调用 handleHide() -> onKeyguardHide() -> dismissGxzwView()。
    //    在进入前对当前蓝牙/可信设备活跃态做线程级瞬态快照，退出时精确还原，
    //    彻底解决「蓝牙状态在 dismissGxzwView() 前被清空」及「断开后 userBleAuthenticated 误触发」问题。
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

    // 10. Hook shouldListenForFingerprintWhenUnlocked()：
    //     小米原生仅判断人脸停留/小米蓝牙/密码，未包含 Android 原生 Smart Lock / TrustAgent (getUserHasTrust)。
    //     当蓝牙长按快捷方式开启且处于原生可信设备解锁态（非锁屏编辑模式）时，放行指纹按压进桌面与长按展开。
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
