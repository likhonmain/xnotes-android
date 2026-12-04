package com.xnotes.custom.pdfinsert

/**
 * Where newly inserted PDF or whole-image page(s) are placed inside the open document.
 */
enum class PageInsertPosition {
    /** Before the first content page (index 0, or index 1 if a cover occupies page 0). */
    BEGINNING,

    /** Immediately after a specific 1-based page number (`1..pageCount`). */
    AFTER_PAGE,

    /** Appended at the very end of the document (`pageCount`). */
    END,
}

/**
 * Source type chosen in the Insert Pages modal.
 */
enum class PageInsertKind {
    PDF,
    IMAGE,
}

/**
 * Pure placement & geometry helpers for inserting PDFs or images as whole pages into an existing
 * document. Kept pure-JVM so unit tests verify every boundary condition directly.
 */
object PageInsertMath {

    /** Default A4 width in PostScript points (210 mm = 595.28 pt) when no reference page exists. */
    const val DEFAULT_PAGE_WIDTH_PTS = 595.2756f

    /** Minimum & maximum PDF page extents (pt) so extreme images never produce degenerate pages. */
    const val MIN_PAGE_PTS = 72f
    const val MAX_PAGE_WIDTH_PTS = 2400f
    const val MAX_PAGE_HEIGHT_PTS = 4800f

    /**
     * Resolves a user-selected [position] (and 1-based [afterPageOneBased] when
     * [PageInsertPosition.AFTER_PAGE]) into the exact 0-based insertion index in `doc.pages`.
     *
     * - [PageInsertPosition.BEGINNING]: `0` on normal notes & PDFs (or `1` when page 0 is a
     *   dedicated cover page, preserving XNotes' cover-at-index-0 invariant).
     * - [PageInsertPosition.AFTER_PAGE]: `afterPageOneBased.coerceIn(1, pageCount)` so "After
     *   page 1" lands at index `1` (right after page 1) and "After page N" lands at index `N`.
     * - [PageInsertPosition.END]: `pageCount`.
     */
    fun resolveInsertIndex(
        position: PageInsertPosition,
        afterPageOneBased: Int,
        pageCount: Int,
        hasCover: Boolean = false,
    ): Int {
        val count = pageCount.coerceAtLeast(0)
        if (count == 0) return 0
        return when (position) {
            PageInsertPosition.BEGINNING -> if (hasCover) 1.coerceAtMost(count) else 0
            PageInsertPosition.AFTER_PAGE -> afterPageOneBased.coerceIn(1, count)
            PageInsertPosition.END -> count
        }
    }

    /**
     * Computes `(widthPts, heightPts)` for a whole-page PDF page wrapping an EXIF-oriented image
     * of size `[imgW] × [imgH]`, matching [refWidthPts] (the surrounding document's page width)
     * while preserving exact image aspect ratio without stretching or cropping.
     */
    fun computeImagePagePoints(
        imgW: Int,
        imgH: Int,
        refWidthPts: Float = DEFAULT_PAGE_WIDTH_PTS,
    ): Pair<Float, Float> {
        val safeRefW = if (refWidthPts.isFinite() && refWidthPts > 0f) {
            refWidthPts.coerceIn(MIN_PAGE_PTS * 2f, MAX_PAGE_WIDTH_PTS)
        } else {
            DEFAULT_PAGE_WIDTH_PTS
        }
        if (imgW <= 0 || imgH <= 0) {
            // Fallback to A4 portrait aspect if image size is unavailable
            return safeRefW to (safeRefW * (297f / 210f))
        }
        val aspect = imgH.toDouble() / imgW.toDouble()
        var w = safeRefW.toDouble()
        var h = w * aspect
        if (h > MAX_PAGE_HEIGHT_PTS) {
            h = MAX_PAGE_HEIGHT_PTS.toDouble()
            w = (h / aspect).coerceIn(MIN_PAGE_PTS.toDouble(), MAX_PAGE_WIDTH_PTS.toDouble())
        } else if (h < MIN_PAGE_PTS) {
            h = MIN_PAGE_PTS.toDouble()
            w = (h / aspect).coerceIn(MIN_PAGE_PTS.toDouble(), MAX_PAGE_WIDTH_PTS.toDouble())
        }
        return w.toFloat() to h.toFloat()
    }
}
