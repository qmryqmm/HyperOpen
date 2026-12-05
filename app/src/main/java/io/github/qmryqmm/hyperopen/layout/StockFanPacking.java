package io.github.qmryqmm.hyperopen.layout;

import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * MIUI / HyperOS 系统原生指纹快捷扇形排布与扇区判定器（零系统私有类依赖）。
 * 复刻系统扇面坐标与 Path 差集 Region 判定，保证预览与 SystemUI 1:1 一致。
 */
public class StockFanPacking {

    public static class StockItemSpec {
        /** 图标中心点坐标 (展开后的静态位置) */
        public final PointF center;
        /** 图标自身的矩形区域 (以 center 为中心，长宽为 itemSize) */
        public final RectF itemRect;
        /** 对应的扇形多边形判定区域 (由大圆弧与小圆弧求差集构建) */
        public final Region region;
        /** 扇区中心角度（弧度制） */
        public final float angleRad;
        /** 扇区中心角度（角度制） */
        public final float angleDeg;
        /** 中心取消区小圆半径（px，小于该半径不命中任何扇区） */
        public final float smallRadius;
        /** 本扇区起始角（度） */
        public final float sectorStartDeg;
        /** 本扇区张角（度） */
        public final float sectorSweepDeg;

        public StockItemSpec(PointF center, RectF itemRect, Region region, float angleRad, float angleDeg) {
            this(center, itemRect, region, angleRad, angleDeg, 0f, angleDeg - 30f, 60f);
        }

        public StockItemSpec(PointF center, RectF itemRect, Region region, float angleRad, float angleDeg,
                             float smallRadius, float sectorStartDeg, float sectorSweepDeg) {
            this.center = center;
            this.itemRect = itemRect;
            this.region = region;
            this.angleRad = angleRad;
            this.angleDeg = angleDeg;
            this.smallRadius = smallRadius;
            this.sectorStartDeg = sectorStartDeg;
            this.sectorSweepDeg = sectorSweepDeg;
        }
    }

    /** 计算系统原生扇形布局及各图标的中心坐标、外接矩形与扇形判定 Region。 */
    public static List<StockItemSpec> calculate(int count, float fodX, float fodY, float itemRadius, float itemSize) {
        List<StockItemSpec> result = new ArrayList<>();
        if (count <= 0) return result;

        // 系统原生逻辑：
        // 5 个图标时，每个跨度 45 度；3 或 4 个图标时，每个跨度 60 度；其他数量按 180° / (count + 1) 或对称微调
        float angleStep;
        if (count == 5) {
            angleStep = 45.0f;
        } else if (count == 3 || count == 4) {
            angleStep = 60.0f;
        } else if (count <= 2) {
            angleStep = 60.0f;
        } else {
            // > 5 项：自动均分 180° 上半圆
            angleStep = 180.0f / (count + 1);
        }

        // 系统原生 bigRadius=400dp、smallRadius=62dp；此处放大 bigRadius 至全屏量级以保持全屏高度命中
        float bigRadius = Math.max(itemRadius * 4.0f, 2500f);
        float smallRadius = Math.max(itemSize * 0.45f, 50f);

        RectF bigArcRect = new RectF(fodX - bigRadius, fodY - bigRadius, fodX + bigRadius, fodY + bigRadius);
        RectF smallArcRect = new RectF(fodX - smallRadius, fodY - smallRadius, fodX + smallRadius, fodY + smallRadius);

        // Region 全局裁剪多边形边界（涵盖整个屏幕上半部分，即使滑到屏幕顶部依然命中）
        Region clipRegion = new Region(
            (int) (fodX - bigRadius),
            (int) (fodY - bigRadius),
            (int) (fodX + bigRadius),
            (int) (fodY + bigRadius)
        );

        // 以正上方 (-90°) 为对称轴计算起始角，再向左退半步长作为扇区边界起点
        float totalSpan = (count - 1) * angleStep;
        float startAngle = -180.0f + (180.0f - totalSpan) / 2.0f;
        // 扇区边界角度起点：左退半步长
        float regionStartAngle = -180.0f + (180.0f - count * angleStep) / 2.0f;

        float halfSize = itemSize / 2.0f;

        for (int i = 0; i < count; i++) {
            float curAngleDeg = startAngle + i * angleStep;
            float curAngleRad = (float) Math.toRadians(curAngleDeg);

            // 1. 图标中心坐标：以指纹为圆心极坐标计算
            float cx = fodX + itemRadius * (float) Math.cos(curAngleRad);
            float cy = fodY + itemRadius * (float) Math.sin(curAngleRad);
            PointF center = new PointF(cx, cy);

            RectF itemRect = new RectF(cx - halfSize, cy - halfSize, cx + halfSize, cy + halfSize);

            // 2. 扇形 Region 差集构建 (100% 还原系统原生 Path.arcTo + Path.op(DIFFERENCE))
            float sectorStartAngle = regionStartAngle + i * angleStep;
            Path outerPath = new Path();
            Path innerPath = new Path();

            outerPath.moveTo(fodX, fodY);
            innerPath.moveTo(fodX, fodY);

            outerPath.arcTo(bigArcRect, sectorStartAngle, angleStep, false);
            innerPath.arcTo(smallArcRect, sectorStartAngle, angleStep, false);

            outerPath.close();
            innerPath.close();

            outerPath.op(innerPath, Path.Op.DIFFERENCE);

            Region sectorRegion = new Region();
            sectorRegion.setPath(outerPath, clipRegion);

            result.add(new StockItemSpec(
                center, itemRect, sectorRegion, curAngleRad, curAngleDeg,
                smallRadius, sectorStartAngle, angleStep
            ));
        }

        return result;
    }

    /** 仅返回图标中心坐标列表，便于对接通用排布管道。 */
    public static List<PointF> calculatePoints(int count, float fodX, float fodY, float itemRadius, float itemSize) {
        List<StockItemSpec> specs = calculate(count, fodX, fodY, itemRadius, itemSize);
        List<PointF> pts = new ArrayList<>(specs.size());
        for (StockItemSpec spec : specs) {
            pts.add(spec.center);
        }
        return pts;
    }

    /** 根据手指坐标判定命中的扇区索引（优先 Region 判定，越界时用角度兜底），未命中返回 -1。 */
    public static int findTouchedIndex(List<StockItemSpec> specs, float x, float y, float fodX, float fodY) {
        if (specs == null || specs.isEmpty()) return -1;

        int ix = (int) x;
        int iy = (int) y;

        // 1. 优先使用系统原生 Region 差集判定（只要落在向外发散的扇区多边形内，即刻选中）
        for (int i = 0; i < specs.size(); i++) {
            StockItemSpec spec = specs.get(i);
            if (spec.region != null && spec.region.contains(ix, iy)) {
                return i;
            }
        }

        // 2. 角度射线判定（超出大圆弧 Region 边界时兜底，但严禁穿透小圆取消区与向下取消区）：
        // 必须满足 distFromFod >= smallRadius、dy <= 0（仅指纹上方半区）且角度落在扇面有效张角范围内。
        float dx = x - fodX;
        float dy = y - fodY;
        float distFromFod = (float) Math.hypot(dx, dy);
        float minValidRadius = specs.get(0).smallRadius;
        if (distFromFod >= minValidRadius && dy <= 0f) {
            float fanStartDeg = specs.get(0).sectorStartDeg;
            StockItemSpec lastSpec = specs.get(specs.size() - 1);
            float fanSweepDeg = (lastSpec.sectorStartDeg + lastSpec.sectorSweepDeg) - fanStartDeg;
            float touchAngleDeg = (float) Math.toDegrees(Math.atan2(dy, dx));
            float offsetFromFanStart = ((touchAngleDeg - fanStartDeg) % 360f + 360f) % 360f;
            if (offsetFromFanStart <= fanSweepDeg + 0.01f) {
                int bestIdx = -1;
                float minAngleDiff = Float.MAX_VALUE;
                for (int i = 0; i < specs.size(); i++) {
                    StockItemSpec spec = specs.get(i);
                    if (distFromFod < spec.smallRadius) continue;
                    float diff = Math.abs(touchAngleDeg - spec.angleDeg);
                    if (diff > 180f) diff = 360f - diff;
                    if (diff < minAngleDiff) {
                        minAngleDiff = diff;
                        bestIdx = i;
                    }
                }
                if (bestIdx >= 0) {
                    return bestIdx;
                }
            }
        }

        return -1;
    }
}
