package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 验证文件夹保活区域（核心圆、子气泡迟滞下限、通道及扇区远距护航）判定逻辑。 */
public class FolderKeepAliveZoneTest {

    @Test
    public void parentCoreCircleMaintains155xReverseBuffer() {
        List<PointF> subs = Arrays.asList(new PointF(0f, -200f), new PointF(140f, -180f));
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                false, false, 0f, 0f
        );

        // 向子气泡反方向 (+Y) 移动：1.55 倍半径内保活，超出则关闭
        assertTrue(zone.isInCoreZone(0f, 150f));
        assertFalse(zone.shouldDismiss(0f, 150f));

        assertFalse(zone.isInCoreZone(0f, 165f));
        assertTrue(zone.shouldDismiss(0f, 165f));
    }

    @Test
    public void subBubbleHysteresisFloorProtectsSmallChildren() {
        List<PointF> subs = Collections.singletonList(new PointF(200f, 0f));
        // childIconSize=50（父图标 100 的 0.5 倍），下限为 max(1.15*100, 1.25*50) = 115f
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 50f,
                false, false, 0f, 0f
        );

        assertFalse(zone.shouldDismiss(310f, 0f)); // 距子气泡中心 110px，小于 115px 下限
        assertTrue(zone.shouldDismiss(320f, 0f));  // 距子气泡中心 120px，大于 115px 下限
    }

    @Test
    public void parentToChildAndAdjacentChildCorridorsKeepAlive() {
        List<PointF> subs = Arrays.asList(new PointF(-120f, -240f), new PointF(120f, -240f));
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                false, false, 0f, 0f
        );

        // (0,0) 与 (-120,-240) 连线中点
        assertFalse(zone.shouldDismiss(-60f, -120f));
        // 两子气泡桥接中点 (0,-240)（超出 155f 父圆与 125f 子圆范围，依赖通道保活）
        assertTrue(zone.isInCoreZone(0f, -240f));
        assertFalse(zone.shouldDismiss(0f, -240f));

        // 远离轴线点立即关闭
        assertTrue(zone.shouldDismiss(300f, 300f));
    }

    @Test
    public void sectorRemoteEscortApproachesSafelyThenDeactivates() {
        List<PointF> subs = Arrays.asList(new PointF(0f, -220f), new PointF(140f, -180f));
        // 初始触点位于扇区下方接近路径 (0, 320)，文件夹位于 (0, 0)
        FolderKeepAliveZone zone = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                true, true, 0f, 320f
        );

        // 沿接近通道向文件夹移动保持保活
        assertFalse(zone.shouldDismiss(0f, 260f));
        assertFalse(zone.shouldDismiss(0f, 190f));

        // 推进到 190f（余量 90 -> 上限 280）后大幅回撤至 y=310 触发关闭
        assertTrue(zone.shouldDismiss(0f, 310f));

        // 重建护航并测试横向偏离接近通道
        FolderKeepAliveZone offCorridor = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                true, true, 0f, 320f
        );
        assertTrue(offCorridor.shouldDismiss(160f, 260f));

        // 重建护航并测试进入核心区后关闭远距护航
        FolderKeepAliveZone enteredCore = new FolderKeepAliveZone(
                0f, 0f, subs,
                100f, 100f,
                true, true, 0f, 320f
        );
        assertFalse(enteredCore.shouldDismiss(0f, 0f)); // 进入核心区后关闭护航
        assertTrue(enteredCore.shouldDismiss(0f, 200f)); // 再次离开核心区立即关闭
    }

    @Test
    public void parentFolderHitUsesVoronoiArbitrationAndThreshold() {
        // 阈值内且比子气泡更近（或等距）时命中父文件夹
        assertTrue(FolderKeepAliveZone.isParentFolderHit(20f, 95f, 120f));
        assertTrue(FolderKeepAliveZone.isParentFolderHit(50f, 95f, 50f));
        // 子气泡更近时优先命中子气泡
        assertFalse(FolderKeepAliveZone.isParentFolderHit(60f, 95f, 45f));
        // 超出阈值或阈值非正时不命中父文件夹
        assertFalse(FolderKeepAliveZone.isParentFolderHit(95f, 95f, 150f));
        assertFalse(FolderKeepAliveZone.isParentFolderHit(10f, 0f, 150f));
    }

    @Test
    public void collapseArmsAfterSubBubbleHitOrExplicitArm() {
        List<PointF> subs = Collections.singletonList(new PointF(0f, -200f));
        FolderKeepAliveZone hitZone = new FolderKeepAliveZone(
                0f, 0f, subs, 100f, 100f, false, false, 0f, 0f
        );
        assertFalse(hitZone.isCollapseArmed());
        hitZone.onSubBubbleHit();
        assertTrue(hitZone.isCollapseArmed());

        FolderKeepAliveZone armZone = new FolderKeepAliveZone(
                0f, 0f, subs, 100f, 100f, false, false, 0f, 0f
        );
        assertFalse(armZone.isCollapseArmed());
        armZone.armCollapse();
        assertTrue(armZone.isCollapseArmed());
    }

    @Test
    public void hoverDelayReusesConfiguredDelayWith100MsFloor() {
        assertEquals(100L, FolderKeepAliveZone.resolveHoverDelayMs(0));
        assertEquals(100L, FolderKeepAliveZone.resolveHoverDelayMs(80));
        assertEquals(250L, FolderKeepAliveZone.resolveHoverDelayMs(250));
        assertEquals(600L, FolderKeepAliveZone.resolveHoverDelayMs(600));
    }
}
