package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.util.FolderChildAnimator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 验证扇区圆环、蜂窝、空心环、弧形扇面及文件夹子项排版的几何与容量计算。 */
public class LayoutGeometryTest {

    @Test
    public void ringSectorPackingGeometryAndHitDetection() {
        assertNull(RingSectorPacking.calculate(0, 500f, 800f, 300f, 120f, 0f, 3f));

        for (int count = 1; count <= 6; count++) {
            RingSectorPacking.Result spec = RingSectorPacking.calculate(
                    count, 500f, 800f, 320f, 100f, 0f, 3f
            );
            assertNotNull(spec);
            assertEquals(count, spec.points.size());
            assertEquals(-90f, spec.startAngleDeg, 1e-4f);

            // 首个图标位于圆心正上方 (-90 度)
            assertEquals(500f, spec.points.get(0).x, 1e-2f);
            assertEquals(800f - spec.ringRadius, spec.points.get(0).y, 1e-2f);

            // 取消区内部返回 -1
            assertEquals(-1, RingSectorPacking.findTouchedIndex(spec, 500f, 800f, 500f, 800f));
            assertEquals(-1, RingSectorPacking.findTouchedIndex(spec, 500f, 800f - spec.cancelRadius * 0.5f, 500f, 800f));

            // 沿各图标射线向外延伸至环外，命中对应扇区索引
            for (int i = 0; i < count; i++) {
                PointF p = spec.points.get(i);
                float dx = p.x - 500f;
                float dy = p.y - 800f;
                float farX = 500f + dx * 1.8f;
                float farY = 800f + dy * 1.8f;
                assertEquals(i, RingSectorPacking.findTouchedIndex(spec, farX, farY, 500f, 800f));
            }
        }
    }

    @Test
    public void honeycombHollowRingArcAndCapacityConstraints() {
        assertTrue(CircularHoneycombPacking.calculatePoints(0, 0f, 0f, 300f, 100f, 0f, 3f).isEmpty());
        assertTrue(HollowRingPacking.calculatePoints(0, 0f, 0f, 300f, 100f, 0f, 3f).isEmpty());
        assertTrue(ArcFanPacking.calculatePoints(0, 0f, 0f, 300f, 100f, 0f, 3f).isEmpty());

        List<PointF> hc = CircularHoneycombPacking.calculatePoints(7, 500f, 500f, 330f, 100f, 10f, 3f);
        assertEquals(7, hc.size());

        List<PointF> hr = HollowRingPacking.calculatePoints(6, 500f, 500f, 330f, 100f, 10f, 3f);
        assertEquals(6, hr.size());

        List<PointF> arc = ArcFanPacking.calculatePoints(9, 500f, 500f, 330f, 100f, 10f, 3f);
        assertEquals(9, arc.size());
        for (PointF p : arc) {
            assertTrue(Float.isFinite(p.x) && Float.isFinite(p.y));
        }

        int capHc = LayoutCapacity.maxFeasibleCount(HyperOpenConfig.LAYOUT_HONEYCOMB, 330f, 100f, 10f, 3f);
        int capRing = LayoutCapacity.maxFeasibleCount(HyperOpenConfig.LAYOUT_RING, 330f, 100f, 10f, 3f);
        int capArc = LayoutCapacity.maxFeasibleCount(HyperOpenConfig.LAYOUT_ARC, 330f, 100f, 10f, 3f);
        int capStock = LayoutCapacity.maxFeasibleCount(HyperOpenConfig.LAYOUT_SYSTEM_STOCK, 330f, 100f, 10f, 3f);

        assertTrue(capHc >= 1 && capHc <= LayoutCapacity.MAX_VISIBLE);
        assertTrue(capRing >= 1 && capRing <= LayoutCapacity.MAX_VISIBLE);
        assertEquals(LayoutCapacity.MAX_VISIBLE, capArc);
        assertEquals(LayoutCapacity.MAX_VISIBLE, capStock);
    }

    @Test
    public void folderChildPackingClampsToSafeBoundsAndPermutesOrder() {
        float safeLeft = 60f;
        float safeTop = 120f;
        float safeRight = 1020f;
        float safeBottom = 2100f;
        float iconSize = 120f;
        int[] modes = {
                FolderChildPacking.DIRECTION_OUTWARD,
                FolderChildPacking.DIRECTION_INWARD,
                FolderChildPacking.DIRECTION_UP,
                FolderChildPacking.DIRECTION_DOWN,
                FolderChildPacking.DIRECTION_LEFT,
                FolderChildPacking.DIRECTION_RIGHT,
                FolderChildPacking.DIRECTION_CUSTOM
        };

        for (int mode : modes) {
            FolderChildPacking.Result res = FolderChildPacking.calculate(
                    5,
                    110f, 300f,
                    540f, 1800f,
                    safeLeft, safeTop, safeRight, safeBottom,
                    iconSize, 8f * 3f, 3f,
                    1.2f, mode, 45f,
                    FolderChildPacking.ORDER_OUTWARD
            );
            assertEquals(5, res.points.size());
            assertEquals(5, res.animationOrder.size());

            Set<Integer> seen = new HashSet<>(res.animationOrder);
            assertEquals(5, seen.size());
            for (int i = 0; i < 5; i++) {
                assertTrue(seen.contains(i));
            }

            float half = iconSize / 2f;
            for (PointF p : res.points) {
                assertTrue("x out of safe bounds: " + p.x, p.x >= safeLeft + half - 1e-2f && p.x <= safeRight - half + 1e-2f);
                assertTrue("y out of safe bounds: " + p.y, p.y >= safeTop + half - 1e-2f && p.y <= safeBottom - half + 1e-2f);
            }
        }
    }

    @Test
    public void unboundedHoneycombFolderRingAndWatchLensMath() {
        float cx = 500f;
        float cy = 800f;
        float density = 3f;
        float iconSize = 180f;
        float spacingOffset = 15f;
        float spacing = CircularHoneycombPacking.spacingPx(iconSize, spacingOffset, density);

        assertTrue(CircularHoneycombPacking.calculateUnboundedPoints(0, cx, cy, iconSize, spacingOffset, density).isEmpty());
        List<PointF> unbounded = CircularHoneycombPacking.calculateUnboundedPoints(25, cx, cy, iconSize, spacingOffset, density);
        assertEquals(25, unbounded.size());
        assertEquals(cx, unbounded.get(0).x, 1e-2f);
        assertEquals(cy, unbounded.get(0).y, 1e-2f);
        // 第一环 6 个点均位于距圆心约 spacing 处
        for (int i = 1; i <= 6; i++) {
            float d = (float) Math.hypot(unbounded.get(i).x - cx, unbounded.get(i).y - cy);
            assertEquals(spacing, d, 1.0f);
        }

        // 文件夹蜂窝排布跳过中心 0 号槽
        assertTrue(CircularHoneycombPacking.calculateFolderHoneycombPoints(0, cx, cy, iconSize, spacingOffset, density).isEmpty());
        List<PointF> folderRing = CircularHoneycombPacking.calculateFolderHoneycombPoints(6, cx, cy, iconSize, spacingOffset, density);
        assertEquals(6, folderRing.size());
        for (PointF p : folderRing) {
            float d = (float) Math.hypot(p.x - cx, p.y - cy);
            assertEquals(spacing, d, 1.0f);
        }

        // 平移模式容量不因视界圆半径小而受限
        assertEquals(
                LayoutCapacity.MAX_VISIBLE,
                LayoutCapacity.maxFeasibleCount(HyperOpenConfig.LAYOUT_HONEYCOMB, true, 120f, iconSize, spacingOffset, density)
        );
        assertTrue(
                LayoutCapacity.maxFeasibleCount(HyperOpenConfig.LAYOUT_HONEYCOMB, false, 120f, iconSize, spacingOffset, density)
                        < LayoutCapacity.MAX_VISIBLE
        );

        // 球面透镜：中心放大满倍率、向外单调且压缩在圆盘内、超出 fadeEnd 不可见
        float regionRadius = 330f;
        float influenceRadius = 210f;
        float maxScale = 1.6f;
        HoneycombWatchLens.BubblePose centerPose = new HoneycombWatchLens.BubblePose();
        HoneycombWatchLens.computePose(cx, cy, 0f, 0f, cx, cy, regionRadius, iconSize, influenceRadius, maxScale, centerPose);
        assertEquals(cx, centerPose.visualX, 1e-2f);
        assertEquals(cy, centerPose.visualY, 1e-2f);
        assertEquals(maxScale, centerPose.scale, 1e-3f);
        assertEquals(1f, centerPose.edgeAlpha, 1e-4f);
        assertTrue(centerPose.visible);

        HoneycombWatchLens.BubblePose prevPose = centerPose;
        float prevVisualDist = 0f;
        for (int dist = 60; dist <= 480; dist += 60) {
            HoneycombWatchLens.BubblePose p = new HoneycombWatchLens.BubblePose();
            HoneycombWatchLens.computePose(cx + dist, cy, 0f, 0f, cx, cy, regionRadius, iconSize, influenceRadius, maxScale, p);
            float visualDist = (float) Math.hypot(p.visualX - cx, p.visualY - cy);
            assertTrue("visualDist should be non-decreasing", visualDist >= prevVisualDist - 1e-3f);
            assertTrue("visualDist should stay compressed inside R", visualDist <= regionRadius);
            assertTrue("scale should decay toward rim", p.scale <= prevPose.scale + 1e-3f);
            prevVisualDist = visualDist;
            prevPose = p;
        }
        assertTrue("rim scale should approach MIN_EDGE_SCALE", prevPose.scale <= HoneycombWatchLens.MIN_EDGE_SCALE + 0.05f);
        assertTrue("beyond fadeEnd should fade invisible", !prevPose.visible && prevPose.edgeAlpha <= HoneycombWatchLens.VISIBLE_ALPHA_EPSILON);

        // softClamp 区间内线性、区间外单调阻尼
        assertEquals(50f, HoneycombWatchLens.softClamp(50f, -100f, 100f, 80f), 1e-4f);
        float over1 = HoneycombWatchLens.softClamp(150f, -100f, 100f, 80f);
        float over2 = HoneycombWatchLens.softClamp(500f, -100f, 100f, 80f);
        assertTrue(over1 > 100f && over1 < 150f);
        assertTrue(over2 > over1 && over2 < 180f);
        float under1 = HoneycombWatchLens.softClamp(-150f, -100f, 100f, 80f);
        float under2 = HoneycombWatchLens.softClamp(-500f, -100f, 100f, 80f);
        assertTrue(under1 < -100f && under1 > -150f);
        assertTrue(under2 < under1 && under2 > -180f);
    }

    @Test
    public void watchFolderSpringAndSqueezeBounds() {
        float[] peaks = {1.0f, 1.3f, 1.6f, 2.0f};
        for (float peak : peaks) {
            float squeeze = FolderChildAnimator.watchFolderSqueezeScale(peak);
            assertTrue("squeeze must be < peak for " + peak + ", got " + squeeze, squeeze < peak);
            assertTrue("squeeze must be in [0.5, 0.85] for " + peak + ", got " + squeeze,
                    squeeze >= 0.5f && squeeze <= 0.85f);
        }

        assertEquals(0f, FolderChildAnimator.evalWatchSpring(0f, 0.48f, 1.25f), 1e-6f);
        assertEquals(1f, FolderChildAnimator.evalWatchSpring(1f, 0.48f, 1.25f), 1e-6f);

        float maxVal = Float.NEGATIVE_INFINITY;
        float minAfterPeak = Float.POSITIVE_INFINITY;
        boolean seenPeak = false;
        int steps = 200;
        for (int i = 1; i < steps; i++) {
            float t = i / (float) steps;
            float v = FolderChildAnimator.evalWatchSpring(t, 0.48f, 1.25f);
            if (v > maxVal) {
                maxVal = v;
            }
            if (maxVal > 1.10f) {
                seenPeak = true;
            }
            if (seenPeak && v < minAfterPeak) {
                minAfterPeak = v;
            }
        }
        assertTrue("spring peak should overshoot > 1.10f, got " + maxVal, maxVal > 1.10f);
        assertTrue("spring should rebound < 0.99f after peak, got " + minAfterPeak, minAfterPeak < 0.99f);
    }
}
