package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import java.util.ArrayList;
import java.util.List;

/**
 * 空心圆环扇区触发几何（SystemUI 与预览共用）：
 * 图标沿半径 R 均匀排布，R 以内为取消区，R 以外按数量均分为 N 个角度扇区判定命中。
 */
public class RingSectorPacking {

    public static class Result {
        /** 图标中心坐标（按扇区角度顺序排列，第 i 个对应第 i 个扇区） */
        public final List<PointF> points;
        /** 图标中心所在圆半径（= 触发距离半径 R） */
        public final float ringRadius;
        /** 取消区半径（图标阵列内边界 = R - iconSize/2，圆内松手不触发） */
        public final float cancelRadius;
        /** 第一个图标的中心角（度，-90 = 正上方），扇区以它为中心展开 */
        public final float startAngleDeg;
        /** 扇区数量（= 图标数量） */
        public final int count;

        public Result(List<PointF> points, float ringRadius, float cancelRadius,
                      float startAngleDeg, int count) {
            this.points = points;
            this.ringRadius = ringRadius;
            this.cancelRadius = cancelRadius;
            this.startAngleDeg = startAngleDeg;
            this.count = count;
        }
    }

    /** 扇区触发模式支持的快捷方式数量上限（不含）：1 ~ 6 个支持扇区，7 个及以上回退常规空心圆环布局 */
    public static final int MAX_SECTOR_COUNT_EXCLUSIVE = 7;

    /** 计算扇区触发布局（1~6 个图标）的坐标与半径参数，数量为 0 时返回 null。 */
    public static Result calculate(int count, float cx, float cy,
                                   float regionRadius, float iconSize,
                                   float spacingOffset, float density) {
        if (count <= 0) return null;

        float d = density > 0f ? density : 1f;
        // 间距语义与空心圆环 / 蜂窝完全一致：图标大小 + 4dp 基础边距 + 紧凑度微调
        float spacing = Math.max(iconSize * 0.75f, iconSize + 4f * d + spacingOffset);

        // 图标中心圆半径：圆周上相邻图标弦长 >= spacing 的最小半径
        float minRingRadius;
        if (count == 1) {
            minRingRadius = iconSize * 1.15f;
        } else {
            minRingRadius = spacing / (2f * (float) Math.sin(Math.PI / count));
            minRingRadius = Math.max(minRingRadius, iconSize * 0.95f);
        }

        // 取最小防重叠半径与视界半径 62% 的较大者，兼顾中心取消区与外侧扇区空间
        float ringRadius = Math.max(minRingRadius, regionRadius * 0.62f);

        // 不超出圆形视界：图标外缘需收在视界内
        float maxRadius = regionRadius - iconSize * 0.5f - 3f * d;
        if (maxRadius > 0 && ringRadius > maxRadius) {
            ringRadius = maxRadius;
        }
        // 兜底：至少保证图标内边界为正
        ringRadius = Math.max(ringRadius, iconSize * 0.60f);

        // 取消区 = 图标阵列内边界（圆内松手不触发任何快捷方式）
        float cancelRadius = Math.max(0f, ringRadius - iconSize * 0.5f);

        // 第一个图标位于正上方（-90°），其余按 360/N 均分
        float startAngleDeg = -90f;
        float stepDeg = 360f / count;

        List<PointF> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double ang = Math.toRadians(startAngleDeg + i * stepDeg);
            float x = cx + ringRadius * (float) Math.cos(ang);
            float y = cy + ringRadius * (float) Math.sin(ang);
            points.add(new PointF(x, y));
        }

        return new Result(points, ringRadius, cancelRadius, startAngleDeg, count);
    }

    /** 判定当前触摸点对应的扇区索引；位于中心取消区时返回 -1。 */
    public static int findTouchedIndex(Result spec, float touchX, float touchY,
                                       float cx, float cy) {
        if (spec == null || spec.count <= 0) return -1;

        float dx = touchX - cx;
        float dy = touchY - cy;
        float dist = (float) Math.hypot(dx, dy);

        // 取消区：图标阵列围成的圆以内，松手返回不触发
        if (dist < spec.cancelRadius) return -1;

        if (spec.count == 1) return 0;

        float stepDeg = 360f / spec.count;
        float touchAngleDeg = (float) Math.toDegrees(Math.atan2(dy, dx));
        // 归一到 [0, 360) 相对第一个图标中心角的偏差，再四舍五入到最近的扇区中心
        float diff = (touchAngleDeg - spec.startAngleDeg) % 360f;
        if (diff < 0f) diff += 360f;
        int index = Math.round(diff / stepDeg) % spec.count;
        if (index < 0) index += spec.count;
        return index;
    }

    /** 返回第 index 个扇区左边界分隔线的起始角度（度），供绘制虚线时与命中判定对齐。 */
    public static float sectorBoundaryAngleDeg(Result spec, int index) {
        if (spec == null || spec.count <= 0) return 0f;
        float stepDeg = 360f / spec.count;
        return spec.startAngleDeg - stepDeg / 2f + index * stepDeg;
    }
}
