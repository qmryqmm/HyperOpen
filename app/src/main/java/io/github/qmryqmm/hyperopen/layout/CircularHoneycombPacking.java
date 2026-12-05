package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 圆形区域内的六边形蜂窝排布引擎，按距圆心由内向外填充图标。 */
public class CircularHoneycombPacking {

    public static class PackPoint {
        public PointF point;
        public float distFromCenter;

        public PackPoint(float x, float y, float dist) {
            this.point = new PointF(x, y);
            this.distFromCenter = dist;
        }
    }

    /** 在给定圆形区域内生成蜂窝网格坐标，按距圆心由近及远排序。 */
    public static List<PointF> calculatePoints(int count, float centerX, float centerY, float regionRadius, float iconSize, float spacingOffset, float density) {
        List<PackPoint> candidates = new ArrayList<>();
        float d = density > 0f ? density : 1f;

        // 间距：图标大小 + 4dp 基础边距 + 紧凑度微调（保底 0.75 * iconSize 防过度重叠）
        float spacing = Math.max(iconSize * 0.75f, iconSize + 4f * d + spacingOffset);
        float rowHeight = spacing * 0.8660254f; // 正六边形行高：spacing * √3 / 2

        // 计算最大排查网格步数
        int maxGrid = (int) Math.ceil(regionRadius / rowHeight) + 1;

        for (int r = -maxGrid; r <= maxGrid; r++) {
            float y = r * rowHeight;
            // 奇数行做半个周期的横向交错偏移，形成六边形蜂窝
            float xOffset = (r % 2 != 0) ? (spacing / 2f) : 0f;

            for (int c = -maxGrid; c <= maxGrid; c++) {
                float x = c * spacing + xOffset;
                float dist = (float) Math.hypot(x, y);

                // 几何判定：图标完全收敛在圆盘内部
                if (dist + iconSize / 2f <= regionRadius + 3f * d) {
                    candidates.add(new PackPoint(centerX + x, centerY + y, dist));
                }
            }
        }

        // 按距圆心欧氏距离升序排列，保证从圆心对称向外填充
        Collections.sort(candidates, new Comparator<PackPoint>() {
            @Override
            public int compare(PackPoint o1, PackPoint o2) {
                return Float.compare(o1.distFromCenter, o2.distFromCenter);
            }
        });

        List<PointF> result = new ArrayList<>();
        int take = Math.min(count, candidates.size());
        for (int i = 0; i < take; i++) {
            result.add(candidates.get(i).point);
        }

        return result;
    }
}
