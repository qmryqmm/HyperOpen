package io.github.qmryqmm.hyperopen.util;

import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import io.github.qmryqmm.hyperopen.factory.HyperOSBlurHelper;

/**
 * SurfaceFlinger BackgroundBlurDrawable 生命周期管理：负责创建/更新、ViewRootImpl 变更自愈、
 * 缩放补偿几何同步与显式注销。blur drawable 必须挂载到宿主 View 背景槽（或 LayerDrawable 底层），
 * 否则无法随布局触发 blur region 注册。
 */
public final class BlurRegionSession {

    /** 圆角变化判定阈值（px）：低于该值的差异不触发几何重写 */
    private static final float RADIUS_EPSILON_PX = 0.15f;

    @Nullable
    private Drawable blurDrawable;
    @Nullable
    private WeakReference<Object> boundVriRef;
    private float lastCornerRadiusPx = -1f;
    private final Rect lastBounds = new Rect();

    /** 创建或更新 blur drawable 并同步缩放补偿几何；blurRadiusPx <= 0 时注销并返回 null。 */
    @Nullable
    public Drawable ensureFor(@NonNull View host, @Nullable Rect scaledBounds, float cornerRadiusPx, int blurRadiusPx, int tintColor) {
        if (blurRadiusPx <= 0) {
            release();
            return null;
        }

        Object currentVri = HyperOSBlurHelper.findViewRootImpl(host);
        Object boundVri = boundVriRef != null ? boundVriRef.get() : null;
        if (blurDrawable != null && currentVri != null && currentVri != boundVri) {
            release();
        }

        // 仅当未创建或宿主 ViewRootImpl 发生变化时才重新创建（跨生命周期旧句柄失效自愈）
        if (blurDrawable == null) {
            blurDrawable = HyperOSBlurHelper.createSystemBackdropBlurDrawable(host, cornerRadiusPx, blurRadiusPx, tintColor);
            boundVriRef = currentVri != null ? new WeakReference<>(currentVri) : null;
            lastCornerRadiusPx = cornerRadiusPx;
            lastBounds.setEmpty();
        } else {
            HyperOSBlurHelper.updateBlurDrawable(blurDrawable, cornerRadiusPx, blurRadiusPx, tintColor);
        }

        if (blurDrawable != null && scaledBounds != null) {
            blurDrawable.setBounds(scaledBounds);
            lastBounds.set(scaledBounds);
            lastCornerRadiusPx = cornerRadiusPx;
        }
        return blurDrawable;
    }

    /** 逐帧同步缩放补偿 bounds 与圆角（半径与 tint 不变），仅在几何变化时触发反射写入。 */
    public void syncGeometry(@NonNull Rect scaledBounds, float cornerRadiusPx) {
        if (blurDrawable == null) return;
        if (Math.abs(cornerRadiusPx - lastCornerRadiusPx) > RADIUS_EPSILON_PX || !lastBounds.equals(scaledBounds)) {
            lastCornerRadiusPx = cornerRadiusPx;
            lastBounds.set(scaledBounds);
            blurDrawable.setBounds(scaledBounds);
            HyperOSBlurHelper.updateCornerRadius(blurDrawable, cornerRadiusPx);
        }
    }

    /** 注销 blur region（radius=0 触发注销）并释放全部引用；调用方应同时把背景槽清空 */
    public void release() {
        if (blurDrawable != null) {
            try {
                HyperOSBlurHelper.updateBlurDrawable(blurDrawable, 0f, 0, 0);
                blurDrawable.setBounds(0, 0, 0, 0);
                blurDrawable.setCallback(null);
            } catch (Throwable ignored) {}
        }
        blurDrawable = null;
        boundVriRef = null;
        lastCornerRadiusPx = -1f;
        lastBounds.setEmpty();
    }

    /** blur drawable 是否已创建 */
    public boolean isActive() {
        return blurDrawable != null;
    }

    /** 当前 blur drawable（可能为 null），供宿主挂载 / 摘除背景 */
    @Nullable
    public Drawable drawable() {
        return blurDrawable;
    }
}
