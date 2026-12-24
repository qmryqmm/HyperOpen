package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import java.util.List;

import io.github.qmryqmm.hyperopen.util.FisheyeScale;

/**
 * Apple Watch 球面蜂窝表盘透镜数学模型（SystemUI 与预览共用）。
 * 以固定视界圆心为选中靶点，将平移后的网格坐标映射为带中心放大、径向压缩、边缘缩放与渐隐的视觉姿态。
 */
public final class HoneycombWatchLens {

    /** 手指移动与面板平移的跟手倍率 */
    public static final float PAN_GAIN = 1.2f;
    /** 展开后激活中心选中的最小手指滑动距离（dp），防止原地松手误触 */
    public static final float ACTIVATION_SLOP_DP = 10f;
    /** 边缘缩放最小值 */
    public static final float MIN_EDGE_SCALE = 0.20f;
    /** 越界软回弹阻尼跨度相对于视界半径的比例 */
    public static final float DAMPING_SPAN_RATIO = 0.65f;
    /** 边缘渐隐低于此值时视为不可见（避免离屏模糊残留） */
    public static final float VISIBLE_ALPHA_EPSILON = 0.01f;

    private HoneycombWatchLens() {}

    /** 面板可平移的软边界（以面板位移 panX/panY 表示） */
    public static final class PanBounds {
        public final float minPanX;
        public final float maxPanX;
        public final float minPanY;
        public final float maxPanY;

        public PanBounds(float minPanX, float maxPanX, float minPanY, float maxPanY) {
            this.minPanX = minPanX;
            this.maxPanX = maxPanX;
            this.minPanY = minPanY;
            this.maxPanY = maxPanY;
        }
    }

    /** 单个气泡经球面透镜投影后的复用输出姿态（避免 240Hz 触摸帧分配） */
    public static final class BubblePose {
        public float visualX;
        public float visualY;
        public float scale;
        public float edgeAlpha;
        public boolean visible;
    }

    /** 计算使点集任意一项均可拖至圆心（含外扩取消余量）的软边界。 */
    public static PanBounds computePanBounds(List<PointF> points, float centerX, float centerY, float extraMarginPx) {
        float margin = Math.max(0f, extraMarginPx);
        if (points == null || points.isEmpty()) {
            return new PanBounds(-margin, margin, -margin, margin);
        }
        float minRelX = Float.MAX_VALUE;
        float maxRelX = -Float.MAX_VALUE;
        float minRelY = Float.MAX_VALUE;
        float maxRelY = -Float.MAX_VALUE;
        for (int i = 0, n = points.size(); i < n; i++) {
            PointF pt = points.get(i);
            if (pt == null) continue;
            float rx = pt.x - centerX;
            float ry = pt.y - centerY;
            if (rx < minRelX) minRelX = rx;
            if (rx > maxRelX) maxRelX = rx;
            if (ry < minRelY) minRelY = ry;
            if (ry > maxRelY) maxRelY = ry;
        }
        if (minRelX > maxRelX) {
            return new PanBounds(-margin, margin, -margin, margin);
        }
        return new PanBounds(
                -maxRelX - margin,
                -minRelX + margin,
                -maxRelY - margin,
                -minRelY + margin
        );
    }

    /** 双曲阻尼软钳制：区间内 1:1 线性响应，越界后平滑渐近衰减。 */
    public static float softClamp(float value, float min, float max, float dampSpan) {
        if (dampSpan <= 1e-3f) {
            return clamp(value, min, max);
        }
        if (value < min) {
            float over = min - value;
            return min - (over * dampSpan) / (over + dampSpan);
        }
        if (value > max) {
            float over = value - max;
            return max + (over * dampSpan) / (over + dampSpan);
        }
        return value;
    }

    /** 中心选中靶点命中阈值。 */
    public static float hitThresholdPx(float iconSizePx, float spacingPx) {
        return Math.max(iconSizePx * 0.62f, spacingPx * 0.56f);
    }

    /**
     * 计算气泡在 Apple Watch 球面透镜下的视觉坐标、综合缩放倍率与边缘渐隐透明度。
     * @param out 复用的输出结构体
     */
    public static void computePose(
            float targetX,
            float targetY,
            float panX,
            float panY,
            float centerX,
            float centerY,
            float regionRadiusPx,
            float iconSizePx,
            float influenceRadiusPx,
            float maxScale,
            BubblePose out) {
        if (out == null) return;
        float rawDx = (targetX + panX) - centerX;
        float rawDy = (targetY + panY) - centerY;
        float rawDist = (float) Math.hypot(rawDx, rawDy);

        float safeIcon = Math.max(1f, iconSizePx);
        float r = Math.max(safeIcon * 0.75f, regionRadiusPx);
        float fadeStart = Math.max(safeIcon * 0.45f, r * 0.52f);
        float fadeEnd = r + safeIcon * 0.45f;
        float scaleSpan = Math.max(1f, fadeEnd - fadeStart);

        float u = clamp((rawDist - fadeStart) / scaleSpan, 0f, 1f);
        float smoothU = u * u * (3f - 2f * u);
        float edgeScale = 1.0f - (1.0f - MIN_EDGE_SCALE) * smoothU;

        float visualDist;
        if (rawDist <= fadeStart) {
            visualDist = rawDist;
        } else {
            float maxVisualDist = Math.max(fadeStart + 1f, r - safeIcon * 0.10f);
            float ratio = clamp((maxVisualDist - fadeStart) / scaleSpan, 0.15f, 1.0f);
            if (rawDist >= fadeEnd) {
                visualDist = maxVisualDist;
            } else {
                float compressed = ratio * (1.0f - (float) Math.pow(1.0f - u, 1.0f / ratio));
                visualDist = fadeStart + scaleSpan * compressed;
            }
        }

        if (rawDist > 1e-4f) {
            float posRatio = visualDist / rawDist;
            out.visualX = centerX + rawDx * posRatio;
            out.visualY = centerY + rawDy * posRatio;
        } else {
            out.visualX = centerX;
            out.visualY = centerY;
        }

        float effInfluence = Math.max(influenceRadiusPx, safeIcon * 0.85f);
        float centerScale = FisheyeScale.scaleForDistance(rawDist, effInfluence, maxScale);
        out.scale = centerScale * edgeScale;

        float alphaStart = Math.max(fadeStart, r * 0.84f);
        float alphaSpan = Math.max(1f, fadeEnd - alphaStart);
        float ua = clamp((rawDist - alphaStart) / alphaSpan, 0f, 1f);
        out.edgeAlpha = 1.0f - ua * ua * (3f - 2f * ua);
        out.visible = out.edgeAlpha > VISIBLE_ALPHA_EPSILON;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
