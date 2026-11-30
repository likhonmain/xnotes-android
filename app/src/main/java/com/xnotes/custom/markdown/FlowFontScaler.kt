package com.xnotes.custom.markdown

import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.FlowEditParagraph
import com.xnotes.core.history.ParaSnapshot
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.TextFlow
import kotlin.math.abs
import kotlin.math.round

/**
 * Proportional font-size readout and +/- stepping for flowing Markdown/rich text.
 *
 * Fixes two issues with flat per-run sizing:
 * 1. Selecting all text (or a span containing headings + body) scales `flow.defaultSizePt` and
 *    every run proportionally so H1..H6 headings keep their exact visual hierarchy relative to the
 *    body font size instead of collapsing to one uniform size.
 * 2. Reading the displayed size skips empty leading paragraphs and reads `flow.defaultSizePt` on
 *    full-document selections so repeated `-` / `+` taps step cleanly every single time.
 */
object FlowFontScaler {

    const val MIN_PT = 6.0
    const val MAX_PT = 96.0

    /** True when [range] selects the entire non-empty [flow]. */
    fun coversAll(flow: TextFlow, range: FlowRange): Boolean {
        if (flow.isEmpty) return false
        val r = range.normalized()
        return !r.collapsed && r.start == FlowPos.START && r.end == flow.endPos()
    }

    /**
     * Size (in pt) displayed on the format bar's stepper.
     * - Full-flow selection (`Select all`): reports the document's base `flow.defaultSizePt`.
     * - Collapsed caret: reports pending style, else caret run size, else paragraph default size.
     * - Partial selection: scans forward from `range.start` to the first non-empty character so
     *   an empty leading line never pins the readout to a stale default.
     */
    fun shownSizePt(flow: TextFlow, range: FlowRange, pendingStyle: CharStyle?): Double {
        if (flow.paragraphs.isEmpty()) return flow.defaultSizePt
        val r = range.normalized()
        if (r.collapsed) {
            val para = flow.paragraphs.getOrNull(r.start.para)
            val style = pendingStyle ?: FlowEditor(flow).charStyleAt(r.start)
            return style.sizePt ?: para?.textSizePt(flow) ?: flow.defaultSizePt
        }
        if (coversAll(flow, r)) {
            return flow.defaultSizePt
        }
        // Scan selected spans for the first non-empty text character.
        val editor = FlowEditor(flow)
        val clamped = FlowRange(editor.clamp(r.start), editor.clamp(r.end))
        val spans = CellIndex(flow.paragraphs).spans(flow.paragraphs, clamped)
        for (span in spans) {
            val para = flow.paragraphs.getOrNull(span.para) ?: continue
            if (span.to > span.from && para.length > 0) {
                val style = editor.styleAtRangeStart(FlowRange(FlowPos(span.para, span.from), FlowPos(span.para, span.to)))
                return style.sizePt ?: para.textSizePt(flow)
            }
        }
        val firstPara = flow.paragraphs.getOrNull(clamped.start.para)
        return firstPara?.textSizePt(flow) ?: flow.defaultSizePt
    }

    /**
     * Step font sizes across [range] by [delta] pt, returning an undoable [Command] (already
     * applied to [flow]) or `null` if nothing changed.
     */
    fun adjustSize(
        flow: TextFlow,
        range: FlowRange,
        delta: Double,
        minPt: Double = MIN_PT,
        maxPt: Double = MAX_PT,
    ): Command? {
        if (delta == 0.0 || flow.paragraphs.isEmpty()) return null
        val r = range.normalized()
        if (r.collapsed) return null

        // Case 1: Full-document selection (Select All) -> step flow.defaultSizePt and scale any
        // explicit per-run overrides proportionally while leaving inherited headings/body null so
        // headings keep exact HEADING_SCALE ratios forever.
        if (coversAll(flow, r)) {
            val oldBase = flow.defaultSizePt
            val newBase = roundTenth((oldBase + delta).coerceIn(minPt, maxPt))
            if (abs(newBase - oldBase) < 1e-6) return null
            val ratio = newBase / oldBase.coerceAtLeast(1.0)

            flow.defaultSizePt = newBase
            flow.reshapeAll()
            val baseCmd = object : Command {
                override fun undo() {
                    flow.defaultSizePt = oldBase
                    flow.reshapeAll()
                }
                override fun redo() {
                    flow.defaultSizePt = newBase
                    flow.reshapeAll()
                }
            }

            val runCmds = mutableListOf<Command>()
            for (para in flow.paragraphs) {
                if (para.runs.none { it.style.sizePt != null }) continue
                val before = ParaSnapshot.of(para)
                val paraBase = para.textSizePt(flow)
                for (run in para.runs) {
                    val explicit = run.style.sizePt ?: continue
                    val scaled = roundTenth((explicit * ratio).coerceIn(minPt, maxPt))
                    // If the scaled explicit override matches the paragraph's own default (or heading)
                    // size, clear it back to null so future base adjustments track cleanly.
                    val nextPt = if (abs(scaled - paraBase) < 0.05) null else scaled
                    if (run.style.sizePt != nextPt) {
                        run.style = run.style.copy(sizePt = nextPt)
                    }
                }
                if (!before.matches(para)) {
                    para.touch()
                    runCmds += FlowEditParagraph(para, before, ParaSnapshot.of(para))
                }
            }
            return if (runCmds.isEmpty()) baseCmd else CompositeCommand(listOf(baseCmd) + runCmds)
        }

        // Case 2: Partial selection -> scale proportionally relative to the selection's anchor size
        // so selecting a heading + body paragraphs preserves the heading's relative scale.
        val editor = FlowEditor(flow)
        val clamped = FlowRange(editor.clamp(r.start), editor.clamp(r.end))
        val spans = CellIndex(flow.paragraphs).spans(flow.paragraphs, clamped)
            .filter { it.to > it.from }
        if (spans.isEmpty()) return null

        val refSize = shownSizePt(flow, clamped, null).coerceAtLeast(1.0)
        val newRef = roundTenth((refSize + delta).coerceIn(minPt, maxPt))
        if (abs(newRef - refSize) < 1e-6) return null
        val ratio = newRef / refSize

        // Check if every selected character shares the exact same effective size (single-size span):
        // when uniform, stepping directly to newRef avoids rounding jitter; when mixed (e.g. heading + body),
        // multiply each run's effective size by ratio so relative hierarchy stays intact!
        val distinctSizes = LinkedHashSet<Long>()
        for (span in spans) {
            val para = flow.paragraphs[span.para]
            val paraPt = para.textSizePt(flow)
            var pos = 0
            for (run in para.runs) {
                val end = pos + run.text.length
                if (end > span.from && pos < span.to) {
                    val eff = run.style.sizePt ?: paraPt
                    distinctSizes += round(eff * 10.0).toLong()
                }
                pos = end
            }
        }
        val uniform = distinctSizes.size <= 1

        val cmds = mutableListOf<Command>()
        for (span in spans) {
            val para = flow.paragraphs[span.para]
            val paraBase = para.textSizePt(flow)
            val subRange = FlowRange(FlowPos(span.para, span.from), FlowPos(span.para, span.to))
            val cmd = editor.setCharStyle(subRange) { style ->
                val cur = style.sizePt ?: paraBase
                val next = if (uniform) {
                    newRef
                } else {
                    roundTenth((cur * ratio).coerceIn(minPt, maxPt))
                }
                val stored = if (abs(next - paraBase) < 0.05) null else next
                style.copy(sizePt = stored)
            }
            if (cmd != null) cmds += cmd
        }
        return when {
            cmds.isEmpty() -> null
            cmds.size == 1 -> cmds[0]
            else -> CompositeCommand(cmds)
        }
    }

    private fun roundTenth(v: Double): Double = round(v * 10.0) / 10.0
}
