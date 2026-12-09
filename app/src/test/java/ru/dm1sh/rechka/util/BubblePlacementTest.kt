package ru.dm1sh.rechka.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubblePlacementTest {
    @Test fun viewSizeIncludesTheMeasuredHalo() {
        assertEquals(56, BubblePlacement.discSizePx(1f, 1f))
        assertEquals(89, BubblePlacement.viewSizePx(1f, 1f))
        assertEquals(168, BubblePlacement.discSizePx(3f, 1f))
        assertEquals(268, BubblePlacement.viewSizePx(3f, 1f))
        assertEquals(376, BubblePlacement.viewSizePx(3f, 1.4f))
    }

    @Test fun normalPhoneRangeReachesTheCenterInsteadOfStoppingAt24Dp() {
        val screen = BubbleScreen(widthPx = 1080, density = 3f)
        assertEquals(406, BubblePlacement.centerMarginPx(screen, 1f, fromLeft = true))
        assertEquals(136, BubblePlacement.maxMarginDp(screen, 1f, fromLeft = true))
        assertEquals(136, BubblePlacement.maxMarginDp(screen, 1f, fromLeft = false))
        assertFalse(BubblePlacement.isAtCenter(screen, 1f, true, 132, false))
        assertTrue(BubblePlacement.isAtCenter(screen, 1f, true, 136, false))
        assertTrue(BubblePlacement.isAtCenter(screen, 1f, false, 136, false))
    }

    @Test fun endpointIsOnTheGridAndReachesCenterForDifferentScreensAndSizes() {
        val screens = listOf(
            BubbleScreen(320, 1f),
            BubbleScreen(720, 2f, leftInsetPx = 24),
            BubbleScreen(1081, 3f, rightInsetPx = 60),
            BubbleScreen(2400, 2.5f, leftInsetPx = 80, rightInsetPx = 40),
            BubbleScreen(300, 3.5f), // The view can be wider than the display.
        )
        for (screen in screens) for (scale in listOf(0.7f, 1f, 1.4f)) for (fromLeft in listOf(true, false)) {
            val max = BubblePlacement.maxMarginDp(screen, scale, fromLeft)
            val center = BubblePlacement.centerMarginPx(screen, scale, fromLeft)
            assertTrue(max >= 0)
            assertEquals(0, (max - BubblePlacement.MIN_MARGIN_DP) % BubblePlacement.MARGIN_STEP_DP)
            assertTrue(BubblePlacement.isAtCenter(screen, scale, fromLeft, max, false))
            if (center > 0) {
                assertFalse(BubblePlacement.isAtCenter(screen, scale, fromLeft, max - 4, false))
            }
        }
    }

    @Test fun endpointUsesTheSamePixelRoundingAsTheOverlay() {
        val screen = BubbleScreen(6747, 0.95f, leftInsetPx = 13, rightInsetPx = 107)
        assertEquals(3211, BubblePlacement.centerMarginPx(screen, 1.3f, fromLeft = false))
        assertEquals(3380, BubblePlacement.maxMarginDp(screen, 1.3f, fromLeft = false))
        assertFalse(BubblePlacement.isAtCenter(screen, 1.3f, false, 3376, false))
        assertTrue(BubblePlacement.isAtCenter(screen, 1.3f, false, 3380, false))
    }

    @Test fun sideInsetsChangeTheDistanceButBothSidesStillReachPhysicalCenter() {
        val screen = BubbleScreen(1080, 3f, rightInsetPx = 60)
        assertEquals(136, BubblePlacement.maxMarginDp(screen, 1f, fromLeft = true))
        assertEquals(116, BubblePlacement.maxMarginDp(screen, 1f, fromLeft = false))
        assertFalse(BubblePlacement.isAtCenter(screen, 1f, true, 116, false))
        assertTrue(BubblePlacement.isAtCenter(screen, 1f, false, 116, false))
    }

    @Test fun legacyMarginsArePreservedAndNewLargerMarginsAreNotCapped() {
        for (margin in -12..24 step 4) assertEquals(margin, BubblePlacement.snapMarginDp(margin))
        assertEquals(-12, BubblePlacement.snapMarginDp(Int.MIN_VALUE))
        assertEquals(-8, BubblePlacement.snapMarginDp(-10))
        assertEquals(24, BubblePlacement.snapMarginDp(25))
        assertEquals(28, BubblePlacement.snapMarginDp(26))
        assertEquals(160, BubblePlacement.snapMarginDp(160))
        assertEquals(2_147_483_644, BubblePlacement.snapMarginDp(Int.MAX_VALUE))
        assertFalse(BubblePlacement.isAtCenter(BubbleScreen(1080, 3f), 1f, false, 24, false))
    }

    @Test fun selectedCenterSurvivesWidthSizeAndSideChanges() {
        for (screen in listOf(BubbleScreen(720, 2f), BubbleScreen(1600, 2f, rightInsetPx = 48))) {
            for (scale in listOf(0.7f, 1f, 1.4f)) for (fromLeft in listOf(true, false)) {
                assertTrue(BubblePlacement.isAtCenter(screen, scale, fromLeft, 4, centerSelected = true))
                val translation = BubblePlacement.previewTranslationPx(
                    screen, scale, fromLeft, 4, true, previewWidthPx = 600, previewViewWidthPx = 180,
                )
                assertEquals(if (fromLeft) 210f else -210f, translation, 0.001f)
            }
        }
    }

    @Test fun absoluteMarginIsTemporarilyClampedWithoutLosingItsValue() {
        val wide = BubbleScreen(720, 2f)
        val narrow = BubbleScreen(550, 2f)
        val savedMargin = 120
        assertFalse(BubblePlacement.isAtCenter(wide, 1f, true, savedMargin, false))
        assertTrue(BubblePlacement.isAtCenter(narrow, 1f, true, savedMargin, false))
        assertFalse(BubblePlacement.isAtCenter(wide, 1f, true, savedMargin, false))
        assertEquals(120, BubblePlacement.snapMarginDp(savedMargin))
    }

    @Test fun previewMirrorsRealPositionAndRespectsInsets() {
        val screen = BubbleScreen(1080, 3f, rightInsetPx = 60)
        val width = BubblePlacement.viewSizePx(3f, 1f)
        assertEquals(72f, BubblePlacement.previewTranslationPx(screen, 1f, true, 24, false, 1080, width), 0.001f)
        assertEquals(-132f, BubblePlacement.previewTranslationPx(screen, 1f, false, 24, false, 1080, width), 0.001f)
        assertEquals(-36f, BubblePlacement.previewTranslationPx(screen, 1f, true, -12, false, 1080, width), 0.001f)
        assertEquals(226f, BubblePlacement.previewTranslationPx(screen, 1f, true, 136, true, 720, width), 0.001f)
        assertEquals(-226f, BubblePlacement.previewTranslationPx(screen, 1f, false, 116, true, 720, width), 0.001f)
    }

    @Test fun oversizedViewStillCentersInNarrowPreview() {
        val screen = BubbleScreen(300, 3.5f)
        assertEquals(-34f, BubblePlacement.previewTranslationPx(screen, 1.4f, true, 0, true, 200, 268), 0.001f)
        assertEquals(34f, BubblePlacement.previewTranslationPx(screen, 1.4f, false, 0, true, 200, 268), 0.001f)
    }
}
