package io.github.qmryqmm.hyperopen.view;

import android.graphics.Insets;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;

import java.util.List;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.layout.RingSectorPacking;
import io.github.qmryqmm.hyperopen.layout.StockFanPacking;
import io.github.qmryqmm.hyperopen.util.FisheyeScale;

/**
 * 真机 SystemUI 容器 ({@link CustomHyperOpenContainer}) 与应用内整体预览
 * ({@link io.github.qmryqmm.hyperopen.ui.HyperOpenPreviewView}) 共用的交互计算助手：
 * 统一封装扇区鱼眼、距离鱼眼、一级命中裁决及文件夹屏幕安全区计算，确保锁屏实机与预览 1:1 对齐。
 */
public final class BubbleInteractionHelper {

    private BubbleInteractionHelper() {}

    /**
     * 扇区式命中（空心圆环扇区 / 系统原生 Region 扇形）的鱼眼缩放与透明度应用。
     * 未命中任何扇区（手指在中心取消区）时全部回到 1.0x 与常态透明度。
     */
    public static void applySectorFisheye(
            List<CircularBubbleView> bubbles,
            float touchX,
            float touchY,
            CircularBubbleView closest,
            float influenceRadiusPx,
            HyperOpenConfig cfg) {
        if (bubbles == null || cfg == null) return;
        if (closest == null) {
            for (int i = 0, n = bubbles.size(); i < n; i++) {
                CircularBubbleView b = bubbles.get(i);
                b.applyScale(1.0f);
                b.setIconAlpha(cfg.iconAlpha);
            }
            return;
        }

        float maxScale = FisheyeScale.peakScale(cfg.maxScale);
        for (int i = 0, n = bubbles.size(); i < n; i++) {
            CircularBubbleView b = bubbles.get(i);
            float dist = (float) Math.hypot(touchX - b.targetX, touchY - b.targetY);
            // 命中项锁定峰值：扇区内手指可能离图标中心很远，按距离衰减会抵消 maxScale
            float scale = (b == closest)
                ? maxScale
                : FisheyeScale.scaleForDistance(dist, influenceRadiusPx, cfg.maxScale);
            b.applyScale(scale);

            if (b == closest) {
                b.setIconAlpha(cfg.fisheyeZoomAlpha);
            } else {
                float factor = FisheyeScale.cosineFactor(dist, influenceRadiusPx);
                b.setIconAlpha(cfg.iconAlpha + (cfg.fisheyeOtherAlpha - cfg.iconAlpha) * factor);
            }
        }
    }

    /**
     * 经典连续余弦鱼眼：缩放与透明度完全由各气泡中心到手指的距离决定。
     * 一级气泡与文件夹二级子气泡共用同一套曲线与透明度插值逻辑。
     */
    public static void applyDistanceFisheye(
            List<CircularBubbleView> targets,
            float touchX,
            float touchY,
            CircularBubbleView closest,
            float minDistance,
            float influenceRadiusPx,
            float hitDistanceThreshold,
            HyperOpenConfig cfg) {
        if (targets == null || cfg == null) return;
        float effectiveRadiusPx = Math.max(influenceRadiusPx, hitDistanceThreshold);
        float focusFactor = 0f;
        if (closest != null && minDistance < effectiveRadiusPx) {
            focusFactor = (minDistance < hitDistanceThreshold)
                ? 1.0f
                : FisheyeScale.cosineFactor(minDistance, effectiveRadiusPx);
        }
        float otherAlpha = cfg.iconAlpha + (cfg.fisheyeOtherAlpha - cfg.iconAlpha) * focusFactor;

        for (int i = 0, n = targets.size(); i < n; i++) {
            CircularBubbleView b = targets.get(i);
            float dx = touchX - b.targetX;
            float dy = touchY - b.targetY;
            float dist = (float) Math.hypot(dx, dy);

            float scale = FisheyeScale.scaleForDistance(dist, influenceRadiusPx, cfg.maxScale);
            float currentAlpha;
            if (b == closest && dist < effectiveRadiusPx) {
                float alphaFactor = (dist < hitDistanceThreshold)
                    ? 1.0f
                    : FisheyeScale.cosineFactor(dist, effectiveRadiusPx);
                currentAlpha = cfg.iconAlpha + (cfg.fisheyeZoomAlpha - cfg.iconAlpha) * alphaFactor;
            } else {
                currentAlpha = otherAlpha;
            }
            b.applyScale(scale);
            b.setIconAlpha(currentAlpha);
        }
    }

    /**
     * 在给定气泡集合中查找欧氏距离最近的一项，并把最小距离写入 {@code outMinDistance[0]}。
     */
    public static CircularBubbleView findNearestBubble(
            List<CircularBubbleView> targets,
            float touchX,
            float touchY,
            float[] outMinDistance) {
        CircularBubbleView closest = null;
        float minDistance = Float.MAX_VALUE;
        if (targets != null) {
            for (int i = 0, n = targets.size(); i < n; i++) {
                CircularBubbleView b = targets.get(i);
                float dist = (float) Math.hypot(touchX - b.targetX, touchY - b.targetY);
                if (dist < minDistance) {
                    minDistance = dist;
                    closest = b;
                }
            }
        }
        if (outMinDistance != null && outMinDistance.length > 0) {
            outMinDistance[0] = minDistance;
        }
        return closest;
    }

    /**
     * 统一裁决一级气泡的三种互斥悬停命中模式（空心圆环扇区 / 原生系统扇区 / 经典距离鱼眼），
     * 同步刷新鱼眼缩放、透明度与扇区高亮，并返回最终有效选中的气泡（未命中返回 null）。
     */
    public static CircularBubbleView evaluateRootHover(
            List<CircularBubbleView> bubbles,
            float touchX,
            float touchY,
            float fodCenterX,
            float fodCenterY,
            float regionCenterY,
            float influenceRadiusPx,
            float hitDistanceThreshold,
            HyperOpenConfig cfg,
            RingSectorPacking.Result ringSectorSpec,
            List<StockFanPacking.StockItemSpec> stockSpecs,
            SectorOverlayView sectorOverlay) {
        if (bubbles == null || cfg == null) {
            if (sectorOverlay != null) {
                sectorOverlay.setHighlight(-1, 0, false);
            }
            return null;
        }

        boolean useRingSector = ringSectorSpec != null
            && cfg.layoutStyle == HyperOpenConfig.LAYOUT_RING
            && cfg.ringSectorMode;
        boolean useStockRegion = !useRingSector
            && cfg.layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK
            && cfg.stockSystemRegion
            && stockSpecs != null
            && !stockSpecs.isEmpty();

        CircularBubbleView closest = null;
        if (useRingSector) {
            int hitIndex = RingSectorPacking.findTouchedIndex(
                ringSectorSpec, touchX, touchY, fodCenterX, regionCenterY
            );
            if (hitIndex >= 0 && hitIndex < bubbles.size()) {
                closest = bubbles.get(hitIndex);
            }
            applySectorFisheye(bubbles, touchX, touchY, closest, influenceRadiusPx, cfg);
            if (sectorOverlay != null) {
                int hlIdx = (closest != null) ? bubbles.indexOf(closest) : -1;
                int hlCol = (closest != null) ? closest.item.resolveIconPrimaryColor() : 0;
                sectorOverlay.setHighlight(hlIdx, hlCol, cfg.sectorHighlightEnabled);
            }
            return closest;
        }

        if (sectorOverlay != null) {
            sectorOverlay.setHighlight(-1, 0, false);
        }

        if (useStockRegion) {
            int hitIndex = StockFanPacking.findTouchedIndex(stockSpecs, touchX, touchY, fodCenterX, fodCenterY);
            if (hitIndex >= 0 && hitIndex < bubbles.size()) {
                closest = bubbles.get(hitIndex);
            }
            applySectorFisheye(bubbles, touchX, touchY, closest, influenceRadiusPx, cfg);
            return closest;
        }

        float[] minDistOut = new float[1];
        closest = findNearestBubble(bubbles, touchX, touchY, minDistOut);
        float minDistance = minDistOut[0];
        applyDistanceFisheye(
            bubbles, touchX, touchY, closest, minDistance,
            influenceRadiusPx, hitDistanceThreshold, cfg
        );
        return (closest != null && minDistance < hitDistanceThreshold) ? closest : null;
    }

    /**
     * 计算子气泡展开时的屏幕安全边框 [left, top, right, bottom]，兼顾状态栏、导航栏与刘海/挖孔屏安全区。
     */
    @SuppressWarnings("deprecation")
    public static float[] computeFolderSafeBounds(View hostView, float marginPx) {
        float w = hostView != null ? hostView.getWidth() : 0f;
        float h = hostView != null ? hostView.getHeight() : 0f;
        float left = marginPx;
        float top = marginPx;
        float right = w - marginPx;
        float bottom = h - marginPx;
        WindowInsets insets = hostView != null ? hostView.getRootWindowInsets() : null;
        if (insets != null) {
            Insets systemInsets = insets.getSystemWindowInsets();
            left = Math.max(left, systemInsets.left);
            top = Math.max(top, systemInsets.top);
            right = Math.min(right, w - systemInsets.right);
            bottom = Math.min(bottom, h - systemInsets.bottom);
            DisplayCutout cutout = insets.getDisplayCutout();
            if (cutout != null) {
                left = Math.max(left, cutout.getSafeInsetLeft());
                top = Math.max(top, cutout.getSafeInsetTop());
                right = Math.min(right, w - cutout.getSafeInsetRight());
                bottom = Math.min(bottom, h - cutout.getSafeInsetBottom());
            }
        }
        return new float[]{left, top, right, bottom};
    }
}
