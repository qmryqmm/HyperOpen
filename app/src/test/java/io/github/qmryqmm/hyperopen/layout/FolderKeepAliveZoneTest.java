package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FolderKeepAliveZoneTest {

    @Test
    public void parentCoreCircleMaintains155xReverseBuffer() {
        List<PointF> subs = Arrays.asList(new PointF(0f, -200f), new PointF(140f, -180f));
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                false, false, 0f, 0f
        );

        // Moving opposite to sub-bubbles (+Y): within 1.55x keeps alive, outside dismisses
        assertTrue(zone.isInCoreZone(0f, 150f));
        assertFalse(zone.shouldDismiss(0f, 150f));

        assertFalse(zone.isInCoreZone(0f, 165f));
        assertTrue(zone.shouldDismiss(0f, 165f));
    }

    @Test
    public void subBubbleHysteresisFloorProtectsSmallChildren() {
        List<PointF> subs = Collections.singletonList(new PointF(200f, 0f));
        // childIconSize = 50 (0.5x parent=100) -> floor is max(1.15 * 100, 1.25 * 50) = 115f
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 50f,
                false, false, 0f, 0f
        );

        assertFalse(zone.shouldDismiss(310f, 0f)); // 110px past sub center < 115px floor
        assertTrue(zone.shouldDismiss(320f, 0f));  // 120px past sub center > 115px floor
    }

    @Test
    public void parentToChildAndAdjacentChildCorridorsKeepAlive() {
        List<PointF> subs = Arrays.asList(new PointF(-120f, -240f), new PointF(120f, -240f));
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                false, false, 0f, 0f
        );

        // Midpoint between (0,0) and (-120,-240)
        assertFalse(zone.shouldDismiss(-60f, -120f));
        // Bridge midpoint between the two sub-bubbles at (0,-240) (beyond 155f parent circle & 125f sub circles)
        assertTrue(zone.isInCoreZone(0f, -240f));
        assertFalse(zone.shouldDismiss(0f, -240f));

        // Far off-axis point dismisses immediately
        assertTrue(zone.shouldDismiss(300f, 300f));
    }

    @Test
    public void sectorRemoteEscortApproachesSafelyThenDeactivates() {
        List<PointF> subs = Arrays.asList(new PointF(0f, -220f), new PointF(140f, -180f));
        // Origin touch is far down along sector approach at (0, 320) while folder is at (0, 0)
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                true, true, 0f, 320f
        );

        // Moving closer toward folder along corridor stays alive
        assertFalse(zone.shouldDismiss(0f, 260f));
        assertFalse(zone.shouldDismiss(0f, 190f));

        // After advancing to 190f (margin 90 -> maxAllowed = 280), pulling back far (y=310) dismisses
        assertTrue(zone.shouldDismiss(0f, 310f));

        // Re-create escort and test stepping sideways out of approach corridor
        FolderKeepAliveZone offCorridor = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                true, true, 0f, 320f
        );
        assertTrue(offCorridor.shouldDismiss(160f, 260f));

        // Re-create escort and test onSubBubbleHit / entering core deactivates remote escort
        FolderKeepAliveZone enteredCore = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                true, true, 0f, 320f
        );
        assertFalse(enteredCore.shouldDismiss(0f, 0f)); // entered core -> escort turns off
        assertTrue(enteredCore.shouldDismiss(0f, 200f)); // back outside core -> dismisses immediately
    }
}
