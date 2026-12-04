package com.xnotes.custom.floating

import androidx.compose.ui.geometry.Offset
import com.xnotes.canvas.CanvasState
import com.xnotes.canvas.InitialView
import com.xnotes.canvas.ViewOverrides
import com.xnotes.core.FakeSurfaceFactory
import com.xnotes.core.model.Document
import com.xnotes.platform.JsonStore
import com.xnotes.platform.ViewStateStore
import com.xnotes.ui.theme.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FloatingWindowStateTest {

    // --- resolveSplitDropZone ---

    @Test
    fun splitDropZoneLandscapeResolvesLeftRightAndCenterFloatingPocket() {
        val w = 1600f
        val h = 1000f

        // Generous left & right halves
        assertEquals(SplitDropZone.LEFT, resolveSplitDropZone(Offset(200f, 500f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.LEFT, resolveSplitDropZone(Offset(580f, 500f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.RIGHT, resolveSplitDropZone(Offset(1400f, 500f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.RIGHT, resolveSplitDropZone(Offset(1020f, 500f), w, h, isLandscape = true))

        // Centered floating pocket (x in 38%..62%, y in 28%..72%)
        assertEquals(SplitDropZone.FLOATING, resolveSplitDropZone(Offset(800f, 500f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.FLOATING, resolveSplitDropZone(Offset(608f, 280f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.FLOATING, resolveSplitDropZone(Offset(992f, 720f), w, h, isLandscape = true))

        // Above & below the floating pocket still cleanly fall into LEFT / RIGHT
        assertEquals(SplitDropZone.LEFT, resolveSplitDropZone(Offset(700f, 150f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.RIGHT, resolveSplitDropZone(Offset(900f, 150f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.LEFT, resolveSplitDropZone(Offset(700f, 880f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.RIGHT, resolveSplitDropZone(Offset(900f, 880f), w, h, isLandscape = true))
    }

    @Test
    fun splitDropZonePortraitResolvesTopBottomAndCenterFloatingPocket() {
        val w = 1000f
        val h = 1600f

        // Top half -> LEFT (first pane), bottom half -> RIGHT (second pane)
        assertEquals(SplitDropZone.LEFT, resolveSplitDropZone(Offset(500f, 250f), w, h, isLandscape = false))
        assertEquals(SplitDropZone.RIGHT, resolveSplitDropZone(Offset(500f, 1350f), w, h, isLandscape = false))

        // Centered floating pocket (x in 35%..65%, y in 38%..62%)
        assertEquals(SplitDropZone.FLOATING, resolveSplitDropZone(Offset(500f, 800f), w, h, isLandscape = false))
        assertEquals(SplitDropZone.FLOATING, resolveSplitDropZone(Offset(350f, 608f), w, h, isLandscape = false))
        assertEquals(SplitDropZone.FLOATING, resolveSplitDropZone(Offset(650f, 992f), w, h, isLandscape = false))

        // Left & right of the floating pocket fall into top (LEFT) or bottom (RIGHT)
        assertEquals(SplitDropZone.LEFT, resolveSplitDropZone(Offset(150f, 700f), w, h, isLandscape = false))
        assertEquals(SplitDropZone.RIGHT, resolveSplitDropZone(Offset(850f, 900f), w, h, isLandscape = false))
    }

    @Test
    fun splitDropZoneReturnsNoneOutsideContainerOrInvalidDimensions() {
        val w = 1200f
        val h = 800f

        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(-1f, 400f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(400f, -1f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(1200.5f, 400f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(400f, 800.5f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(100f, 100f), 0f, h, isLandscape = true))
        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(100f, 100f), w, -10f, isLandscape = false))
        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(Float.NaN, 100f), w, h, isLandscape = true))
        assertEquals(SplitDropZone.NONE, resolveSplitDropZone(Offset(100f, Float.POSITIVE_INFINITY), w, h, isLandscape = true))
    }

    // --- defaultRect & clampRect ---

    @Test
    fun defaultRectProducesSensibleLandscapeAndPortraitCardsNearTopRight() {
        val land = defaultRect(viewportW = 2000f, viewportH = 1200f, density = 2f)
        assertEquals(880f, land.widthPx, 2f) // 44% of 2000
        assertEquals(660f, land.heightPx, 2f) // 55% of 1200
        assertTrue("Expected card positioned near right half", land.xPx > 1000f)
        assertTrue("Expected right margin inside viewport", land.rightPx < 2000f)
        assertTrue("Expected non-negative top margin", land.yPx >= 32f)

        val port = defaultRect(viewportW = 1080f, viewportH = 1920f, density = 2f)
        assertEquals(842.4f, port.widthPx, 2f) // 78% of 1080
        assertEquals(883.2f, port.heightPx, 2f) // 46% of 1920
        assertTrue(port.xPx >= 0f && port.rightPx <= 1080f)
        assertTrue(port.yPx >= 0f && port.bottomPx <= 1920f)
    }

    @Test
    fun clampRectHandlesOversizedUndersizedAndOffscreenEdges() {
        val vw = 1600f
        val vh = 1000f
        val minW = 240f
        val minH = 220f
        val keep = 72f

        // Oversized dimensions clamp to 95% of viewport
        val oversized = clampRect(
            FloatingWindowRect(10f, 10f, 5000f, 4000f),
            vw, vh, minW, minH, keep,
        )
        assertEquals(vw * 0.95f, oversized.widthPx, 0.01f)
        assertEquals(vh * 0.95f, oversized.heightPx, 0.01f)

        // Undersized dimensions clamp up to minW x minH
        val undersized = clampRect(
            FloatingWindowRect(100f, 100f, 50f, 40f),
            vw, vh, minW, minH, keep,
        )
        assertEquals(minW, undersized.widthPx, 0.01f)
        assertEquals(minH, undersized.heightPx, 0.01f)

        // Offscreen left: keeps at least `keep` px horizontally visible on screen
        val offLeft = clampRect(
            FloatingWindowRect(-2000f, 100f, 500f, 400f),
            vw, vh, minW, minH, keep,
        )
        assertEquals(keep, offLeft.rightPx, 0.01f)

        // Offscreen right: keeps at least `keep` px visible on the right edge
        val offRight = clampRect(
            FloatingWindowRect(5000f, 100f, 500f, 400f),
            vw, vh, minW, minH, keep,
        )
        assertEquals(vw - keep, offRight.xPx, 0.01f)

        // Offscreen top: top drag bar never leaves top edge (y >= 0)
        val offTop = clampRect(
            FloatingWindowRect(200f, -400f, 500f, 400f),
            vw, vh, minW, minH, keep,
        )
        assertEquals(0f, offTop.yPx, 0.01f)

        // Offscreen bottom: top drag header stays at least `keep` px above bottom edge
        val offBottom = clampRect(
            FloatingWindowRect(200f, 4000f, 500f, 400f),
            vw, vh, minW, minH, keep,
        )
        assertEquals(vh - keep, offBottom.yPx, 0.01f)

        // Non-finite inputs are safely sanitized
        val nonFinite = clampRect(
            FloatingWindowRect(Float.NaN, Float.NEGATIVE_INFINITY, Float.NaN, Float.POSITIVE_INFINITY),
            vw, vh, minW, minH, keep,
        )
        assertTrue(nonFinite.xPx.isFinite() && nonFinite.yPx.isFinite())
        assertTrue(nonFinite.widthPx in minW..(vw * 0.95f))
        assertTrue(nonFinite.heightPx in minH..(vh * 0.95f))
    }

    // --- resizeRect ---

    @Test
    fun resizeRectAcrossEdgesAndCornersHonorsMinMaxAndAnchorsOppositeSide() {
        val vw = 1600f
        val vh = 1000f
        val minW = 240f
        val minH = 220f
        val start = FloatingWindowRect(xPx = 400f, yPx = 200f, widthPx = 500f, heightPx = 400f)

        // BOTTOM_RIGHT grows smoothly
        val brGrow = resizeRect(start, ResizeEdge.BOTTOM_RIGHT, dx = 120f, dy = 80f, vw, vh, minW, minH)
        assertEquals(400f, brGrow.xPx, 0.01f)
        assertEquals(200f, brGrow.yPx, 0.01f)
        assertEquals(620f, brGrow.widthPx, 0.01f)
        assertEquals(480f, brGrow.heightPx, 0.01f)

        // BOTTOM_RIGHT shrink stops at minW x minH
        val brShrink = resizeRect(start, ResizeEdge.BOTTOM_RIGHT, dx = -900f, dy = -900f, vw, vh, minW, minH)
        assertEquals(minW, brShrink.widthPx, 0.01f)
        assertEquals(minH, brShrink.heightPx, 0.01f)
        assertEquals(400f, brShrink.xPx, 0.01f)
        assertEquals(200f, brShrink.yPx, 0.01f)

        // RIGHT edge honors max viewport fraction (95%)
        val rMax = resizeRect(start, ResizeEdge.RIGHT, dx = 3000f, dy = 0f, vw, vh, minW, minH)
        assertEquals(vw * 0.95f, rMax.widthPx, 0.01f)
        assertEquals(400f, rMax.heightPx, 0.01f)

        // BOTTOM edge only changes height
        val bGrow = resizeRect(start, ResizeEdge.BOTTOM, dx = 250f, dy = 150f, vw, vh, minW, minH)
        assertEquals(500f, bGrow.widthPx, 0.01f)
        assertEquals(550f, bGrow.heightPx, 0.01f)

        // LEFT edge keeps right edge anchored (400 + 500 = 900) even when shrinking past minW
        val leftGrow = resizeRect(start, ResizeEdge.LEFT, dx = -100f, dy = 0f, vw, vh, minW, minH)
        assertEquals(300f, leftGrow.xPx, 0.01f)
        assertEquals(600f, leftGrow.widthPx, 0.01f)
        assertEquals(900f, leftGrow.rightPx, 0.01f)

        val leftClampMin = resizeRect(start, ResizeEdge.LEFT, dx = 500f, dy = 0f, vw, vh, minW, minH)
        assertEquals(minW, leftClampMin.widthPx, 0.01f)
        assertEquals(900f, leftClampMin.rightPx, 0.01f)
        assertEquals(900f - minW, leftClampMin.xPx, 0.01f)

        // BOTTOM_LEFT anchors right edge (900) and top edge (200)
        val bl = resizeRect(start, ResizeEdge.BOTTOM_LEFT, dx = -80f, dy = 90f, vw, vh, minW, minH)
        assertEquals(900f, bl.rightPx, 0.01f)
        assertEquals(200f, bl.yPx, 0.01f)
        assertEquals(580f, bl.widthPx, 0.01f)
        assertEquals(490f, bl.heightPx, 0.01f)

        // TOP_RIGHT anchors left edge (400) and bottom edge (600), and never crosses y = 0
        val trTopClamp = resizeRect(start, ResizeEdge.TOP_RIGHT, dx = 60f, dy = -400f, vw, vh, minW, minH)
        assertEquals(400f, trTopClamp.xPx, 0.01f)
        assertEquals(0f, trTopClamp.yPx, 0.01f)
        assertEquals(560f, trTopClamp.widthPx, 0.01f)
        assertEquals(600f, trTopClamp.heightPx, 0.01f)
        assertEquals(600f, trTopClamp.bottomPx, 0.01f)

        // TOP_LEFT anchors right edge (900) and bottom edge (600) even when clamped at minW x minH
        val tlMin = resizeRect(start, ResizeEdge.TOP_LEFT, dx = 500f, dy = 500f, vw, vh, minW, minH)
        assertEquals(minW, tlMin.widthPx, 0.01f)
        assertEquals(minH, tlMin.heightPx, 0.01f)
        assertEquals(900f, tlMin.rightPx, 0.01f)
        assertEquals(600f, tlMin.bottomPx, 0.01f)
    }

    @Test
    fun clampPillPositionKeepsPillInsideViewportMargins() {
        val (x1, y1) = clampPillPosition(-50f, -20f, pillW = 200f, pillH = 42f, viewportW = 1200f, viewportH = 800f)
        assertEquals(8f, x1, 0.01f)
        assertEquals(8f, y1, 0.01f)

        val (x2, y2) = clampPillPosition(2000f, 1500f, pillW = 200f, pillH = 42f, viewportW = 1200f, viewportH = 800f)
        assertEquals(992f, x2, 0.01f)
        assertEquals(750f, y2, 0.01f)
    }

    // --- FloatingWindowController state transitions ---

    @Test
    fun controllerPreservesExactRectAcrossFullscreenAndMinimizeAndResetsOnClose() {
        val controller = FloatingWindowController()
        val vw = 1600f
        val vh = 1000f

        // Closed guards: cannot enter fullscreen or minimized while closed
        controller.setFullscreen(true)
        assertFalse(controller.isFullscreen)
        controller.toggleMinimized()
        assertFalse(controller.isMinimized)

        // Open
        controller.open(uri = "content://docs/lecture.pdf", title = "Lecture 5")
        assertTrue(controller.isOpen)
        assertEquals("content://docs/lecture.pdf", controller.uri)
        assertEquals("Lecture 5", controller.title)
        assertTrue(controller.isLoading)
        assertNull(controller.errorMessage)
        assertFalse(controller.isFullscreen)
        assertFalse(controller.isMinimized)

        // Initialize rect for viewport, then move & resize
        controller.ensureRectForViewport(vw, vh, density = 1f)
        val initial = controller.rect
        controller.moveBy(dx = -120f, dy = 85f, viewportW = vw, viewportH = vh, density = 1f)
        assertEquals(initial.xPx - 120f, controller.rect.xPx, 0.01f)
        assertEquals(initial.yPx + 85f, controller.rect.yPx, 0.01f)

        controller.resizeBy(ResizeEdge.BOTTOM_RIGHT, dx = 95f, dy = 65f, viewportW = vw, viewportH = vh, density = 1f)
        val savedRect = controller.rect
        assertEquals(initial.widthPx + 95f, savedRect.widthPx, 0.01f)
        assertEquals(initial.heightPx + 65f, savedRect.heightPx, 0.01f)

        // Enter fullscreen -> exit fullscreen restores exact saved rect
        controller.toggleFullscreen()
        assertTrue(controller.isFullscreen)
        assertFalse(controller.isMinimized)
        assertEquals(savedRect, controller.rect)

        controller.setFullscreen(false)
        assertFalse(controller.isFullscreen)
        assertEquals(savedRect, controller.rect)

        // Minimize -> drag pill independently -> restore preserves exact saved rect
        controller.toggleMinimized()
        assertTrue(controller.isMinimized)
        assertFalse(controller.isFullscreen)
        assertEquals(savedRect, controller.rect)

        controller.movePillBy(dx = 200f, dy = 150f, pillW = 200f, pillH = 42f, viewportW = vw, viewportH = vh)
        assertEquals(savedRect, controller.rect)

        controller.toggleMinimized()
        assertFalse(controller.isMinimized)
        assertEquals(savedRect, controller.rect)

        // Entering fullscreen directly from minimized clears minimized
        controller.toggleMinimized()
        assertTrue(controller.isMinimized)
        controller.setFullscreen(true)
        assertTrue(controller.isFullscreen)
        assertFalse(controller.isMinimized)
        assertEquals(savedRect, controller.rect)

        // Minimizing directly from fullscreen clears fullscreen
        controller.toggleMinimized()
        assertTrue(controller.isMinimized)
        assertFalse(controller.isFullscreen)
        assertEquals(savedRect, controller.rect)

        // Telemetry clamping
        controller.updateViewTelemetry(pageIndex = 4, pageCount = 12, zoomPercent = 145)
        assertEquals(4, controller.pageIndex)
        assertEquals(12, controller.pageCount)
        assertEquals(145, controller.zoomPercent)
        controller.updateViewTelemetry(pageIndex = 99, pageCount = 12, zoomPercent = 0)
        assertEquals(11, controller.pageIndex)
        assertEquals(1, controller.zoomPercent)

        // Close resets state cleanly
        controller.close()
        assertFalse(controller.isOpen)
        assertNull(controller.uri)
        assertEquals("", controller.title)
        assertFalse(controller.isFullscreen)
        assertFalse(controller.isMinimized)
        assertFalse(controller.isLoading)
        assertNull(controller.errorMessage)
        assertNull(controller.session)
        assertEquals(0, controller.pageIndex)
        assertEquals(0, controller.pageCount)
    }

    @Test
    fun controllerReopenSameUriUnminimizesWithoutReloadAndGuardsStaleLoadErrors() {
        val controller = FloatingWindowController()
        controller.open("content://docs/a.pdf", "Doc A")
        val genA = controller.loadGeneration

        // Minimize then re-open same URI -> unminimizes without bumping loadGeneration
        controller.toggleMinimized()
        assertTrue(controller.isMinimized)
        controller.open("content://docs/a.pdf", "Doc A")
        assertFalse(controller.isMinimized)
        assertEquals(genA, controller.loadGeneration)

        // Switch to a different URI -> bumps generation
        controller.open("content://docs/b.xnote", "Doc B")
        val genB = controller.loadGeneration
        assertTrue(genB > genA)
        assertEquals("content://docs/b.xnote", controller.uri)

        // Stale failure from genA is ignored
        controller.failLoad(genA, "Old error")
        assertNull(controller.errorMessage)
        assertTrue(controller.isLoading)

        // Matching failure sets errorMessage; retry clears it and bumps generation
        controller.failLoad(genB, "Corrupt file")
        assertFalse(controller.isLoading)
        assertEquals("Corrupt file", controller.errorMessage)

        controller.retry()
        assertTrue(controller.isLoading)
        assertNull(controller.errorMessage)
        assertTrue(controller.loadGeneration > genB)
    }

    @Test
    fun snapshotMoveFromResizeFromAndMovePillFromAreDriftFreeAcrossRepeatedFrames() {
        val controller = FloatingWindowController()
        val vw = 1600f
        val vh = 1000f
        controller.open("content://docs/sheet.pdf", "Sheet")
        controller.ensureRectForViewport(vw, vh, density = 1f)
        val start = controller.rect

        // Repeatedly delivering the exact same total raw delta produces the exact same rect (zero oscillation/drift)
        repeat(5) {
            controller.moveFrom(start, totalDx = -150f, totalDy = 90f, viewportW = vw, viewportH = vh, density = 1f)
            assertEquals(start.xPx - 150f, controller.rect.xPx, 0.01f)
            assertEquals(start.yPx + 90f, controller.rect.yPx, 0.01f)
            assertEquals(start.widthPx, controller.rect.widthPx, 0.01f)
            assertEquals(start.heightPx, controller.rect.heightPx, 0.01f)
        }

        // Resize LEFT edge past minW then drag back: right edge remains strictly anchored and returns cleanly
        val resizeStart = controller.rect
        controller.resizeFrom(resizeStart, ResizeEdge.LEFT, totalDx = 1200f, totalDy = 0f, viewportW = vw, viewportH = vh, density = 1f)
        assertEquals(FLOATING_MIN_WIDTH_DP, controller.rect.widthPx, 0.01f)
        assertEquals(resizeStart.rightPx, controller.rect.rightPx, 0.01f)

        controller.resizeFrom(resizeStart, ResizeEdge.LEFT, totalDx = -80f, totalDy = 0f, viewportW = vw, viewportH = vh, density = 1f)
        assertEquals(resizeStart.widthPx + 80f, controller.rect.widthPx, 0.01f)
        assertEquals(resizeStart.rightPx, controller.rect.rightPx, 0.01f)

        // Resize BOTTOM_RIGHT repeatedly with identical raw delta never compounds/explodes
        val brStart = controller.rect
        repeat(5) {
            controller.resizeFrom(brStart, ResizeEdge.BOTTOM_RIGHT, totalDx = 60f, totalDy = 40f, viewportW = vw, viewportH = vh, density = 1f)
            assertEquals(brStart.xPx, controller.rect.xPx, 0.01f)
            assertEquals(brStart.yPx, controller.rect.yPx, 0.01f)
            assertEquals(brStart.widthPx + 60f, controller.rect.widthPx, 0.01f)
            assertEquals(brStart.heightPx + 40f, controller.rect.heightPx, 0.01f)
        }

        // Minimized pill snapshot drag is also drift-free and never alters floating rect
        val savedBeforePill = controller.rect
        controller.toggleMinimized()
        repeat(4) {
            controller.movePillFrom(startX = 200f, startY = 120f, totalDx = 75f, totalDy = -40f, pillW = 200f, pillH = 42f, viewportW = vw, viewportH = vh)
            assertEquals(275f, controller.pillXPx, 0.01f)
            assertEquals(80f, controller.pillYPx, 0.01f)
        }
        assertEquals(savedBeforePill, controller.rect)
    }

    @Test
    fun viewStateStorePreservesMetaAndToolAcrossFloatingUpdates() {
        val dir = Files.createTempDirectory("xnotes-floating-views").toFile()
        val store = ViewStateStore(JsonStore(File(dir, "view_states.json")))
        val overrides = ViewOverrides(invert = 100, contrast = 120)

        store.putFull(
            key = "doc|pdf1",
            zoom = 1.6,
            scrollX = 20.0,
            scrollY = 4200.0,
            overrides = overrides,
            centerContentX = 500.0,
            centerContentY = 3000.0,
            wasFitWidth = true,
            savedViewportW = 2000,
            pageIndex = 4,
            toolName = "HIGHLIGHTER",
        )

        // Read-only floating window scrolls to page 7 without touching overrides or selected tool
        store.putPreservingMeta(
            key = "doc|pdf1",
            zoom = 0.72,
            scrollX = 0.0,
            scrollY = 5100.0,
            centerContentX = 500.0,
            centerContentY = 7400.0,
            wasFitWidth = true,
            savedViewportW = 900,
            pageIndex = 7,
        )

        val reloaded = ViewStateStore(JsonStore(File(dir, "view_states.json"))).get("doc|pdf1")!!
        assertEquals(0.72, reloaded.zoom, 1e-6)
        assertEquals(7400.0, reloaded.centerContentY, 1e-6)
        assertEquals(7, reloaded.pageIndex)
        assertEquals(900, reloaded.savedViewportW)
        assertTrue(reloaded.wasFitWidth)
        assertEquals(overrides, reloaded.overrides)
        assertEquals("HIGHLIGHTER", reloaded.toolName)
    }

    @Test
    fun initialViewRestoreKeepsExactPageAcrossFullSplitAndFloatingViewports() {
        // User reads page 6 (0-based index 6) in Fit-Width on a wide 2000px full-screen viewport
        val full = CanvasState(Document.blank(10), FakeSurfaceFactory(), Palette.DEFAULT).apply {
            viewportW = 2000
            viewportH = 1200
            relayout()
            resetViewToFitWidth()
            goToPage(6)
        }
        assertEquals(6, full.currentPageIndex())
        val fullCenter = full.viewportToContent(full.clearCenter())

        // Reopen the exact same PDF inside a compact 640px floating window
        val floating = CanvasState(Document.blank(10), FakeSurfaceFactory(), Palette.DEFAULT).apply {
            viewportW = 640
            viewportH = 520
            relayout()
            pendingInitialView = InitialView.Restore(
                zoom = full.zoom,
                scrollX = full.scrollX,
                scrollY = full.scrollY,
                centerContentX = fullCenter.x,
                centerContentY = fullCenter.y,
                wasFitWidth = full.fitWidthActive,
                savedViewportW = full.viewportW,
            )
            didInitialFit = false
            establishInitialView()
        }
        assertEquals(6, floating.currentPageIndex())
        assertEquals(floating.fitWidthZoom(), floating.zoom, 1e-6)
        val floatingCenter = floating.viewportToContent(floating.clearCenter())
        assertEquals(fullCenter.y, floatingCenter.y, 12.0)

        // Now user zooms in 2.4x on a specific spot on page 3 in full-screen, then opens in 1000px split pane
        full.goToPage(3)
        full.setZoomAnchored(full.clearCenter(), 2.4)
        assertEquals(3, full.currentPageIndex())
        val zoomedCenter = full.viewportToContent(full.clearCenter())
        assertFalse(full.fitWidthActive)

        val split = CanvasState(Document.blank(10), FakeSurfaceFactory(), Palette.DEFAULT).apply {
            viewportW = 1000
            viewportH = 1200
            relayout()
            pendingInitialView = InitialView.Restore(
                zoom = full.zoom,
                scrollX = full.scrollX,
                scrollY = full.scrollY,
                centerContentX = zoomedCenter.x,
                centerContentY = zoomedCenter.y,
                wasFitWidth = false,
                savedViewportW = full.viewportW,
            )
            didInitialFit = false
            establishInitialView()
        }
        assertEquals(2.4, split.zoom, 1e-6)
        assertEquals(3, split.currentPageIndex())
        val splitCenter = split.viewportToContent(split.clearCenter())
        assertEquals(zoomedCenter.y, splitCenter.y, 5.0)
    }

    @Test
    fun floatingCacheBudgetScalesFromCompactCardToFullscreenTablet() {
        val ram8Gb = 8L * 1024L * 1024L * 1024L

        // Compact floating card (900x700): lightweight (~20 MB)
        val cardBudget = FloatingDocumentSession.computeCacheBudget(900, 700, ram8Gb)
        assertTrue("Compact floating card budget should be >= 16 MB, was $cardBudget", cardBudget >= 16L * 1024L * 1024L)
        assertTrue("Compact floating card budget should stay <= 32 MB, was $cardBudget", cardBudget <= 32L * 1024L * 1024L)

        // Fullscreen Galaxy Tab S9 (2560x1600): large enough for multiple screens (~131 MB, not starved at 24 MB)
        val fullBudget = FloatingDocumentSession.computeCacheBudget(2560, 1600, ram8Gb)
        assertTrue("Fullscreen tablet budget should be >= 96 MB, was $fullBudget", fullBudget >= 96L * 1024L * 1024L)
        assertTrue("Fullscreen tablet budget should stay <= 160 MB, was $fullBudget", fullBudget <= 160L * 1024L * 1024L)

        // Unknown / zero viewport falls back safely
        val fallback = FloatingDocumentSession.computeCacheBudget(0, 0, ram8Gb)
        assertEquals(24L * 1024L * 1024L, fallback)
    }
}
