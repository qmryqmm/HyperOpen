package io.github.qmryqmm.hyperopen.util;

/**
 * 鱼眼缩放动力学纯数学实现（SystemUI 与预览共用）。
 * 命中图标锁定峰值 maxScale，邻近图标按余弦衰减公式 1 + (maxScale - 1) * cosineFactor 平滑缩放。
 */
public final class FisheyeScale {

    private FisheyeScale() {
    }

    /** 计算余弦衰减系数：距离 0 返回 1.0，达到或超过 radiusPx 返回 0.0。 */
    public static float cosineFactor(float distancePx, float radiusPx) {
        if (radiusPx <= 0f) return 0f;
        if (distancePx <= 0f) return 1f;
        if (distancePx >= radiusPx) return 0f;
        return (float) Math.cos((distancePx / radiusPx) * (Math.PI / 2.0));
    }

    /** 按图标到手指的距离计算邻近图标的鱼眼放大倍率。 */
    public static float scaleForDistance(float distancePx, float radiusPx, float maxScale) {
        float peak = peakScale(maxScale);
        if (peak <= 1.0f) return 1.0f;
        return 1.0f + (peak - 1.0f) * cosineFactor(distancePx, radiusPx);
    }

    /** 返回命中图标锁定的鱼眼峰值倍率（低于 1.0 时兜底为 1.0）。 */
    public static float peakScale(float maxScale) {
        // 低于 1.0 没有放大语义，兜底为不放大，避免图标被缩小
        return maxScale < 1.0f ? 1.0f : maxScale;
    }
}
