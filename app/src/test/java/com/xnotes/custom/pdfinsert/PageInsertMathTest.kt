package com.xnotes.custom.pdfinsert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageInsertMathTest {

    @Test
    fun resolveInsertIndexHandlesBeginningAfterPageAndEnd() {
        // Normal 10-page PDF (no cover)
        assertEquals(0, PageInsertMath.resolveInsertIndex(PageInsertPosition.BEGINNING, 1, pageCount = 10, hasCover = false))
        assertEquals(1, PageInsertMath.resolveInsertIndex(PageInsertPosition.AFTER_PAGE, 1, pageCount = 10, hasCover = false))
        assertEquals(4, PageInsertMath.resolveInsertIndex(PageInsertPosition.AFTER_PAGE, 4, pageCount = 10, hasCover = false))
        assertEquals(10, PageInsertMath.resolveInsertIndex(PageInsertPosition.AFTER_PAGE, 10, pageCount = 10, hasCover = false))
        assertEquals(10, PageInsertMath.resolveInsertIndex(PageInsertPosition.END, 1, pageCount = 10, hasCover = false))

        // Out-of-bounds AFTER_PAGE clamps cleanly to [1..pageCount]
        assertEquals(1, PageInsertMath.resolveInsertIndex(PageInsertPosition.AFTER_PAGE, 0, pageCount = 10, hasCover = false))
        assertEquals(1, PageInsertMath.resolveInsertIndex(PageInsertPosition.AFTER_PAGE, -5, pageCount = 10, hasCover = false))
        assertEquals(10, PageInsertMath.resolveInsertIndex(PageInsertPosition.AFTER_PAGE, 99, pageCount = 10, hasCover = false))

        // Note with cover on page 0 keeps cover first even on BEGINNING
        assertEquals(1, PageInsertMath.resolveInsertIndex(PageInsertPosition.BEGINNING, 1, pageCount = 5, hasCover = true))
        assertEquals(1, PageInsertMath.resolveInsertIndex(PageInsertPosition.BEGINNING, 1, pageCount = 1, hasCover = true))
        assertEquals(5, PageInsertMath.resolveInsertIndex(PageInsertPosition.END, 1, pageCount = 5, hasCover = true))

        // Empty document
        assertEquals(0, PageInsertMath.resolveInsertIndex(PageInsertPosition.BEGINNING, 1, pageCount = 0, hasCover = false))
        assertEquals(0, PageInsertMath.resolveInsertIndex(PageInsertPosition.END, 1, pageCount = 0, hasCover = false))
    }

    @Test
    fun computeImagePagePointsPreservesAspectRatioAndMatchesReferenceWidth() {
        // Standard A4 reference width (595.28 pt), portrait 3:4 photo
        val (pw, ph) = PageInsertMath.computeImagePagePoints(imgW = 1500, imgH = 2000, refWidthPts = 595.2756f)
        assertEquals(595.2756f, pw, 0.01f)
        assertEquals(595.2756f * (2000f / 1500f), ph, 0.1f)

        // Landscape 16:9 slide matches surrounding page width without stretching
        val (lw, lh) = PageInsertMath.computeImagePagePoints(imgW = 1920, imgH = 1080, refWidthPts = 612f)
        assertEquals(612f, lw, 0.01f)
        assertEquals(612f * (1080f / 1920f), lh, 0.1f)

        // Extreme tall panorama clamps height and scales width proportionally so aspect ratio stays intact
        val (tw, th) = PageInsertMath.computeImagePagePoints(imgW = 500, imgH = 10000, refWidthPts = 600f)
        assertEquals(PageInsertMath.MAX_PAGE_HEIGHT_PTS, th, 0.01f)
        assertEquals(th * (500f / 10000f), tw, 1.0f)

        // Extreme wide banner clamps height floor without collapsing to 0
        val (bw, bh) = PageInsertMath.computeImagePagePoints(imgW = 10000, imgH = 200, refWidthPts = 600f)
        assertTrue(bh >= PageInsertMath.MIN_PAGE_PTS)
        assertTrue(bw in PageInsertMath.MIN_PAGE_PTS..PageInsertMath.MAX_PAGE_WIDTH_PTS)

        // Invalid dimensions fall back to clean A4 portrait aspect
        val (fw, fh) = PageInsertMath.computeImagePagePoints(imgW = 0, imgH = -10, refWidthPts = Float.NaN)
        assertEquals(PageInsertMath.DEFAULT_PAGE_WIDTH_PTS, fw, 0.01f)
        assertEquals(PageInsertMath.DEFAULT_PAGE_WIDTH_PTS * (297f / 210f), fh, 0.5f)
    }
}
