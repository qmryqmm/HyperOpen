package io.github.qmryqmm.hyperopen.hook;

import android.content.Context;
import android.content.res.Resources;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import io.github.qmryqmm.hyperopen.MainHook;
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * 蓝牙设备解锁 Toast 提示拦截 Hook（17.03.260226.r / 20250121.0 / 20240808.0 三版本通用）：
 * 拦截 SystemUI 进程中资源 {@code miui_keyguard_ble_unlock_succeed_msg} 对应的 Toast.makeText，
 * 返回无操作 {@link SilentToast} 替身，在不修改原生解锁关键流的前提下实时受配置开关控制。
 */
final class BleUnlockToastHook {
    private static final String TAG = "HyperOpen_Hook";

    /** 系统界面「已通过蓝牙设备解锁」字符串资源名与动态解析缓存（跨版本资源 ID 不同） */
    private static final String BLE_UNLOCK_TOAST_RES_NAME = "miui_keyguard_ble_unlock_succeed_msg";
    private static volatile int cachedBleUnlockToastResId = 0;

    private BleUnlockToastHook() {}

    static void reset() {
        cachedBleUnlockToastResId = 0;
    }

    static void install() {
        // 11. Hook Toast.makeText：
        //     经系统界面 APK 逆向（17.03.260226.r / 20250121.0 / 20240808.0）核对：
        //     蓝牙解锁成功 Toast 固定在 MiuiBleUnlockHelper#tryUnlockByBle() 与
        //     KeyguardSecurityContainerController#showNextSecurityScreenOrFinish()（部分版本内联为 $3#dismiss）
        //     两处调用 Toast.makeText(ctx, R.string.miui_keyguard_ble_unlock_succeed_msg, 0).show()。
        //     在 SystemUI 进程内统一拦截该资源对应的 Toast.makeText 并返回无操作 SilentToast，
        //     既避免篡改关键解锁流程及 R8 内联路径，又能实时响应开关且兼容所有系统版本与语言。
        try {
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                Toast.class, "makeText", Context.class, int.class, int.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg == null || !cfg.disableBleUnlockToast) return;
                        if (param.args == null || param.args.length < 2
                                || !(param.args[0] instanceof Context)
                                || !(param.args[1] instanceof Integer)) {
                            return;
                        }
                        try {
                            Context ctx = (Context) param.args[0];
                            int resId = (Integer) param.args[1];
                            if (isBleUnlockToastResId(ctx, resId)) {
                                param.setResult(new SilentToast(ctx));
                            }
                        } catch (Throwable t) {
                            Log.w(TAG, "拦截蓝牙解锁 Toast (resId) 异常", t);
                        }
                    }
                }
            ));
            Log.i(TAG, "已成功安装 Toast.makeText(Context, int, int) 蓝牙解锁提示拦截 Hook！");
        } catch (Throwable t) {
            Log.w(TAG, "Hook Toast.makeText(Context, int, int) 失败", t);
        }

        try {
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                Toast.class, "makeText", Context.class, CharSequence.class, int.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!HyperOpenHook.isActive()) return;
                        HyperOpenConfig cfg = HyperOpenConfig.getCached();
                        if (cfg == null || !cfg.disableBleUnlockToast) return;
                        if (param.args == null || param.args.length < 2
                                || !(param.args[0] instanceof Context)
                                || !(param.args[1] instanceof CharSequence)) {
                            return;
                        }
                        try {
                            Context ctx = (Context) param.args[0];
                            CharSequence text = (CharSequence) param.args[1];
                            if (isBleUnlockToastText(ctx, text)) {
                                param.setResult(new SilentToast(ctx));
                            }
                        } catch (Throwable t) {
                            Log.w(TAG, "拦截蓝牙解锁 Toast (CharSequence) 异常", t);
                        }
                    }
                }
            ));
            Log.i(TAG, "已成功安装 Toast.makeText(Context, CharSequence, int) 蓝牙解锁提示兜底拦截 Hook！");
        } catch (Throwable t) {
            Log.w(TAG, "Hook Toast.makeText(Context, CharSequence, int) 失败", t);
        }
    }

    private static int resolveBleUnlockToastResId(Context ctx) {
        int cached = cachedBleUnlockToastResId;
        if (cached != 0) {
            return cached;
        }
        try {
            Resources res = ctx.getResources();
            if (res == null) return 0;
            int id = res.getIdentifier(BLE_UNLOCK_TOAST_RES_NAME, "string", MainHook.TARGET_PACKAGE);
            if (id != 0) {
                cachedBleUnlockToastResId = id;
            }
            return id;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean isBleUnlockToastResId(Context ctx, int resId) {
        if (ctx == null || resId == 0 || !MainHook.TARGET_PACKAGE.equals(ctx.getPackageName())) {
            return false;
        }
        int targetId = resolveBleUnlockToastResId(ctx);
        if (targetId != 0) {
            return resId == targetId;
        }
        try {
            Resources res = ctx.getResources();
            if (res != null && BLE_UNLOCK_TOAST_RES_NAME.equals(res.getResourceEntryName(resId))) {
                cachedBleUnlockToastResId = resId;
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isBleUnlockToastText(Context ctx, CharSequence text) {
        if (ctx == null || text == null || text.length() == 0
                || !MainHook.TARGET_PACKAGE.equals(ctx.getPackageName())) {
            return false;
        }
        int targetId = resolveBleUnlockToastResId(ctx);
        if (targetId == 0) {
            return false;
        }
        try {
            Resources res = ctx.getResources();
            return res != null && TextUtils.equals(text, res.getText(targetId));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 静默 Toast 替身：保证调用方紧随其后的 .show() 安全空操作且不向系统弹窗服务发起展示请求 */
    private static final class SilentToast extends Toast {
        SilentToast(Context context) {
            super(context);
        }

        @Override
        public void show() {
            Log.d(TAG, "已拦截蓝牙设备解锁成功 Toast 提示");
        }
    }
}
