package io.github.qmryqmm.hyperopen.util;

/**
 * 气泡毛玻璃模糊与圆角几何单一数据源（纯数学实现，零系统依赖）。
 * 视图轮廓、光学层、位图裁切与 blur region 统一经由此处换算圆角。
 */
public final class BubbleBlurSpec {

    /** FOD 指纹中心在真实物理屏幕高度上的兜底比例，预览与 Compose 圆形底衬共用。 */
    public static final float FOD_CENTER_Y_RATIO = 0.795f;

    private BubbleBlurSpec() {
    }

    /** 判断气泡模糊是否启用：模糊半径有效且图标气泡材质开关开启。 */
    public static boolean isEnabled(float blurRadiusDp, boolean bubbleBgEnabled) {
        return blurRadiusDp > 0f && bubbleBgEnabled;
    }

    /** 统一圆角半径换算公式（本地未缩放 px）：cornerPercent=50 为正圆半宽，0 为直角。 */
    public static float cornerRadiusOfHalfSize(float halfSize, int cornerPercent) {
        int clampedPercent = Math.max(0, Math.min(50, cornerPercent));
        float r = halfSize * (clampedPercent / 50f);
        return Math.min(halfSize, Math.max(0f, r));
    }

    /** 计算按视图缩放倍率补偿后的模糊区域圆角半径（px），防止放大时圆角过小溢出。 */
    public static float scaledCornerRadiusPx(float viewMinSizePx, int cornerPercent, float scale) {
        float effectiveScale = Math.max(0.01f, scale);
        float baseCorner = cornerRadiusPx(viewMinSizePx, cornerPercent);
        float maxHalf = (viewMinSizePx / 2f) * effectiveScale;
        return Math.min(maxHalf, Math.max(0f, baseCorner * effectiveScale));
    }

    /** 计算视图本地几何空间的模糊贴片圆角半径（px），不预先乘以缩放倍率。 */
    public static float cornerRadiusPx(float viewMinSizePx, int cornerPercent) {
        return cornerRadiusOfHalfSize(viewMinSizePx / 2f, cornerPercent);
    }
}
