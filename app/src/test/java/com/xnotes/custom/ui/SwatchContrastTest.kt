package com.xnotes.custom.ui

import com.xnotes.core.model.Rgba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwatchContrastTest {

    private val pureBlack = Rgba(0, 0, 0, 255)
    private val oledBar = Rgba(0, 0, 0, 255)
    private val darkBar = Rgba(24, 24, 28, 255)
    private val pureWhite = Rgba(255, 255, 255, 255)
    private val lightBar = Rgba(245, 245, 247, 255)
    private val red = Rgba(229, 57, 53, 255)
    private val blue = Rgba(33, 150, 243, 255)

    @Test
    fun pureBlackOnOledAndDarkBarGetsHighContrastLightRingAndVisibleHairline() {
        for (surf in listOf(oledBar, darkBar)) {
            val ring = SwatchContrast.selectionRingColor(pureBlack, surf)
            val ratio = SwatchContrast.contrastRatio(ring, surf)
            assertTrue("Expected >= 10:1 ring contrast for black on dark/OLED, got $ratio", ratio >= 10.0)

            val border = SwatchContrast.discBorderColor(pureBlack, surf)
            assertEquals(255, border.r)
            assertTrue("Unselected black disc on dark bar must have strong hairline alpha", border.a >= 120)
        }
    }

    @Test
    fun pureWhiteOnWhiteAndLightBarGetsHighContrastDarkRingAndVisibleHairline() {
        for (surf in listOf(pureWhite, lightBar)) {
            val ring = SwatchContrast.selectionRingColor(pureWhite, surf)
            val ratio = SwatchContrast.contrastRatio(ring, surf)
            assertTrue("Expected >= 10:1 ring contrast for white on light bar, got $ratio", ratio >= 10.0)

            val border = SwatchContrast.discBorderColor(pureWhite, surf)
            assertEquals(0, border.r)
            assertTrue("Unselected white disc on light bar must have strong hairline alpha", border.a >= 100)
        }
    }

    @Test
    fun highContrastVibrantSwatchesKeepTheirOwnColorForSelectionRing() {
        assertEquals(red, SwatchContrast.selectionRingColor(red, oledBar))
        assertEquals(blue, SwatchContrast.selectionRingColor(blue, darkBar))
        assertEquals(pureBlack, SwatchContrast.selectionRingColor(pureBlack, pureWhite))
        assertEquals(pureWhite, SwatchContrast.selectionRingColor(pureWhite, oledBar))
    }

    @Test
    fun centerIndicatorAlwaysContrastsWithSwatchFill() {
        val onBlack = SwatchContrast.centerIndicatorColor(pureBlack)
        assertTrue(SwatchContrast.contrastRatio(onBlack, pureBlack) >= 15.0)

        val onWhite = SwatchContrast.centerIndicatorColor(pureWhite)
        assertTrue(SwatchContrast.contrastRatio(onWhite, pureWhite) >= 12.0)
    }
}
