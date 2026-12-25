package io.github.qmryqmm.hyperopen.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 验证鱼眼缩放曲线与气泡模糊圆角几何规格计算。 */
public class MathSpecsTest {

    @Test
    public void fisheyeScaleCurveAndFloor() {
        assertEquals(0f, FisheyeScale.cosineFactor(0f, 0f), 1e-5f);
        assertEquals(1f, FisheyeScale.cosineFactor(0f, 100f), 1e-5f);
        assertEquals(0f, FisheyeScale.cosineFactor(100f, 100f), 1e-5f);
        assertEquals((float) Math.cos(Math.PI / 4.0), FisheyeScale.cosineFactor(50f, 100f), 1e-4f);

        assertEquals(1.0f, FisheyeScale.peakScale(0.5f), 1e-5f);
        assertEquals(1.6f, FisheyeScale.peakScale(1.6f), 1e-5f);

        float atZero = FisheyeScale.scaleForDistance(0f, 100f, 1.8f);
        float atMid = FisheyeScale.scaleForDistance(50f, 100f, 1.8f);
        float atEdge = FisheyeScale.scaleForDistance(100f, 100f, 1.8f);
        assertEquals(1.8f, atZero, 1e-5f);
        assertTrue(atMid > 1.0f && atMid < 1.8f);
        assertEquals(1.0f, atEdge, 1e-5f);
    }

    @Test
    public void bubbleBlurSpecIsConsistentAcrossGeometry() {
        assertTrue(BubbleBlurSpec.isEnabled(25f, true));
        assertFalse(BubbleBlurSpec.isEnabled(0f, true));
        assertFalse(BubbleBlurSpec.isEnabled(25f, false));

        assertEquals(0f, BubbleBlurSpec.cornerRadiusOfHalfSize(60f, 0), 1e-5f);
        assertEquals(30f, BubbleBlurSpec.cornerRadiusOfHalfSize(60f, 25), 1e-5f);
        assertEquals(60f, BubbleBlurSpec.cornerRadiusOfHalfSize(60f, 50), 1e-5f);
        assertEquals(60f, BubbleBlurSpec.cornerRadiusOfHalfSize(60f, 99), 1e-5f);

        assertEquals(60f, BubbleBlurSpec.cornerRadiusPx(120f, 50), 1e-5f);
        assertEquals(90f, BubbleBlurSpec.scaledCornerRadiusPx(120f, 50, 1.5f), 1e-4f);
    }

    @Test
    public void bubbleTranslationZOrderingRespectsFolderLayerAndSelection() {
        float inactiveRoot = BubbleBlurSpec.computeTranslationZ(false, 1.0f, false);
        float unselectedRootMax = BubbleBlurSpec.computeTranslationZ(false, 2.0f, false);
        float selectedRootMin = BubbleBlurSpec.computeTranslationZ(false, 1.0f, true);

        float unselectedFolderIcon = BubbleBlurSpec.computeTranslationZ(true, 1.0f, false);
        float unselectedFolderMax = BubbleBlurSpec.computeTranslationZ(true, 2.0f, false);
        float selectedFolderMin = BubbleBlurSpec.computeTranslationZ(true, 1.0f, true);
        float selectedFolderMax = BubbleBlurSpec.computeTranslationZ(true, 2.0f, true);

        assertTrue(inactiveRoot < unselectedFolderIcon);
        assertTrue(unselectedRootMax < selectedRootMin);
        assertTrue(unselectedRootMax < unselectedFolderIcon);
        assertTrue(unselectedFolderMax < selectedFolderMin);
        assertTrue(selectedFolderMin < selectedFolderMax);
        assertEquals(BubbleBlurSpec.FOLDER_LAYER_BASE_Z, unselectedFolderIcon, 1e-5f);
        assertEquals(
                BubbleBlurSpec.FOLDER_LAYER_BASE_Z + BubbleBlurSpec.SELECTED_Z_BOOST,
                selectedFolderMin,
                1e-5f
        );
    }
}
