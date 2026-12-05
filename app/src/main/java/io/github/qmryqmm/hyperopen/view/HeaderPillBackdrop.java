package io.github.qmryqmm.hyperopen.view;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.qmryqmm.hyperopen.factory.HyperOSMaterialFactory;

/** 顶部提示胶囊背景控制器，封装 ViewMaterialController 管理胶囊形光学层与系统模糊 */
public final class HeaderPillBackdrop {
    private ViewMaterialController controller;
    private int style;
    private HyperOSMaterialFactory.GlassParams params;
    private int blurRadiusPx;
    private float dimAlpha;

    public HeaderPillBackdrop(int style, @Nullable HyperOSMaterialFactory.GlassParams params, int blurRadiusPx, float dimAlpha) {
        this.style = style;
        this.params = params;
        this.blurRadiusPx = Math.max(0, blurRadiusPx);
        this.dimAlpha = Math.max(0f, Math.min(1f, dimAlpha));
    }

    /** 更新胶囊材质参数，若已绑定宿主则立即刷新 */
    public void update(int style, @Nullable HyperOSMaterialFactory.GlassParams params, int blurRadiusPx, float dimAlpha) {
        this.style = style;
        this.params = params;
        this.blurRadiusPx = Math.max(0, blurRadiusPx);
        this.dimAlpha = Math.max(0f, Math.min(1f, dimAlpha));
        if (controller != null) {
            controller.update(style, params, this.blurRadiusPx, this.dimAlpha, true);
        }
    }

    /** 将胶囊玻璃材质绑定并应用到目标 View */
    public void applyTo(@NonNull View pill) {
        if (controller == null) {
            controller = new ViewMaterialController(
                HyperOSMaterialFactory.SHAPE_CAPSULE,
                style,
                params,
                blurRadiusPx,
                dimAlpha,
                50
            );
        }
        controller.attach(pill);
        controller.update(style, params, blurRadiusPx, dimAlpha, true);
    }

    /** 从目标 View 移除胶囊背景并释放材质会话 */
    public void removeFrom(@NonNull View pill) {
        if (controller != null) {
            controller.release();
            controller = null;
        }
        if (pill.getBackground() != null) {
            pill.setBackground(null);
        }
        if (pill.getForeground() != null) {
            pill.setForeground(null);
        }
    }

    /** 释放底层材质控制器与模糊会话 */
    public void release() {
        if (controller != null) {
            controller.release();
            controller = null;
        }
    }
}
