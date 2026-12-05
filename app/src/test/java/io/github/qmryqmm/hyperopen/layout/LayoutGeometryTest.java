package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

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

            // First icon sits directly above center (-90 deg)
            assertEquals(500f, spec.points.get(0).x, 1e-2f);
            assertEquals(800f - spec.ringRadius, spec.points.get(0).y, 1e-2f);

            // Inside cancel zone -> -1
            assertEquals(-1, RingSectorPacking.findTouchedIndex(spec, 500f, 800f, 500f, 800f));
            assertEquals(-1, RingSectorPacking.findTouchedIndex(spec, 500f, 800f - spec.cancelRadius * 0.5f, 500f, 800f));

            // Far outside ring along each icon's ray -> hits exact sector index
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
}
