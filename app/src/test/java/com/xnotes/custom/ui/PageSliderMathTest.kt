package com.xnotes.custom.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSliderMathTest {

    @Test
    fun canScrubHidesOnUnscrollableSinglePageAndShowsForMultiPageOrZoomed() {
        assertFalse(PageSliderMath.canScrub(0.0, 0.0, verticalScroll = true, pageCount = 0))
        assertFalse(PageSliderMath.canScrub(-40.0, -40.0, verticalScroll = true, pageCount = 1))
        assertTrue(PageSliderMath.canScrub(-40.0, 420.0, verticalScroll = true, pageCount = 1))
        assertTrue(PageSliderMath.canScrub(0.0, 0.0, verticalScroll = false, pageCount = 3))
        assertTrue(PageSliderMath.canScrub(0.0, 5000.0, verticalScroll = true, pageCount = 10))
    }

    @Test
    fun verticalScrollFractionAndTargetRoundTripWithNegativeToolbarInset() {
        val minY = -64.0
        val maxY = 3936.0 // span = 4000.0
        assertEquals(0f, PageSliderMath.scrollFraction(-64.0, minY, maxY, true, 0, 5), 1e-5f)
        assertEquals(0.25f, PageSliderMath.scrollFraction(936.0, minY, maxY, true, 1, 5), 1e-5f)
        assertEquals(1f, PageSliderMath.scrollFraction(3936.0, minY, maxY, true, 4, 5), 1e-5f)

        assertEquals(-64.0, PageSliderMath.scrollYForFraction(0f, minY, maxY), 1e-6)
        assertEquals(1936.0, PageSliderMath.scrollYForFraction(0.5f, minY, maxY), 1e-6)
        assertEquals(3936.0, PageSliderMath.scrollYForFraction(1f, minY, maxY), 1e-6)
        // Clamps out-of-range fractions cleanly
        assertEquals(-64.0, PageSliderMath.scrollYForFraction(-0.4f, minY, maxY), 1e-6)
        assertEquals(3936.0, PageSliderMath.scrollYForFraction(1.8f, minY, maxY), 1e-6)
    }

    @Test
    fun paginatedHorizontalModeMapsPageIndexCleanly() {
        assertEquals(0f, PageSliderMath.scrollFraction(0.0, 0.0, 0.0, verticalScroll = false, pageIndex = 0, pageCount = 5), 1e-5f)
        assertEquals(0.5f, PageSliderMath.scrollFraction(0.0, 0.0, 0.0, verticalScroll = false, pageIndex = 2, pageCount = 5), 1e-5f)
        assertEquals(1f, PageSliderMath.scrollFraction(0.0, 0.0, 0.0, verticalScroll = false, pageIndex = 4, pageCount = 5), 1e-5f)

        assertEquals(0, PageSliderMath.pageIndexForFraction(0f, 5))
        assertEquals(2, PageSliderMath.pageIndexForFraction(0.5f, 5))
        assertEquals(4, PageSliderMath.pageIndexForFraction(1f, 5))
        assertEquals(0, PageSliderMath.pageIndexForFraction(0.9f, 1))
    }

    @Test
    fun trackOffsetAndFractionAreExactInverses() {
        val trackH = 800f
        val thumbH = 64f
        for (f in listOf(0f, 0.15f, 0.5f, 0.82f, 1f)) {
            val top = PageSliderMath.thumbTopOffsetPx(f, trackH, thumbH)
            val center = top + thumbH / 2f
            val back = PageSliderMath.fractionFromTrackY(center, trackH, thumbH)
            assertEquals(f, back, 1e-5f)
        }
        // Safe on degenerate track height
        assertEquals(0f, PageSliderMath.thumbTopOffsetPx(0.5f, 0f, thumbH), 1e-5f)
    }
}
