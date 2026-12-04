package com.xnotes.custom.floating

import android.content.Context
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import com.xnotes.canvas.CacheBudget
import com.xnotes.canvas.CanvasState
import com.xnotes.canvas.InitialView
import com.xnotes.canvas.ViewOverrides
import com.xnotes.canvas.ViewSettings
import com.xnotes.core.geometry.Rect
import com.xnotes.core.infinite.BackgroundPattern
import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.PagePattern
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Rooms
import com.xnotes.core.model.paintPagePattern
import com.xnotes.core.model.resolvedPageColor
import com.xnotes.core.model.sourceHeight
import com.xnotes.core.model.sourceWidth
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pdf.MarkupPainter
import com.xnotes.core.text.CodeSpan
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.FlowPainter
import com.xnotes.core.text.HighlightTheme
import com.xnotes.core.text.PageBox
import com.xnotes.core.text.Paragraph
import com.xnotes.core.util.DocumentKind
import com.xnotes.core.util.Paths
import com.xnotes.custom.anchor.AnchorEngine
import com.xnotes.custom.markdown.AiMarkdownNormalizer
import com.xnotes.custom.pagecolor.UnifiedPageColor
import com.xnotes.format.CanvasCodec
import com.xnotes.format.DocumentCodec
import com.xnotes.format.FileWindow
import com.xnotes.format.XnotesPdf
import com.xnotes.platform.AndroidImageCodec
import com.xnotes.platform.AndroidRenderer
import com.xnotes.platform.AndroidSurfaceFactory
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.platform.DeviceMemory
import com.xnotes.platform.MathRendering
import com.xnotes.platform.PdfExports
import com.xnotes.platform.PdfImporter
import com.xnotes.platform.PdfSource
import com.xnotes.platform.TemplateLibrary
import com.xnotes.platform.TreeSitterHighlighter
import com.xnotes.platform.TreeSitterNative
import com.xnotes.platform.ViewStateStore
import com.xnotes.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.channels.Channels
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

/**
 * Snapshot of rendering preferences supplied to [FloatingDocumentSession.load] so floating
 * documents match the host editor's exact theme, paper-color rules, PDF filters, and code theme.
 */
data class FloatingRenderConfig(
    val palette: Palette = Palette.DEFAULT,
    val globalPageColor: Rgba? = null,
    val viewSettings: ViewSettings = ViewSettings.factory(dark = palette.isDark),
    val viewOverrides: ViewOverrides = ViewOverrides(),
    val codeTheme: HighlightTheme? = null,
    val devicePixelRatio: Double = 1.0,
    val pageBorders: Boolean = true,
)

/**
 * Lightweight, read-only, multi-reader-safe, `FrontInk`-free document session powering the
 * in-app Floating Document Window and tool-free Full-Screen viewer.
 *
 * Isolation guarantees:
 * - Unpacks any PDF/image assets into its own private directory under
 *   `cacheDir/floating_sessions/<uuid>/` and deletes ONLY that directory on [close] (never
 *   touches shared `pdfsrc` or `noteimg`).
 * - Holds NO `autosaveUri`, NO `SessionStore`, NO `WindowRegistry` write lock, and NO `GlWetPad`
 *   / `GLSurfaceView` — completely safe to float Page 2 of the exact same PDF or note the user
 *   is actively editing on Page 15.
 * - [close] is idempotent and safe to invoke from Compose disposal or coroutine cancellation.
 */
sealed class FloatingDocumentSession : Closeable {
    abstract val uri: String
    abstract val title: String
    abstract val pageCount: Int
    abstract val isCanvas: Boolean

    protected val closed = AtomicBoolean(false)

    val isClosed: Boolean get() = closed.get()

    /**
     * Read-only paged `.pdf` or `.xnote` session rendered through a plain Skia `CanvasView`
     * with full Markdown + LaTeX [FlowLayout], flow-anchored inline slots, vector ink, images,
     * templates, markups, and [UnifiedPageColor.effectivePdfFilterForPage] colors.
     */
    class Paged internal constructor(
        private val appContext: Context,
        override val uri: String,
        override val title: String,
        val document: Document,
        val state: CanvasState,
        val pdfSource: PdfSource?,
        internal val textMeasurer: AndroidTextMeasurer,
        private val sessionDir: File,
        private val config: FloatingRenderConfig,
        private val codeHighlighter: TreeSitterHighlighter?,
        initialFlow: PublishedFlow?,
    ) : FloatingDocumentSession() {

        internal class PublishedFlow(val frame: FlowFrame, val indexOf: Map<Page, Int>)

        override val pageCount: Int get() = document.pages.size
        override val isCanvas: Boolean get() = false

        @Volatile
        internal var publishedFlow: PublishedFlow? = initialFlow

        /** Bound by `FloatingCanvasViewer` while mounted so header actions trigger immediate repaints. */
        internal var onRequestRender: (() -> Unit)? = null

        /** Bound by `FloatingCanvasViewer` to propagate page/zoom telemetry back to the controller. */
        internal var onViewUpdated: (() -> Unit)? = null

        private val mainHandler = Handler(Looper.getMainLooper())
        private val debouncedSave = Runnable { saveViewStateNow() }

        /** Schedules a debounced write of the floating viewer's current scroll/zoom/page. */
        fun scheduleSaveViewState() {
            if (closed.get() || !state.didInitialFit || state.viewportW <= 0) return
            mainHandler.removeCallbacks(debouncedSave)
            mainHandler.postDelayed(debouncedSave, VIEW_SAVE_DEBOUNCE_MS)
        }

        /** Immediately persists the floating viewer's current position into the shared [ViewStateStore]. */
        fun saveViewStateNow() {
            if (!state.didInitialFit || state.viewportW <= 0 || state.viewportH <= 0) return
            val center = state.clearCenter()
            val centerContent = state.viewportToContent(center)
            runCatching {
                ViewStateStore.shared(appContext).putPreservingMeta(
                    key = PdfExports.keyOf(uri),
                    zoom = state.zoom,
                    scrollX = state.scrollX,
                    scrollY = state.scrollY,
                    centerContentX = centerContent.x,
                    centerContentY = centerContent.y,
                    wasFitWidth = state.fitWidthActive,
                    savedViewportW = state.viewportW,
                    pageIndex = state.currentPageIndex(),
                )
            }
        }

        /**
         * Snapshots the current content-space viewport center and fit-width state into
         * [CanvasState.pendingInitialView] before transitioning between Floating Card and
         * Full-Screen Popups, so the newly attached `CanvasView` lands on the exact same reading
         * spot with appropriate width fitting and zero stale sharp-viewport overlay.
         */
        fun prepareViewportTransition() {
            if (closed.get() || !state.didInitialFit || state.viewportW <= 0 || state.viewportH <= 0) return
            val centerContent = state.viewportToContent(state.clearCenter())
            state.clearSharpViewport()
            state.pendingInitialView = InitialView.Restore(
                zoom = state.zoom,
                scrollX = state.scrollX,
                scrollY = state.scrollY,
                centerContentX = centerContent.x,
                centerContentY = centerContent.y,
                wasFitWidth = state.fitWidthActive,
                savedViewportW = state.viewportW,
            )
            state.didInitialFit = false
            saveViewStateNow()
        }

        private val mathListener: MathRendering.Listener? = if (!document.flow.isEmpty) {
            MathRendering.Listener { sized, _ ->
                if (closed.get()) return@Listener
                if (sized && publishedFlow?.frame?.hasPendingMath == true) {
                    relayoutFlowOnMain()
                } else {
                    onRequestRender?.invoke()
                }
            }.also { MathRendering.addListener(it) }
        } else {
            null
        }

        init {
            installPainters()
        }

        fun currentPageIndex(): Int = state.currentPageIndex()

        fun zoomPercent(): Int = (state.zoom * 100.0).toInt().coerceIn(1, 9999)

        fun jumpToPage(index: Int) {
            if (closed.get() || document.pages.isEmpty()) return
            state.goToPage(index.coerceIn(0, document.pages.lastIndex))
            onRequestRender?.invoke()
            onViewUpdated?.invoke()
        }

        fun nextPage() {
            if (closed.get() || document.pages.isEmpty()) return
            val cur = state.currentPageIndex()
            val target = state.nextPageIndex(cur)
            if (target != cur) jumpToPage(target)
        }

        fun prevPage() {
            if (closed.get() || document.pages.isEmpty()) return
            val cur = state.currentPageIndex()
            val target = state.prevPageIndex(cur)
            if (target != cur) jumpToPage(target)
        }

        fun fitWidth() {
            if (closed.get()) return
            state.fitWidth()
            onRequestRender?.invoke()
            onViewUpdated?.invoke()
        }

        /** Updates palette dynamically if the user toggles appearance while the floating card is open. */
        fun updatePalette(palette: Palette, globalPageColor: Rgba? = state.pageColorOverride) {
            if (closed.get()) return
            val paletteChanged = state.palette != palette
            val paperChanged = state.pageColorOverride != globalPageColor
            if (!paletteChanged && !paperChanged) return
            state.palette = palette
            state.pageColorOverride = globalPageColor
            state.invalidateAllCaches()
            onRequestRender?.invoke()
        }

        private fun installPainters() {
            state.paintPageBackground = { page, renderer, res, region ->
                paintBackground(page, renderer, res, region)
            }
            if (!document.flow.isEmpty) {
                state.paintFlow = { page, renderer, region ->
                    if (!closed.get()) {
                        val pf = publishedFlow
                        val idx = pf?.indexOf?.get(page)
                        if (pf != null && idx != null) {
                            FlowPainter.paintPage(renderer, pf.frame, idx, region, math = false, chrome = false)
                        }
                    }
                }
                state.paintMath = { page, renderer, region ->
                    if (!closed.get()) {
                        val pf = publishedFlow
                        val idx = pf?.indexOf?.get(page)
                        if (pf != null && idx != null) {
                            FlowPainter.paintMath(renderer, pf.frame, idx, region)
                        }
                    }
                }
                state.prefetchMath = prefetch@{ page, scale ->
                    if (closed.get()) return@prefetch
                    val pf = publishedFlow ?: return@prefetch
                    val idx = pf.indexOf[page] ?: return@prefetch
                    val frame = pf.frame
                    for (line in frame.pages.getOrNull(idx)?.lines.orEmpty()) {
                        if (line.mathStarts.isEmpty()) continue
                        for (seg in line.segs) {
                            if (!seg.math) continue
                            val color = seg.style.color ?: frame.mathColor ?: frame.defaultColor
                            MathRendering.prefetch(seg.text, seg.font.pointSize, seg.style.mathDisplay, color, scale.toFloat())
                        }
                    }
                }
            }
        }

        private fun paintBackground(page: Page, renderer: Renderer, res: Double, region: Rect) {
            if (closed.get()) return
            val src = pdfSource
            val pi = page.pdfKey
            val markups = page.markups
            if (src != null && pi != null) {
                val banded = page.rooms.isNotEmpty()
                val sw = page.sourceWidth
                val sh = page.sourceHeight
                val need = if (banded) Rooms.sourceOf(region, page.rooms, sw, sh) else region
                val slice = need?.let { clampToContent(it, sw, sh) }
                if (slice != null) {
                    val rx = (slice.left * res).toInt()
                    val ry = (slice.top * res).toInt()
                    val rw = ceil(slice.right * res).toInt() - rx
                    val rh = ceil(slice.bottom * res).toInt() - ry
                    if (rw > 0 && rh > 0) {
                        val pxPerPt = res * document.dpi / 72.0
                        val filter = UnifiedPageColor.effectivePdfFilterForPage(
                            page = page,
                            doc = document,
                            globalPageColor = state.pageColorOverride,
                            viewSettings = config.viewSettings,
                            viewOverrides = config.viewOverrides,
                        )
                        src.renderRegion(pi, pxPerPt, rx, ry, rw, rh, filter, markups)?.let { bg ->
                            val at = Rect(rx / res, ry / res, rw / res, rh / res)
                            if (banded) {
                                Rooms.drawBanded(renderer, bg, at, page.rooms, sw, sh)
                            } else {
                                renderer.save()
                                renderer.clipRect(slice)
                                renderer.drawRaster(bg, at)
                                renderer.restore()
                            }
                            bg.recycle()
                        }
                    }
                }
            }
            TemplateLibrary.paint(renderer, document, page, state.footprint(page), region, 0.0)
            if (pi == null && markups.isNotEmpty()) {
                MarkupPainter.paint(renderer, markups, document.dpi / 72.0)
            }
        }

        private fun relayoutFlowOnMain() {
            if (closed.get() || document.flow.isEmpty) return
            val next = buildFlowSnapshot(
                doc = document,
                textMeasurer = textMeasurer,
                config = config,
                highlighter = codeHighlighter,
                blockingMath = false,
            )
            publishedFlow = next
            state.refreshAllInk()
            onRequestRender?.invoke()
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            mainHandler.removeCallbacks(debouncedSave)
            saveViewStateNow()
            onRequestRender = null
            onViewUpdated = null
            mathListener?.let { runCatching { MathRendering.removeListener(it) } }
            val clearCaches = Runnable {
                runCatching {
                    state.invalidateAllCaches()
                    state.clearSharpViewport()
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                clearCaches.run()
            } else {
                mainHandler.post(clearCaches)
            }
            runCatching { pdfSource?.close() }
            runCatching { sessionDir.deleteRecursively() }
        }
    }

    /**
     * Read-only `.xcanvas` infinite canvas session rendered on a plain Compose/Android Skia
     * `Canvas` with spatial-index culling and zero `GLSurfaceView` hole-punching.
     */
    class Infinite internal constructor(
        private val appContext: Context,
        override val uri: String,
        override val title: String,
        val document: InfiniteDocument,
        val paperColor: Rgba,
        private val sessionDir: File,
        internal val initialCenterX: Double = Double.NaN,
        internal val initialCenterY: Double = Double.NaN,
        internal val initialZoom: Double = 0.0,
    ) : FloatingDocumentSession() {

        override val pageCount: Int get() = 1
        override val isCanvas: Boolean get() = true

        val contentBounds: Rect? = document.contentBounds()

        // Preserved camera state across Floating Card <-> Fullscreen transitions and resizes.
        internal var cameraScale: Float = 1f
        internal var cameraOffsetX: Float = 0f
        internal var cameraOffsetY: Float = 0f
        internal var cameraInitialized: Boolean = false
        internal var lastViewportW: Float = 0f
        internal var lastViewportH: Float = 0f

        private val mainHandler = Handler(Looper.getMainLooper())
        private val debouncedSave = Runnable { saveViewStateNow() }

        internal var onResetView: (() -> Unit)? = null

        fun resetView() {
            onResetView?.invoke()
        }

        fun scheduleSaveViewState() {
            if (closed.get() || !cameraInitialized || lastViewportW <= 0f || lastViewportH <= 0f) return
            mainHandler.removeCallbacks(debouncedSave)
            mainHandler.postDelayed(debouncedSave, VIEW_SAVE_DEBOUNCE_MS)
        }

        fun saveViewStateNow() {
            if (!cameraInitialized || lastViewportW <= 0f || lastViewportH <= 0f || cameraScale <= 0f) return
            val s = cameraScale.toDouble()
            val worldCx = (lastViewportW.toDouble() / 2.0 - cameraOffsetX.toDouble()) / s
            val worldCy = (lastViewportH.toDouble() / 2.0 - cameraOffsetY.toDouble()) / s
            val scrollX = -cameraOffsetX.toDouble() / s
            val scrollY = -cameraOffsetY.toDouble() / s
            runCatching {
                ViewStateStore.shared(appContext).putPreservingMeta(
                    key = PdfExports.keyOf(uri),
                    zoom = s,
                    scrollX = scrollX,
                    scrollY = scrollY,
                    centerContentX = worldCx,
                    centerContentY = worldCy,
                    wasFitWidth = false,
                    savedViewportW = lastViewportW.toInt(),
                    pageIndex = 0,
                )
            }
        }

        /**
         * Renders the infinite canvas background pattern and spatially-culled items directly onto
         * [canvas] using Skia [AndroidRenderer] — crisp at any zoom, zero `GLSurfaceView`.
         */
        fun renderOnto(
            canvas: Canvas,
            widthPx: Int,
            heightPx: Int,
            offsetX: Float,
            offsetY: Float,
            scale: Float,
        ) {
            if (closed.get() || widthPx <= 0 || heightPx <= 0) return
            val safeScale = scale.coerceIn(0.05f, 16f).toDouble()
            canvas.drawColor(paperColor.toArgb())

            val r = AndroidRenderer(canvas).apply { mathPace = MathRendering.Pace.LIVE }
            r.save()
            r.translate(offsetX.toDouble(), offsetY.toDouble())
            r.scale(safeScale, safeScale)

            val visibleWorld = Rect(
                x = -offsetX.toDouble() / safeScale,
                y = -offsetY.toDouble() / safeScale,
                w = widthPx.toDouble() / safeScale,
                h = heightPx.toDouble() / safeScale,
            )

            val bg = document.background
            if (bg.pattern != PagePattern.NONE) {
                val spacing = bg.clampedSpacing
                val period = spacing * BackgroundPattern.levelMultiplier(spacing, safeScale)
                paintPagePattern(r, bg.pattern, bg.patternColor, period, visibleWorld, visibleWorld)
            }

            val items = document.visibleItems(visibleWorld)
            for (item in items) {
                val b = item.paintBounds()
                if (b.x.isFinite() && b.y.isFinite() && b.w.isFinite() && b.h.isFinite()) {
                    item.paint(r)
                }
            }
            r.restore()
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            mainHandler.removeCallbacks(debouncedSave)
            saveViewStateNow()
            onResetView = null
            runCatching { sessionDir.deleteRecursively() }
        }
    }

    companion object {
        private const val FLOATING_CACHE_CAP_BYTES = 160L * 1024L * 1024L
        private const val FLOATING_CACHE_DEFAULT_BYTES = 24L * 1024L * 1024L
        private const val FLOATING_CACHE_FLOOR_BYTES = 16L * 1024L * 1024L
        private const val FLOATING_CACHE_SCREENS = 8L
        private const val SESSIONS_SUBDIR = "floating_sessions"
        private const val VIEW_SAVE_DEBOUNCE_MS = 400L

        /**
         * Dynamically sizes the floating viewer's page-cache budget to its live viewport:
         * compact while docked as a small floating card (~16–32 MB), and spacious when expanded
         * to Full-Screen (~96–160 MB on high-res tablets) so adjacent screens stay pre-cached
         * instead of thrashing PDFium on every scroll frame.
         */
        internal fun computeCacheBudget(viewportW: Int, viewportH: Int, deviceRamBytes: Long): Long {
            val ramCeiling = CacheBudget.ceiling(deviceRamBytes)
            val upper = minOf(FLOATING_CACHE_CAP_BYTES, ramCeiling).coerceAtLeast(FLOATING_CACHE_FLOOR_BYTES)
            if (viewportW <= 0 || viewportH <= 0) {
                return FLOATING_CACHE_DEFAULT_BYTES.coerceIn(FLOATING_CACHE_FLOOR_BYTES, upper)
            }
            val needed = FLOATING_CACHE_SCREENS * 4L * viewportW.toLong() * viewportH.toLong()
            return needed.coerceIn(FLOATING_CACHE_FLOOR_BYTES, upper)
        }

        /**
         * Loads a `.pdf`, `.xnote`, or `.xcanvas` at [uri] off the main thread (`Dispatchers.IO`)
         * into an isolated read-only [FloatingDocumentSession], or returns `null` if unreadable.
         */
        suspend fun load(
            context: Context,
            uri: String,
            displayName: String = "",
            config: FloatingRenderConfig = FloatingRenderConfig(),
        ): FloatingDocumentSession? = withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val parsedUri = runCatching { Uri.parse(uri) }.getOrNull() ?: return@withContext null
            val resolvedName = displayName.ifBlank { queryDisplayName(appContext, parsedUri).orEmpty() }
            val stem = Paths.stem(resolvedName.ifBlank { "Note" })

            val sessionDir = File(File(appContext.cacheDir, SESSIONS_SUBDIR), UUID.randomUUID().toString())
            val pdfDir = File(sessionDir, "pdf")
            val imageDir = File(sessionDir, "img")
            if (!pdfDir.mkdirs() && !pdfDir.isDirectory) return@withContext null
            if (!imageDir.mkdirs() && !imageDir.isDirectory) {
                runCatching { sessionDir.deleteRecursively() }
                return@withContext null
            }

            var openedPdfSource: PdfSource? = null
            try {
                val kind = resolveDocumentKind(appContext, parsedUri, resolvedName)
                if (kind == DocumentKind.CANVAS) {
                    val textMeasurer = AndroidTextMeasurer()
                    val imageCodec = AndroidImageCodec()
                    val canvasCodec = CanvasCodec(imageCodec, textMeasurer)
                    val canvasDoc = appContext.contentResolver.openInputStream(parsedUri)?.use { input ->
                        canvasCodec.read(input, imageDir)
                    } ?: run {
                        sessionDir.deleteRecursively()
                        return@withContext null
                    }
                    val paper = canvasDoc.background.paperColor ?: config.globalPageColor ?: config.palette.paper
                    val savedView = ViewStateStore.shared(appContext).get(PdfExports.keyOf(uri))
                    val initZoom = when {
                        savedView != null && savedView.zoom > 0.0 -> savedView.zoom
                        canvasDoc.lastView != null -> canvasDoc.lastView!!.zoom
                        else -> 0.0
                    }
                    val initCx = when {
                        savedView != null && savedView.centerContentX.isFinite() -> savedView.centerContentX
                        canvasDoc.lastView != null -> canvasDoc.lastView!!.cx
                        else -> Double.NaN
                    }
                    val initCy = when {
                        savedView != null && savedView.centerContentY.isFinite() -> savedView.centerContentY
                        canvasDoc.lastView != null -> canvasDoc.lastView!!.cy
                        else -> Double.NaN
                    }
                    return@withContext Infinite(
                        appContext = appContext,
                        uri = uri,
                        title = stem.ifBlank { canvasDoc.title },
                        document = canvasDoc,
                        paperColor = paper,
                        sessionDir = sessionDir,
                        initialCenterX = initCx,
                        initialCenterY = initCy,
                        initialZoom = initZoom,
                    )
                }

                val textMeasurer = AndroidTextMeasurer()
                val imageCodec = AndroidImageCodec()
                val codec = DocumentCodec(imageCodec, textMeasurer)

                val loaded = if (kind == DocumentKind.PDF) {
                    readPdfDocument(appContext, uri, parsedUri, codec, pdfDir, imageDir)
                } else {
                    val doc = appContext.contentResolver.openInputStream(parsedUri)?.use { input ->
                        codec.read(input, pdfDir, imageDir)
                    }
                    doc?.let { LoadedPaged(it, it.pdfFile?.let { f -> PdfSource.create(f) }) }
                }
                openedPdfSource = loaded?.pdfSource

                if (loaded == null || loaded.document.pages.isEmpty()) {
                    runCatching { openedPdfSource?.close() }
                    openedPdfSource = null
                    sessionDir.deleteRecursively()
                    return@withContext null
                }

                val doc = loaded.document
                val pdfSource = loaded.pdfSource

                val effectivePaper = doc.pages.firstOrNull()?.resolvedPageColor(doc, config.globalPageColor)
                    ?: config.palette.paper
                textMeasurer.autoTextColor = { AiMarkdownNormalizer.contrastInkForPaper(effectivePaper) }

                val totalRam = DeviceMemory.total(appContext)
                val savedView = ViewStateStore.shared(appContext).get(PdfExports.keyOf(uri))
                val state = CanvasState(doc, AndroidSurfaceFactory(), config.palette).apply {
                    readOnly = true
                    pageColorOverride = config.globalPageColor
                    pageBorders = config.pageBorders
                    // Viewport dimensions are already in physical device pixels; keep renderScale = 1.0
                    // matching Editor.kt (multiplying by display density quadrupled bitmap pixel count
                    // and caused severe PDFium rasterization stalls in Full-Screen mode).
                    renderScale = 1.0
                    viewingMode = config.viewSettings.mode
                    verticalScroll = config.viewSettings.verticalScroll
                    freeMovement = config.viewSettings.freeMovement
                    rotationDeg = ViewSettings.normalizeRotation(config.viewSettings.rotation)
                    cacheLimit = { computeCacheBudget(viewportW, viewportH, totalRam) }
                    relayout()
                    pendingInitialView = if (savedView != null && savedView.zoom > 0.0) {
                        InitialView.Restore(
                            zoom = savedView.zoom,
                            scrollX = savedView.scrollX,
                            scrollY = savedView.scrollY,
                            centerContentX = savedView.centerContentX,
                            centerContentY = savedView.centerContentY,
                            wasFitWidth = savedView.wasFitWidth,
                            savedViewportW = savedView.savedViewportW,
                        )
                    } else {
                        InitialView.FitWidth
                    }
                    didInitialFit = false
                }

                val highlighter = if (!doc.flow.isEmpty && TreeSitterNative.loaded) {
                    TreeSitterHighlighter(appContext)
                } else {
                    null
                }

                val initialFlow = if (!doc.flow.isEmpty) {
                    buildFlowSnapshot(
                        doc = doc,
                        textMeasurer = textMeasurer,
                        config = config,
                        highlighter = highlighter,
                        blockingMath = true,
                    )
                } else {
                    null
                }

                Paged(
                    appContext = appContext,
                    uri = uri,
                    title = stem.ifBlank { doc.title },
                    document = doc,
                    state = state,
                    pdfSource = pdfSource,
                    textMeasurer = textMeasurer,
                    sessionDir = sessionDir,
                    config = config,
                    codeHighlighter = highlighter,
                    initialFlow = initialFlow,
                )
            } catch (t: Throwable) {
                runCatching { openedPdfSource?.close() }
                runCatching { sessionDir.deleteRecursively() }
                if (t is kotlinx.coroutines.CancellationException) throw t
                null
            }
        }

        /** Sweeps orphaned floating session temp dirs (e.g. after a process kill); never touches `pdfsrc`/`noteimg`. */
        fun sweepStaleTempDirs(context: Context) {
            runCatching {
                File(context.applicationContext.cacheDir, SESSIONS_SUBDIR).deleteRecursively()
            }
        }

        private class LoadedPaged(val document: Document, val pdfSource: PdfSource?)

        private fun readPdfDocument(
            context: Context,
            uriString: String,
            uri: Uri,
            codec: DocumentCodec,
            pdfDir: File,
            imageDir: File,
        ): LoadedPaged? = PdfExports.locked(uriString) {
            val embeddedDoc = readEmbeddedNoteFromPdf(context, uri, codec, pdfDir, imageDir)
            if (embeddedDoc != null) {
                val src = embeddedDoc.pdfFile?.let { PdfSource.create(it) }
                return@locked LoadedPaged(embeddedDoc, src)
            }
            val staged = File.createTempFile("floating", ".pdf", pdfDir)
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(staged).use { output -> input.copyTo(output, 64 * 1024) }
                true
            } ?: false
            if (!copied) {
                staged.delete()
                return@locked null
            }
            val source = PdfSource.create(staged) ?: run {
                staged.delete()
                return@locked null
            }
            val doc = try {
                PdfImporter.import(source)
            } catch (t: Throwable) {
                runCatching { source.close() }
                throw t
            }
            LoadedPaged(doc, source)
        }

        private fun readEmbeddedNoteFromPdf(
            context: Context,
            uri: Uri,
            codec: DocumentCodec,
            pdfDir: File,
            imageDir: File,
        ): Document? = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val ch = FileInputStream(pfd.fileDescriptor).channel
                val note = when (val found = XnotesPdf.inspect(ch)) {
                    is XnotesPdf.Inspection.Ours -> XnotesPdf.embedded(ch, found)
                    is XnotesPdf.Inspection.Appended -> XnotesPdf.embedded(FileWindow(ch, 0L, found.ownLength), found.own)
                    is XnotesPdf.Inspection.Torn -> XnotesPdf.embedded(FileWindow(ch, 0L, found.ownLength), found.own)
                    XnotesPdf.Inspection.Plain, XnotesPdf.Inspection.Unreadable -> null
                } ?: return@use null
                val input = BufferedInputStream(Channels.newInputStream(note), 64 * 1024)
                codec.read(input, pdfDir, imageDir)
            }
        }.getOrNull()

        private fun resolveDocumentKind(context: Context, uri: Uri, resolvedName: String): DocumentKind {
            DocumentKind.ofName(resolvedName)?.let { return it }
            val head = ByteArray(12)
            val read = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: 0
            }.getOrDefault(0)
            if (read >= 5 && UnifiedPageColor.isPdfMagic(head, read)) return DocumentKind.PDF
            return DocumentKind.NOTE
        }

        private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()

        private fun buildFlowSnapshot(
            doc: Document,
            textMeasurer: AndroidTextMeasurer,
            config: FloatingRenderConfig,
            highlighter: TreeSitterHighlighter?,
            blockingMath: Boolean,
        ): Paged.PublishedFlow {
            val paper = doc.pages.firstOrNull()?.resolvedPageColor(doc, config.globalPageColor)
                ?: config.palette.paper
            val darkPaper = paper.luminance() < 0.5
            val textInk = AiMarkdownNormalizer.contrastInkForPaper(paper)
            val codeTheme = config.codeTheme ?: if (darkPaper) HighlightTheme.DARK else HighlightTheme.LIGHT
            val ruleColor = if (darkPaper) Rgba(120, 126, 138, 255) else Rgba(205, 210, 218, 255)

            val layout = FlowLayout(
                measurer = textMeasurer,
                math = if (blockingMath) MathRendering.Blocking else MathRendering,
            ).apply {
                codeBackground = { codeTheme.background }
                autoColor = { textInk }
                accentColor = { config.palette.accent }
                this.ruleColor = { ruleColor }
                inlineBlocksAfter = { para -> AnchorEngine.inlineBlocksFor(doc, para) }
            }

            if (highlighter != null) {
                val spans = HashMap<Paragraph, List<CodeSpan>>()
                val paragraphs = doc.flow.paragraphs
                var i = 0
                while (i < paragraphs.size) {
                    val lang = paragraphs[i].codeLang
                    if (lang.isNullOrEmpty() || !highlighter.supports(lang)) {
                        i++
                        continue
                    }
                    val start = i
                    while (i < paragraphs.size && paragraphs[i].codeLang == lang) i++
                    val group = paragraphs.subList(start, i)
                    val sorted = highlighter.highlight(group.joinToString("\n") { it.plainText() }, lang)
                        ?.sortedBy { it.start } ?: continue
                    var offset = 0
                    for (p in group) {
                        val len = p.length
                        spans[p] = sorted.mapNotNull { s ->
                            val a = (s.start - offset).coerceAtLeast(0)
                            val b = (s.end - offset).coerceAtMost(len)
                            if (b > a) codeTheme.colorFor(s.capture)?.let { CodeSpan(a, b, it) } else null
                        }
                        offset += len + 1
                    }
                }
                layout.codeSpans = { spans[it] }
            }

            val firstPage = if (doc.pages.size > 1 && doc.pages[0].cover) 1 else 0
            val frame = layout.layout(
                flow = doc.flow,
                pageBoxes = doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight) },
                dpi = doc.dpi,
                firstPage = firstPage,
            )
            val indexOf = HashMap<Page, Int>(doc.pages.size * 2)
            doc.pages.forEachIndexed { idx, page -> indexOf[page] = idx }
            return Paged.PublishedFlow(frame, indexOf)
        }

        private fun clampToContent(region: Rect, w: Double, h: Double): Rect? {
            val l = region.left.coerceAtLeast(0.0)
            val t = region.top.coerceAtLeast(0.0)
            val r = region.right.coerceAtMost(w)
            val b = region.bottom.coerceAtMost(h)
            return if (r > l && b > t) Rect(l, t, r - l, b - t) else null
        }
    }
}
