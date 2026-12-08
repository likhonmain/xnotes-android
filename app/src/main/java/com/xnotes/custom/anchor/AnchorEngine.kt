package com.xnotes.custom.anchor

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Document
import com.xnotes.core.model.GlueFollow
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Stroke
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.PlacedLine
import com.xnotes.core.text.TextFlow
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Binds pen strokes, shapes, and images to flowing Markdown/text paragraphs & characters,
 * tracks character offsets across edits/splits/merges, and repositions items drift-free
 * (including across page boundaries) whenever [FlowFrame] reflows.
 */
object AnchorEngine {

    private const val MOVE_EPS = 0.05
    private const val TEXT_COL_PAD = 24.0
    private const val CHAR_VERT_MIN_REACH = 90.0
    private const val PARA_VERT_REACH = 260.0
    private const val CLUSTER_TIME_MS = 2500L
    private const val CLUSTER_DIST_PX = 140.0

    const val DEFAULT_SPACER_HEIGHT_PX = 240.0
    const val MIN_SPACER_HEIGHT_PX = 60.0
    const val MAX_SPACER_HEIGHT_PX = 1400.0

    private val clusterCounter = AtomicLong(1L)

    /** Ensures future inline block/cluster IDs never collide with IDs deserialized from disk. */
    fun ensureClusterCounterAbove(id: Long) {
        if (id <= 0L) return
        while (true) {
            val cur = clusterCounter.get()
            if (cur > id) return
            if (clusterCounter.compareAndSet(cur, id + 1L)) return
        }
    }

    /** Creates a new anchored blank handwriting space directly below [paraUid]. */
    fun newSpacer(paraUid: String, heightPx: Double = DEFAULT_SPACER_HEIGHT_PX): FlowSpacer = FlowSpacer(
        id = clusterCounter.getAndIncrement(),
        paraUid = paraUid,
        heightPx = heightPx.coerceIn(MIN_SPACER_HEIGHT_PX, MAX_SPACER_HEIGHT_PX),
    )

    /** Per-document handwriting cluster tracker (keeps consecutive strokes on one shared anchor). */
    class ClusterTracker {
        var lastTimeMs: Long = 0L
        var lastPage: Int = -1
        var lastBounds: Rect? = null
        var lastAnchor: FlowAnchor? = null

        fun reset() {
            lastTimeMs = 0L
            lastPage = -1
            lastBounds = null
            lastAnchor = null
        }
    }

    /** Result of syncing all anchored items to a new [FlowFrame]. */
    data class SyncResult(
        val dirtyPages: Set<Page>,
        val pagesAdded: Boolean,
        val movedCount: Int,
    )

    /** Stable item origin invariant under pure `translate(dx, dy)`. Uses rotated bounds for images. */
    fun itemOrigin(item: CanvasItem): Pt = item.bounds().let { Pt(it.left, it.top) }

    /** Resolves an anchor's current `(pageIndex, referencePoint)` in [frame], or null if unplaced/deleted. */
    fun resolveRefPoint(
        flow: TextFlow,
        frame: FlowFrame,
        anchor: FlowAnchor,
        uidToIdx: Map<String, Int>? = null,
        item: CanvasItem? = null,
        doc: Document? = null,
    ): Pair<Int, Pt>? {
        if (anchor.kind == AnchorKind.INLINE_BLOCK) {
            val slot = frame.inlineSlotFor(anchor.paraUid, anchor.clusterId)
            if (slot != null) {
                if (!slot.isSpacer && item != null && item !is ImageItem && doc != null) {
                    val hostAnchor = doc.anchors.entries().firstOrNull { (k, v) ->
                        k is ImageItem && v.kind == AnchorKind.INLINE_BLOCK && v.clusterId == anchor.clusterId
                    }?.second
                    val hostLeft = slot.left + (hostAnchor?.offsetX ?: 0.0)
                    return slot.page to Pt(hostLeft, slot.top)
                }
                return slot.page to Pt(slot.left, slot.top)
            }
        }
        val paraIdx = uidToIdx?.get(anchor.paraUid)
            ?: flow.paragraphs.indexOfFirst { it.uid == anchor.paraUid }
        if (paraIdx < 0 || paraIdx >= flow.paragraphs.size) return null
        val para = flow.paragraphs[paraIdx]
        val off = anchor.charOffset.coerceIn(0, para.length)
        val (pageIdx, line) = frame.placedLineFor(FlowPos(paraIdx, off)) ?: return null
        val pageFlow = frame.pages.getOrNull(pageIdx) ?: return null
        val ref = when (anchor.kind) {
            AnchorKind.CHAR -> Pt(line.caretX(off), line.baseline)
            AnchorKind.PARA -> Pt(pageFlow.contentRect.left, line.top)
            AnchorKind.INLINE_BLOCK -> Pt(pageFlow.contentRect.left, line.bottom)
        }
        return pageIdx to ref
    }

    /** Returns live inline push-text block specs (images + writing spaces) anchored directly after [para]. */
    fun inlineBlocksFor(doc: Document, para: Paragraph): List<FlowLayout.InlineBlockSpec> {
        if (doc.anchors.isEmpty) return emptyList()
        val matches = ArrayList<FlowLayout.InlineBlockSpec>()
        for ((item, anchor) in doc.anchors.entries()) {
            if (item is ImageItem && anchor.kind == AnchorKind.INLINE_BLOCK && anchor.paraUid == para.uid) {
                if (doc.pages.any { p -> p.items.any { it === item } }) {
                    matches.add(FlowLayout.InlineBlockSpec(anchor.clusterId, item.bounds().h, isSpacer = false))
                }
            }
        }
        for (sp in doc.anchors.spacers) {
            if (sp.paraUid == para.uid) {
                matches.add(FlowLayout.InlineBlockSpec(sp.id, sp.heightPx, isSpacer = true))
            }
        }
        if (matches.isEmpty()) return emptyList()
        matches.sortBy { it.blockId }
        return matches
    }

    /** Fingerprint of all live inline push-text images & writing spaces so add/delete/resize/move/undo always reflows. */
    fun inlineBlocksStamp(doc: Document): Long {
        if (doc.anchors.isEmpty) return 0L
        var h = 17L
        val entries = ArrayList<Triple<String, Long, Long>>()
        for ((item, anchor) in doc.anchors.entries()) {
            if (item is ImageItem && anchor.kind == AnchorKind.INLINE_BLOCK) {
                if (doc.pages.any { p -> p.items.any { it === item } }) {
                    val b = item.bounds()
                    val bits = b.h.toRawBits() xor (b.w.toRawBits() * 31L) xor (item.angle.toRawBits() * 131L)
                    entries.add(Triple(anchor.paraUid, anchor.clusterId, bits))
                }
            }
        }
        for (sp in doc.anchors.spacers) {
            entries.add(Triple(sp.paraUid, sp.id, sp.heightPx.toRawBits() xor 0x5A5A5A5AL))
        }
        if (entries.isEmpty()) return 0L
        entries.sortWith(compareBy<Triple<String, Long, Long>> { it.first }.thenBy { it.second })
        for ((uid, id, bits) in entries) {
            h = h * 31L + uid.hashCode()
            h = h * 31L + id
            h = h * 31L + bits
        }
        return h
    }

    /** Binds [item] as a Word-style inline push-text block right below [paraUid]. */
    fun bindInlineImage(
        doc: Document,
        frame: FlowFrame?,
        pageIdx: Int,
        item: ImageItem,
        paraUid: String,
        centerInColumn: Boolean = true,
    ): FlowAnchor {
        val blockId = clusterCounter.getAndIncrement()
        val contentRect = frame?.pages?.getOrNull(pageIdx)?.contentRect
        val b = item.bounds()
        val offsetX = if (contentRect != null) {
            if (centerInColumn) {
                ((contentRect.w - b.w) / 2.0).coerceAtLeast(0.0)
            } else {
                (b.left - contentRect.left).coerceIn(0.0, (contentRect.w - b.w).coerceAtLeast(0.0))
            }
        } else {
            0.0
        }
        val anchor = FlowAnchor(
            kind = AnchorKind.INLINE_BLOCK,
            paraUid = paraUid,
            charOffset = 0,
            offsetX = offsetX,
            offsetY = 0.0,
            clusterId = blockId,
        )
        doc.anchors[item] = anchor
        return anchor
    }

    /**
     * Binds newly placed or manually moved [items] to the nearest flowing text in [frame].
     * When [forcePin] is true (user tapped "Pin to text"), binds even if far from text.
     */
    fun bindItems(
        doc: Document,
        frame: FlowFrame?,
        items: List<Pair<Int, CanvasItem>>,
        isMove: Boolean,
        forcePin: Boolean = false,
        tracker: ClusterTracker? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        if (frame == null || doc.flow.paragraphs.isEmpty() || items.isEmpty()) return 0
        val uidToIdx = buildUidMap(doc.flow)
        var boundCount = 0

        // When moving a multi-item selection together (e.g., an image + strokes or a handwriting cluster),
        // bind the primary item first and let companions share the same anchor if they are strokes.
        var sharedGroupAnchor: FlowAnchor? = null
        var sharedGroupRef: Pair<Int, Pt>? = null

        for ((pageIdx, item) in items) {
            if (item is ConnectorItem) continue
            val existing = doc.anchors[item]
            // On a manual move of a previously unanchored item (unless forcePin), only anchor if it lands near text.
            val anchor = computeAnchorForItem(
                doc = doc,
                frame = frame,
                pageIdx = pageIdx,
                item = item,
                isMove = isMove,
                forcePin = forcePin || existing != null,
                tracker = if (isMove) null else tracker,
                nowMs = nowMs,
                uidToIdx = uidToIdx,
                sharedAnchor = if (isMove && items.size > 1 && item is Stroke) sharedGroupAnchor else null,
                sharedRef = if (isMove && items.size > 1 && item is Stroke) sharedGroupRef else null,
            )
            if (anchor != null) {
                doc.anchors[item] = anchor
                boundCount++
                // If an INLINE_BLOCK image was moved to a different paragraph, carry any overlay strokes with it.
                if (isMove && item is ImageItem && existing?.kind == AnchorKind.INLINE_BLOCK &&
                    anchor.kind == AnchorKind.INLINE_BLOCK && existing.paraUid != anchor.paraUid
                ) {
                    doc.anchors.transformAll { other, otherAnchor ->
                        if (other !== item && otherAnchor.kind == AnchorKind.INLINE_BLOCK &&
                            otherAnchor.clusterId == anchor.clusterId
                        ) {
                            otherAnchor.copy(paraUid = anchor.paraUid)
                        } else {
                            otherAnchor
                        }
                    }
                }
                if (sharedGroupAnchor == null) {
                    sharedGroupAnchor = anchor
                    sharedGroupRef = resolveRefPoint(doc.flow, frame, anchor, uidToIdx, item, doc)
                }
                if (!isMove && item is Stroke && tracker != null) {
                    tracker.lastTimeMs = nowMs
                    tracker.lastPage = pageIdx
                    tracker.lastBounds = item.bounds()
                    tracker.lastAnchor = anchor
                }
            } else if (isMove && existing != null) {
                // Moved onto a blank page with no text: detach cleanly so it stays where dropped.
                doc.anchors.remove(item)
            }
        }
        return boundCount
    }

    private fun computeAnchorForItem(
        doc: Document,
        frame: FlowFrame,
        pageIdx: Int,
        item: CanvasItem,
        isMove: Boolean,
        forcePin: Boolean,
        tracker: ClusterTracker?,
        nowMs: Long,
        uidToIdx: Map<String, Int>,
        sharedAnchor: FlowAnchor?,
        sharedRef: Pair<Int, Pt>?,
    ): FlowAnchor? {
        val origin = itemOrigin(item)
        val bounds = item.bounds()

        // 0. Moving or resizing an existing INLINE_BLOCK image: preserve INLINE_BLOCK & clusterId!
        val existing = doc.anchors[item]
        if (isMove && item is ImageItem && existing != null && existing.kind == AnchorKind.INLINE_BLOCK) {
            val pageFlow0 = frame.pages.getOrNull(pageIdx)
            val contentRect0 = pageFlow0?.contentRect
            val oldSlot = frame.inlineSlotFor(existing.paraUid, existing.clusterId)
            val newOffsetX = if (contentRect0 != null) {
                (origin.x - contentRect0.left).coerceIn(0.0, (contentRect0.w - bounds.w).coerceAtLeast(0.0))
            } else {
                existing.offsetX
            }
            // Pure resize, rotate, or horizontal slide on same page: keep exact same paragraph anchor.
            // Use generous tolerance around either the old slot top or center so rotating/resizing from
            // a corner never accidentally re-anchors the inline image onto a different paragraph!
            val oldCenterY = oldSlot?.let { it.top + it.height / 2.0 }
            val sameSlotBand = oldSlot != null && oldSlot.page == pageIdx &&
                (abs(origin.y - oldSlot.top) <= 64.0 ||
                    (oldCenterY != null && abs(bounds.centerY - oldCenterY) <= maxOf(oldSlot.height, bounds.h) * 0.65 + 48.0))
            if (sameSlotBand) {
                return existing.copy(offsetX = newOffsetX, offsetY = 0.0)
            }
            // Vertical drag to a new spot: bind below the paragraph above the drop center.
            val lines0 = pageFlow0?.lines.orEmpty()
            val targetLine = if (lines0.isNotEmpty()) {
                lines0.lastOrNull { it.top <= bounds.center.y } ?: lines0.first()
            } else {
                nearestLineAcrossPages(frame, pageIdx)?.second
            }
            val targetPara = targetLine?.let { doc.flow.paragraphs.getOrNull(it.paraIndex) }
            return existing.copy(
                paraUid = targetPara?.uid ?: existing.paraUid,
                charOffset = 0,
                offsetX = newOffsetX,
                offsetY = 0.0,
            )
        }

        // 1. Moving multiple strokes together: keep them locked to the same anchor.
        if (sharedAnchor != null && sharedRef != null && sharedRef.first == pageIdx) {
            return sharedAnchor.copy(
                offsetX = origin.x - sharedRef.second.x,
                offsetY = origin.y - sharedRef.second.y,
            )
        }

        // 2. Drawing a stroke on top of an already-anchored ImageItem: inherit the image's anchor
        //    so labels/arrows drawn over a diagram stay permanently locked to that diagram!
        if (!isMove && item !is ImageItem) {
            val page = doc.pages.getOrNull(pageIdx)
            if (page != null) {
                val hostImage = page.items.lastOrNull { other ->
                    other !== item && other is ImageItem && doc.anchors.contains(other) &&
                        other.bounds().outset(16.0).intersects(bounds)
                } as? ImageItem
                if (hostImage != null) {
                    val imgAnchor = doc.anchors[hostImage]!!
                    if (imgAnchor.kind == AnchorKind.INLINE_BLOCK) {
                        val hostBounds = hostImage.bounds()
                        return imgAnchor.copy(
                            offsetX = origin.x - hostBounds.left,
                            offsetY = origin.y - hostBounds.top,
                        )
                    }
                    val imgRef = resolveRefPoint(doc.flow, frame, imgAnchor, uidToIdx, hostImage, doc)
                    if (imgRef != null && imgRef.first == pageIdx) {
                        return imgAnchor.copy(
                            offsetX = origin.x - imgRef.second.x,
                            offsetY = origin.y - imgRef.second.y,
                        )
                    }
                }
            }
        }

        // 2b. Drawing or dropping a stroke/shape inside an anchored writing space: lock it to that spacer
        //     so handwritten derivations move & cross pages together with the writing space!
        if (item !is ImageItem) {
            val hostSpacer = frame.inlineSlots.firstOrNull { slot ->
                slot.isSpacer && slot.page == pageIdx &&
                    bounds.right >= slot.left - TEXT_COL_PAD &&
                    bounds.left <= slot.left + slot.width + TEXT_COL_PAD &&
                    bounds.center.y in (slot.top - 12.0)..(slot.top + slot.height + 12.0)
            }
            if (hostSpacer != null) {
                return FlowAnchor(
                    kind = AnchorKind.INLINE_BLOCK,
                    paraUid = hostSpacer.paraUid,
                    charOffset = 0,
                    offsetX = origin.x - hostSpacer.left,
                    offsetY = origin.y - hostSpacer.top,
                    clusterId = hostSpacer.blockId,
                )
            }
        }

        // 3. Multi-stroke handwriting clustering: strokes written closely in time & space share one anchor.
        if (!isMove && item is Stroke && tracker != null) {
            val prevAnchor = tracker.lastAnchor
            val prevBounds = tracker.lastBounds
            if (prevAnchor != null && prevBounds != null &&
                tracker.lastPage == pageIdx &&
                nowMs - tracker.lastTimeMs in 0..CLUSTER_TIME_MS &&
                rectDistance(prevBounds, bounds) <= CLUSTER_DIST_PX
            ) {
                val ref = resolveRefPoint(doc.flow, frame, prevAnchor, uidToIdx, item, doc)
                if (ref != null && ref.first == pageIdx) {
                    val cid = if (prevAnchor.clusterId != 0L) prevAnchor.clusterId else clusterCounter.getAndIncrement()
                    return prevAnchor.copy(
                        offsetX = origin.x - ref.second.x,
                        offsetY = origin.y - ref.second.y,
                        clusterId = cid,
                    )
                }
            }
        }

        // 4. Find nearest laid-out flow line on this page (or nearest page with flow if forcePin).
        val pageFlow = frame.pages.getOrNull(pageIdx)
        val lines = pageFlow?.lines.orEmpty()
        if (lines.isEmpty()) {
            if (!forcePin) return null
            val fallback = nearestLineAcrossPages(frame, pageIdx) ?: return null
            val para = doc.flow.paragraphs.getOrNull(fallback.second.paraIndex) ?: return null
            val refX = frame.pages[fallback.first].contentRect.left
            val refY = fallback.second.top
            return FlowAnchor(
                kind = AnchorKind.PARA,
                paraUid = para.uid,
                charOffset = fallback.second.startChar,
                offsetX = origin.x - refX,
                offsetY = origin.y - refY,
                clusterId = clusterCounter.getAndIncrement(),
            )
        }

        val center = bounds.center
        val nearest = lines.minByOrNull { line -> verticalDist(center.y, line.top, line.bottom) } ?: return null
        val vDist = verticalDist(center.y, nearest.top, nearest.bottom)
        val para = doc.flow.paragraphs.getOrNull(nearest.paraIndex) ?: return null
        val contentRect = pageFlow!!.contentRect

        // Images (and forced pins) use PARA anchoring so they track vertical flow & page crossings
        // cleanly without jumping sideways when words wrap.
        if (item is ImageItem || forcePin) {
            val ref = Pt(contentRect.left, nearest.top)
            return FlowAnchor(
                kind = AnchorKind.PARA,
                paraUid = para.uid,
                charOffset = nearest.startChar,
                offsetX = origin.x - ref.x,
                offsetY = origin.y - ref.y,
                clusterId = clusterCounter.getAndIncrement(),
            )
        }

        val overlapsTextCol = bounds.right >= contentRect.left - TEXT_COL_PAD &&
            bounds.left <= contentRect.right + TEXT_COL_PAD
        val charReach = maxOf(nearest.height * 2.0, CHAR_VERT_MIN_REACH)

        if (overlapsTextCol && vDist <= charReach) {
            // Snap to start of the word or math formula under the stroke center so wrapping keeps circles centered!
            val rawOff = nearest.offsetAt(center.x)
            val snappedOff = snapToWordOrMathStart(para, rawOff)
            val refX = nearest.caretX(snappedOff)
            val refY = nearest.baseline
            return FlowAnchor(
                kind = AnchorKind.CHAR,
                paraUid = para.uid,
                charOffset = snappedOff,
                offsetX = origin.x - refX,
                offsetY = origin.y - refY,
                clusterId = clusterCounter.getAndIncrement(),
            )
        }

        if (vDist <= PARA_VERT_REACH) {
            val ref = Pt(contentRect.left, nearest.top)
            return FlowAnchor(
                kind = AnchorKind.PARA,
                paraUid = para.uid,
                charOffset = nearest.startChar,
                offsetX = origin.x - ref.x,
                offsetY = origin.y - ref.y,
                clusterId = clusterCounter.getAndIncrement(),
            )
        }

        return null
    }

    /** Snaps [offset] to the start of the enclosing math formula or word in [para]. */
    private fun snapToWordOrMathStart(para: Paragraph, offset: Int): Int {
        val len = para.length
        if (len == 0) return 0
        val clamped = offset.coerceIn(0, len)
        // If inside a math run, anchor to the start of that math formula.
        var at = 0
        for (run in para.runs) {
            val end = at + run.text.length
            if (run.style.math && clamped in at..end) return at
            at = end
        }
        // Otherwise snap to the start of the word containing clamped.
        val text = para.plainText()
        var idx = clamped.coerceAtMost(len - 1)
        if (text[idx].isWhitespace() && idx > 0 && !text[idx - 1].isWhitespace()) idx--
        if (text[idx].isWhitespace()) return clamped
        while (idx > 0 && !text[idx - 1].isWhitespace()) idx--
        return idx
    }

    private fun verticalDist(y: Double, top: Double, bottom: Double): Double = when {
        y < top -> top - y
        y > bottom -> y - bottom
        else -> 0.0
    }

    private fun rectDistance(a: Rect, b: Rect): Double {
        val dx = maxOf(0.0, maxOf(a.left - b.right, b.left - a.right))
        val dy = maxOf(0.0, maxOf(a.top - b.bottom, b.top - a.bottom))
        return kotlin.math.hypot(dx, dy)
    }

    private fun nearestLineAcrossPages(frame: FlowFrame, pageIdx: Int): Pair<Int, PlacedLine>? {
        for (delta in 1 until frame.pages.size) {
            val prev = pageIdx - delta
            if (prev >= 0 && frame.pages[prev].lines.isNotEmpty()) {
                return prev to frame.pages[prev].lines.last()
            }
            val next = pageIdx + delta
            if (next < frame.pages.size && frame.pages[next].lines.isNotEmpty()) {
                return next to frame.pages[next].lines.first()
            }
        }
        return null
    }

    // --- Text-edit offset & split/merge tracking ---

    /** Updates anchor offsets after a single-paragraph edit replacing `[from, to)` with [insertLen] chars. */
    fun onSingleParaEdit(
        anchors: AnchorRegistry,
        paraUid: String,
        from: Int,
        to: Int,
        insertLen: Int,
    ): Boolean {
        if (anchors.isEmpty) return false
        val delta = insertLen - (to - from)
        if (delta == 0 && from == to) return false
        return anchors.transformAll { _, a ->
            if (a.paraUid != paraUid || a.kind == AnchorKind.INLINE_BLOCK) {
                a
            } else {
                val nextOff = when {
                    a.charOffset >= to -> (a.charOffset + delta).coerceAtLeast(0)
                    a.charOffset > from -> from
                    else -> a.charOffset
                }
                if (nextOff == a.charOffset) a else a.copy(charOffset = nextOff)
            }
        }
    }

    /**
     * Updates anchor paragraph UIDs and offsets after a multi-paragraph replace/split/merge in `FlowEditor`.
     *
     * - Single-paragraph Enter split:
     *   - If split happened at `startOffset == 0` with non-empty tail (`head` empty), `newParas.last()`
     *     inherited `first.uid` (so all anchors stay with the pushed-down paragraph, shifted by `tailStartOffset`).
     *   - Otherwise `newParas.first()` kept `first.uid`, and anchors at `>= startOffset` (when `tail` is
     *     non-empty) or `> startOffset` migrate to `newParas.last().uid`.
     * - Multi-paragraph merge (Backspace / cross-paragraph delete):
     *   - `first.uid` anchors past `startOffset` clamp to `startOffset`.
     *   - `last.uid` anchors at `>= endOffset` migrate to `newParas.last().uid` with offset
     *     `(old - endOffset) + tailStartOffset`.
     */
    fun onMultiParaEdit(
        anchors: AnchorRegistry,
        firstUid: String,
        lastUid: String,
        startOffset: Int,
        endOffset: Int,
        newFirstUid: String,
        newLastUid: String,
        tailStartOffset: Int,
        hasTail: Boolean,
        pushedWholeParaDown: Boolean,
    ): Boolean {
        if (anchors.isEmpty) return false
        val samePara = firstUid == lastUid
        val itemsChanged = anchors.transformAll { _, a ->
            if (a.kind == AnchorKind.INLINE_BLOCK) {
                when {
                    samePara && a.paraUid == firstUid -> when {
                        pushedWholeParaDown -> a.copy(paraUid = newLastUid)
                        hasTail && newFirstUid != newLastUid -> a.copy(paraUid = newLastUid)
                        else -> a.copy(paraUid = newFirstUid)
                    }
                    !samePara && a.paraUid == lastUid -> a.copy(paraUid = newLastUid)
                    !samePara && a.paraUid == firstUid -> a.copy(paraUid = newFirstUid)
                    else -> a
                }
            } else when {
                samePara && a.paraUid == firstUid -> {
                    if (pushedWholeParaDown) {
                        // Whole paragraph moved down into newLastUid (which kept firstUid).
                        val nextOff = (a.charOffset + tailStartOffset).coerceAtLeast(0)
                        a.copy(paraUid = newLastUid, charOffset = nextOff)
                    } else if (newFirstUid != newLastUid && (a.charOffset > startOffset || (hasTail && a.charOffset == startOffset))) {
                        val nextOff = (a.charOffset - endOffset + tailStartOffset).coerceAtLeast(0)
                        a.copy(paraUid = newLastUid, charOffset = nextOff)
                    } else if (a.charOffset > startOffset) {
                        a.copy(paraUid = newFirstUid, charOffset = startOffset)
                    } else {
                        a
                    }
                }
                !samePara && a.paraUid == firstUid -> {
                    if (a.charOffset > startOffset) a.copy(paraUid = newFirstUid, charOffset = startOffset) else a
                }
                !samePara && a.paraUid == lastUid -> {
                    if (a.charOffset >= endOffset) {
                        val nextOff = (a.charOffset - endOffset + tailStartOffset).coerceAtLeast(0)
                        a.copy(paraUid = newLastUid, charOffset = nextOff)
                    } else {
                        a
                    }
                }
                else -> a
            }
        }
        var spacersChanged = false
        for (i in anchors.spacers.indices) {
            val s = anchors.spacers[i]
            val nextUid = when {
                samePara && s.paraUid == firstUid -> when {
                    pushedWholeParaDown -> newLastUid
                    hasTail && newFirstUid != newLastUid -> newLastUid
                    else -> newFirstUid
                }
                !samePara && s.paraUid == lastUid -> newLastUid
                !samePara && s.paraUid == firstUid -> newFirstUid
                else -> s.paraUid
            }
            if (nextUid != s.paraUid) {
                anchors.spacers[i] = s.copy(paraUid = nextUid)
                spacersChanged = true
            }
        }
        return itemsChanged || spacersChanged
    }

    // --- Reflow synchronization ---

    /**
     * Repositions every anchored item in [doc] to match its resolved anchor in [frame].
     * Automatically migrates items across page boundaries (e.g., Page 7 -> Page 8),
     * appends pages if needed, and keeps glued connectors attached.
     */
    fun syncToFrame(doc: Document, frame: FlowFrame): SyncResult {
        if (doc.anchors.isEmpty) return SyncResult(emptySet(), pagesAdded = false, movedCount = 0)
        val uidToIdx = buildUidMap(doc.flow)
        val dirtyPages = HashSet<Page>()
        var pagesAdded = false
        var movedCount = 0

        data class PlannedMove(
            val item: CanvasItem,
            val fromPageIdx: Int,
            val toPageIdx: Int,
            val dx: Double,
            val dy: Double,
        )

        val moves = ArrayList<PlannedMove>()
        for (pageIdx in doc.pages.indices) {
            val page = doc.pages[pageIdx]
            for (item in page.items) {
                val anchor = doc.anchors[item] ?: continue
                val (targetPageIdx, refPt) = resolveRefPoint(doc.flow, frame, anchor, uidToIdx, item, doc) ?: continue
                val targetX = refPt.x + anchor.offsetX
                val targetY = refPt.y + anchor.offsetY
                val cur = itemOrigin(item)
                val dx = targetX - cur.x
                val dy = targetY - cur.y
                if (targetPageIdx != pageIdx || abs(dx) > MOVE_EPS || abs(dy) > MOVE_EPS) {
                    moves.add(PlannedMove(item, pageIdx, targetPageIdx, dx, dy))
                }
            }
        }

        if (moves.isEmpty()) return SyncResult(emptySet(), pagesAdded = false, movedCount = 0)

        // Ensure all target pages exist before migrating items.
        val maxTargetPage = moves.maxOf { it.toPageIdx }
        while (doc.pages.size <= maxTargetPage) {
            val (w, h) = doc.blankPageSize(doc.pages.lastOrNull())
            doc.pages.add(Page(w, h))
            pagesAdded = true
        }

        // Apply moves grouped by source page so glued connectors stay in sync per page.
        val bySourcePage = moves.groupBy { it.fromPageIdx }
        for ((fromIdx, pageMoves) in bySourcePage) {
            val fromPage = doc.pages[fromIdx]
            // Same-page movers can carry glued connectors with them via GlueFollow.
            val samePageMoves = pageMoves.filter { it.toPageIdx == fromIdx }
            val crossPageMoves = pageMoves.filter { it.toPageIdx != fromIdx }

            if (samePageMoves.isNotEmpty()) {
                val movedSet = IdentityHashMap<CanvasItem, Boolean>()
                for (m in samePageMoves) movedSet[m.item] = true
                // Group by identical (dx, dy) deltas for crisp connector updates.
                for (m in samePageMoves) {
                    val follow = GlueFollow.of(listOf(m.item), fromPage.items, { it in fromPage.items }, rigid = false)
                    m.item.translate(m.dx, m.dy)
                    follow.follow(Affine.translateBy(m.dx, m.dy))
                    follow.settle()
                    movedCount++
                }
                dirtyPages.add(fromPage)
            }

            if (crossPageMoves.isNotEmpty()) {
                for (m in crossPageMoves) {
                    val toPage = doc.pages[m.toPageIdx]
                    if (fromPage.items.remove(m.item)) {
                        m.item.translate(m.dx, m.dy)
                        toPage.items.add(m.item)
                        dirtyPages.add(fromPage)
                        dirtyPages.add(toPage)
                        movedCount++
                    }
                }
            }
        }

        return SyncResult(dirtyPages, pagesAdded, movedCount)
    }

    private fun buildUidMap(flow: TextFlow): Map<String, Int> {
        val map = HashMap<String, Int>(flow.paragraphs.size * 2)
        flow.paragraphs.forEachIndexed { i, p -> map[p.uid] = i }
        return map
    }
}
