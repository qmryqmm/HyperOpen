package io.github.qmryqmm.hyperopen.view;

import android.graphics.Insets;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;

import java.util.List;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.layout.HoneycombWatchLens;
import io.github.qmryqmm.hyperopen.layout.RingSectorPacking;
import io.github.qmryqmm.hyperopen.layout.StockFanPacking;
import io.github.qmryqmm.hyperopen.util.FisheyeScale;

/**
 * 真机容器 (CustomHyperOpenContainer) 与应用内预览 (HyperOpenPreviewView) 共用的交互计算助手，
 * 统一封装扇区鱼眼、距离鱼眼、一级命中裁决及文件夹屏幕安全区计算。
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
            // 命中项锁定峰值，防止扇区内手指距图标中心较远时按距离衰减抵消 maxScale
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

    /** 在给定气泡集合中查找欧氏距离最近的一项，并将最小距离写入 outMinDistance[0] */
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
     * 裁决一级气泡的悬停命中模式（空心圆环扇区 / 原生系统扇区 / 经典距离鱼眼），
     * 同步刷新鱼眼缩放、透明度与扇区高亮，并返回最终选中气泡（未命中返回 null）。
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
     * Apple Watch 球面透镜交互应用：平移所有目标气泡并按距固定视界圆心的距离计算缩放、径向压缩、边缘渐隐与中心命中。
     * selectionEnabled=false 时仅渲染球面透镜姿态，不激活中心选中高亮与透明度衰减。
     */
    public static CircularBubbleView applyWatchLens(
            List<CircularBubbleView> targets,
            float panX,
            float panY,
            float centerX,
            float centerY,
            float regionRadiusPx,
            float iconSizePx,
            float spacingPx,
            float influenceRadiusPx,
            HyperOpenConfig cfg,
            boolean selectionEnabled,
            HoneycombWatchLens.BubblePose reusablePose) {
        return applyWatchLens(
                targets, panX, panY, centerX, centerY,
                regionRadiusPx, iconSizePx, spacingPx, influenceRadiusPx,
                cfg, selectionEnabled, reusablePose,
                1f, centerX, centerY, null, 1f
        );
    }

    /**
     * Apple Watch 球面透镜交互应用（支持根气泡从文件夹弹出时的实时混合过渡 emergeProgress: 0f -> 1f）。
     */
    public static CircularBubbleView applyWatchLens(
            List<CircularBubbleView> targets,
            float panX,
            float panY,
            float centerX,
            float centerY,
            float regionRadiusPx,
            float iconSizePx,
            float spacingPx,
            float influenceRadiusPx,
            HyperOpenConfig cfg,
            boolean selectionEnabled,
            HoneycombWatchLens.BubblePose reusablePose,
            float emergeProgress,
            float emergeOriginX,
            float emergeOriginY,
            CircularBubbleView emergeAnchorBubble,
            float emergeAnchorStartScale) {
        if (targets == null || cfg == null) return null;
        HoneycombWatchLens.BubblePose pose = reusablePose != null ? reusablePose : new HoneycombWatchLens.BubblePose();

        boolean blending = emergeAnchorBubble != null || Math.abs(emergeProgress - 1f) > 0.0005f;
        float posScaleT = Math.max(0f, emergeProgress);
        float alphaT = Math.max(0f, Math.min(1f, emergeProgress));

        float probeX = centerX - panX;
        float probeY = centerY - panY;
        float[] minDistOut = new float[1];
        CircularBubbleView closest = findNearestBubble(targets, probeX, probeY, minDistOut);
        float minDistance = minDistOut[0];
        float hitThreshold = HoneycombWatchLens.hitThresholdPx(iconSizePx, spacingPx);
        float effectiveRadiusPx = Math.max(influenceRadiusPx, hitThreshold);

        float focusFactor = 0f;
        if (selectionEnabled && closest != null && minDistance < effectiveRadiusPx) {
            focusFactor = (minDistance < hitThreshold)
                ? 1.0f
                : FisheyeScale.cosineFactor(minDistance, effectiveRadiusPx);
        }
        float otherAlpha = cfg.iconAlpha + (cfg.fisheyeOtherAlpha - cfg.iconAlpha) * focusFactor;

        for (int i = 0, n = targets.size(); i < n; i++) {
            CircularBubbleView b = targets.get(i);
            HoneycombWatchLens.computePose(
                b.targetX, b.targetY,
                panX, panY,
                centerX, centerY,
                regionRadiusPx, iconSizePx,
                influenceRadiusPx, cfg.maxScale,
                pose
            );
            float curX = pose.visualX;
            float curY = pose.visualY;
            float curScale = pose.scale;
            float curAlpha = pose.edgeAlpha;
            boolean curVisible = pose.visible;

            if (blending) {
                if (b == emergeAnchorBubble) {
                    curX = emergeOriginX + (pose.visualX - emergeOriginX) * posScaleT;
                    curY = emergeOriginY + (pose.visualY - emergeOriginY) * posScaleT;
                    curScale = Math.max(0.1f, emergeAnchorStartScale + (pose.scale - emergeAnchorStartScale) * posScaleT);
                    curAlpha = pose.edgeAlpha;
                    curVisible = pose.visible || alphaT < 0.9f;
                } else if (!pose.visible) {
                    curAlpha = 0f;
                    curVisible = false;
                } else {
                    curX = emergeOriginX + (pose.visualX - emergeOriginX) * posScaleT;
                    curY = emergeOriginY + (pose.visualY - emergeOriginY) * posScaleT;
                    curScale = Math.max(0.1f, 0.15f + (pose.scale - 0.15f) * posScaleT);
                    curAlpha = pose.edgeAlpha * alphaT;
                    curVisible = curAlpha > HoneycombWatchLens.VISIBLE_ALPHA_EPSILON;
                }
            }

            b.cancelExternalAnimationForDirectTransform();
            boolean wasInvisible = (b.getVisibility() != View.VISIBLE);
            b.setTranslationX(curX - b.targetX);
            b.setTranslationY(curY - b.targetY);
            b.applyScale(curScale);

            float currentAlpha;
            if (selectionEnabled && b == closest && minDistance < effectiveRadiusPx) {
                float alphaFactor = (minDistance < hitThreshold)
                    ? 1.0f
                    : FisheyeScale.cosineFactor(minDistance, effectiveRadiusPx);
                currentAlpha = cfg.iconAlpha + (cfg.fisheyeZoomAlpha - cfg.iconAlpha) * alphaFactor;
            } else {
                currentAlpha = otherAlpha;
            }
            b.setIconAlpha(currentAlpha);
            b.setAlpha(curAlpha);
            if (curVisible) {
                if (wasInvisible) {
                    b.setVisibility(View.VISIBLE);
                    b.ensureBlurAndRefreshBackground();
                }
            } else if (!wasInvisible) {
                b.setVisibility(View.INVISIBLE);
            }
        }
        return (selectionEnabled && closest != null && minDistance < hitThreshold) ? closest : null;
    }

    /** 计算子气泡展开时的屏幕安全区 [left, top, right, bottom]，兼顾系统栏与刘海/挖孔屏 */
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
