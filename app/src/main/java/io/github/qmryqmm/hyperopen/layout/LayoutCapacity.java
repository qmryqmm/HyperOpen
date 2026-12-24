package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import java.util.List;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;

/**
 * 布局容量探针：复用各 Packing 引擎的同源 px 参数，计算当前几何下最多可容纳的图标数。
 */
public class LayoutCapacity {

    /** 「图标数量」滑块的设计上限 (0~15)，容量结果同样钳制在此范围 */
    public static final int MAX_VISIBLE = 15;

    /** 探针数量：远大于 MAX_VISIBLE，保证蜂窝/圆环返回饱和点数 */
    private static final int PROBE_COUNT = 48;

    private LayoutCapacity() {
    }

    /** 计算指定布局样式与几何参数下最多可容纳的图标数量（钳制在 1 ~ MAX_VISIBLE）。 */
    public static int maxFeasibleCount(int layoutStyle, float regionRadiusPx, float iconSizePx,
                                       float spacingOffsetPx, float density) {
        return maxFeasibleCount(layoutStyle, false, regionRadiusPx, iconSizePx, spacingOffsetPx, density);
    }

    /** 计算指定布局样式（含蜂窝平移模式）与几何参数下最多可容纳的图标数量（钳制在 1 ~ MAX_VISIBLE）。 */
    public static int maxFeasibleCount(int layoutStyle, boolean honeycombPanMode,
                                       float regionRadiusPx, float iconSizePx,
                                       float spacingOffsetPx, float density) {
        // 弧形扇面、系统扇形与蜂窝平移模式不受圆形区域拥挤上限约束，直接按滑块上限处理
        if (layoutStyle == HyperOpenConfig.LAYOUT_ARC
                || layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK
                || (layoutStyle == HyperOpenConfig.LAYOUT_HONEYCOMB && honeycombPanMode)) {
            return MAX_VISIBLE;
        }

        List<PointF> pts;
        if (layoutStyle == HyperOpenConfig.LAYOUT_RING) {
            pts = HollowRingPacking.calculatePoints(PROBE_COUNT, 0f, 0f,
                    regionRadiusPx, iconSizePx, spacingOffsetPx, density);
        } else {
            pts = CircularHoneycombPacking.calculatePoints(PROBE_COUNT, 0f, 0f,
                    regionRadiusPx, iconSizePx, spacingOffsetPx, density);
        }
        int n = pts.size();
        if (n < 1) n = 1;
        return Math.min(n, MAX_VISIBLE);
    }
}
