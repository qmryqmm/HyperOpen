package io.github.qmryqmm.hyperopen.factory;

import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Method;

/**
 * HyperOS / Android 12+ 系统级背景模糊反射辅助类：
 * 获取 ViewRootImpl.createBackgroundBlurDrawable() 并同步模糊半径、圆角与混色。
 */
public final class HyperOSBlurHelper {
    private static final String TAG = "HyperOpen_BlurHelper";

    private static volatile Method sGetViewRootImplMethod;
    private static volatile boolean sGetViewRootImplSearched = false;

    private static volatile Method sCreateBlurDrawableMethod;
    private static volatile Class<?> sCreateBlurOwnerClass;

    private static volatile Method sSetBlurRadiusMethod;
    private static volatile boolean sSetBlurRadiusSearched = false;
    private static volatile Method sSetCornerRadiusMethod;
    private static volatile boolean sSetCornerRadiusSearched = false;
    private static volatile Method sSetColorMethod;
    private static volatile boolean sSetColorSearched = false;

    private HyperOSBlurHelper() {}

    /**
     * 为目标 View 创建系统原生 BackgroundBlurDrawable
     */
    @Nullable
    public static Drawable createSystemBackdropBlurDrawable(@Nullable View view, float cornerRadiusPx, int blurRadiusPx, int tintColor) {
        if (view == null || blurRadiusPx <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return null;
        }
        try {
            Object vri = findViewRootImpl(view);
            if (vri == null) {
                Log.d(TAG, "未能从 View 层级树中获取到 ViewRootImpl (可能尚未 Attached)");
                return null;
            }

            Method createMethod = getCreateBlurMethod(vri.getClass());
            if (createMethod != null) {
                Drawable blurDrawable = (Drawable) createMethod.invoke(vri);
                if (blurDrawable != null) {
                    updateBlurDrawable(blurDrawable, cornerRadiusPx, blurRadiusPx, tintColor);
                    return blurDrawable;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "createBackgroundBlurDrawable 异常: " + t.getMessage());
        }
        return null;
    }

    @Nullable
    private static Method getCreateBlurMethod(@NonNull Class<?> vriClass) {
        Method cached = sCreateBlurDrawableMethod;
        if (cached != null && sCreateBlurOwnerClass == vriClass) {
            return cached;
        }
        Class<?> clazz = vriClass;
        while (clazz != null && clazz != Object.class) {
            try {
                Method m = clazz.getDeclaredMethod("createBackgroundBlurDrawable");
                m.setAccessible(true);
                sCreateBlurDrawableMethod = m;
                sCreateBlurOwnerClass = vriClass;
                return m;
            } catch (Throwable ignored) {
                clazz = clazz.getSuperclass();
            }
        }
        return null;
    }

    @Nullable
    private static Method getViewRootImplMethod() {
        if (!sGetViewRootImplSearched) {
            sGetViewRootImplSearched = true;
            try {
                Method m = View.class.getDeclaredMethod("getViewRootImpl");
                m.setAccessible(true);
                sGetViewRootImplMethod = m;
            } catch (Throwable ignored) {}
        }
        return sGetViewRootImplMethod;
    }

    /**
     * 沿着 View 树向上递归查找有效的 ViewRootImpl
     */
    @Nullable
    public static Object findViewRootImpl(@NonNull View view) {
        Method m = getViewRootImplMethod();
        if (m == null) return null;

        try {
            Object vri = m.invoke(view);
            if (vri != null) return vri;
        } catch (Throwable ignored) {}

        View current = view;
        while (current.getParent() instanceof View) {
            current = (View) current.getParent();
            try {
                Object vri = m.invoke(current);
                if (vri != null) return vri;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** 仅更新已有 BackgroundBlurDrawable 的圆角半径，供缩放动画逐帧同步以避免圆角溢出边框。 */
    public static void updateCornerRadius(@Nullable Drawable blurDrawable, float cornerRadiusPx) {
        if (blurDrawable == null) return;
        try {
            if (!sSetCornerRadiusSearched) {
                sSetCornerRadiusSearched = true;
                try {
                    sSetCornerRadiusMethod = blurDrawable.getClass().getMethod("setCornerRadius", float.class);
                    sSetCornerRadiusMethod.setAccessible(true);
                } catch (Throwable t) {
                    try {
                        sSetCornerRadiusMethod = blurDrawable.getClass().getDeclaredMethod("setCornerRadius", float.class);
                        sSetCornerRadiusMethod.setAccessible(true);
                    } catch (Throwable ignored) {}
                }
            }
            if (sSetCornerRadiusMethod != null) {
                sSetCornerRadiusMethod.invoke(blurDrawable, Math.max(0f, cornerRadiusPx));
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 更新已有 BackgroundBlurDrawable 的模糊半径、圆角和颜色
     */
    public static void updateBlurDrawable(@Nullable Drawable blurDrawable, float cornerRadiusPx, int blurRadiusPx, int tintColor) {
        if (blurDrawable == null) return;

        // 1. 设置模糊半径
        try {
            if (!sSetBlurRadiusSearched) {
                sSetBlurRadiusSearched = true;
                try {
                    sSetBlurRadiusMethod = blurDrawable.getClass().getMethod("setBlurRadius", int.class);
                    sSetBlurRadiusMethod.setAccessible(true);
                } catch (Throwable t) {
                    try {
                        sSetBlurRadiusMethod = blurDrawable.getClass().getDeclaredMethod("setBlurRadius", int.class);
                        sSetBlurRadiusMethod.setAccessible(true);
                    } catch (Throwable ignored) {}
                }
            }
            if (sSetBlurRadiusMethod != null) {
                sSetBlurRadiusMethod.invoke(blurDrawable, Math.max(0, blurRadiusPx));
            }
        } catch (Throwable ignored) {}

        // 2. 设置圆角
        updateCornerRadius(blurDrawable, cornerRadiusPx);

        // 3. 设置混合颜色 (带微透 Alpha)
        try {
            if (!sSetColorSearched) {
                sSetColorSearched = true;
                try {
                    sSetColorMethod = blurDrawable.getClass().getMethod("setColor", int.class);
                    sSetColorMethod.setAccessible(true);
                } catch (Throwable t) {
                    try {
                        sSetColorMethod = blurDrawable.getClass().getDeclaredMethod("setColor", int.class);
                        sSetColorMethod.setAccessible(true);
                    } catch (Throwable ignored) {}
                }
            }
            if (sSetColorMethod != null) {
                sSetColorMethod.invoke(blurDrawable, tintColor);
            }
        } catch (Throwable ignored) {}
    }
}
