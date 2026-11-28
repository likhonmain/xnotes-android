package com.xnotes.custom.markdown

import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowQuote
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TableBlock
import com.xnotes.core.text.TextFlow

/**
 * Serializes XNotes's [TextFlow] back into clean GitHub-Flavoured Markdown + LaTeX so users can
 * inspect/edit raw Markdown source (Obsidian-style Source Mode) or copy/export edited notes back
 * to Markdown Render Studio / Obsidian.
 */
object FlowToMarkdown {

    fun serialize(flow: TextFlow, range: FlowRange? = null): String {
        val partialFirstStart: Int
        val paras: List<Paragraph> = if (range == null || range.collapsed) {
            partialFirstStart = 0
            flow.paragraphs
        } else if (flow.paragraphs.isEmpty()) {
            partialFirstStart = 0
            emptyList()
        } else {
            val r = range.normalized()
            val s = r.start.para.coerceIn(0, flow.paragraphs.lastIndex)
            val e = r.end.para.coerceIn(s, flow.paragraphs.lastIndex)
            partialFirstStart = r.start.offset.coerceAtLeast(0)
            if (s == e) {
                val p = flow.paragraphs[s]
                listOf(sliceParagraph(p, r.start.offset, r.end.offset))
            } else {
                val outList = ArrayList<Paragraph>(e - s + 1)
                val first = flow.paragraphs[s]
                outList.add(sliceParagraph(first, r.start.offset, first.length))
                for (k in (s + 1) until e) outList.add(flow.paragraphs[k])
                val last = flow.paragraphs[e]
                outList.add(sliceParagraph(last, 0, r.end.offset))
                outList
            }
        }
        if (paras.isEmpty()) return ""
        // Single mid-paragraph selection: return inline Markdown/LaTeX directly without block prefixes.
        if (range != null && !range.collapsed && paras.size == 1 && partialFirstStart > 0) {
            return serializeRuns(paras[0].runs, inHeading = paras[0].headingLevel > 0)
        }

        val cells = CellIndex(paras)
        val out = StringBuilder()
        var i = 0
        var activeQuote: FlowQuote? = null
        var orderedCounter = HashMap<Int, Int>()

        while (i < paras.size) {
            val tableBlock = cells.blockAt(i)
            if (tableBlock != null && tableBlock.first == i) {
                activeQuote = null
                orderedCounter.clear()
                appendTable(out, tableBlock, paras)
                i = tableBlock.last + 1
                if (i < paras.size) out.append('\n')
                continue
            }

            val p = paras[i]
            if (p.breakBefore) {
                activeQuote = null
                out.append("\\newpage\n\n")
            }

            // Fenced code block: group contiguous paragraphs sharing codeLang.
            val lang = p.codeLang
            if (lang != null) {
                activeQuote = null
                orderedCounter.clear()
                val indent = "  ".repeat(p.indent)
                val codeLines = ArrayList<String>()
                var j = i
                while (j < paras.size && paras[j].codeLang == lang && paras[j].indent == p.indent && !paras[j].breakBefore || j == i) {
                    codeLines.add(paras[j].plainText())
                    j++
                    if (j < paras.size && (paras[j].codeLang != lang || paras[j].indent != p.indent || paras[j].breakBefore)) break
                }
                val maxTicks = codeLines.maxOfOrNull { line ->
                    Regex("`{3,}").findAll(line).maxOfOrNull { it.value.length } ?: 0
                } ?: 0
                val fence = "`".repeat(maxOf(3, maxTicks + 1))
                out.append(indent).append(fence).append(lang).append('\n')
                for (cl in codeLines) out.append(indent).append(cl).append('\n')
                out.append(indent).append(fence).append('\n')
                i = j
                if (i < paras.size) out.append('\n')
                continue
            }

            val quotePrefix = if (p.quote != null) {
                val q = p.quote!!
                if (activeQuote !== q) {
                    activeQuote = q
                    q.kind?.let { kind ->
                        out.append("> [!").append(kind.id.uppercase()).append("]\n")
                    }
                }
                "> "
            } else {
                activeQuote = null
                ""
            }

            if (p.rule) {
                orderedCounter.clear()
                out.append(quotePrefix).append("  ".repeat(p.indent)).append("---\n")
                i++
                continue
            }

            // Lone display math paragraph
            if (p.runs.size == 1 && p.runs[0].style.math && p.runs[0].style.mathDisplay && p.list == ListKind.NONE && p.headingLevel == 0) {
                val pad = quotePrefix + "  ".repeat(p.indent)
                out.append(pad).append("$$\n")
                out.append(pad).append(p.runs[0].text.trim()).append('\n')
                out.append(pad).append("$$\n")
                i++
                continue
            }

            val indentStr = "  ".repeat(p.indent)
            val listPrefix = when (p.list) {
                ListKind.NONE -> {
                    if (p.length > 0) orderedCounter.clear()
                    ""
                }
                ListKind.BULLET -> "- "
                ListKind.CHECK -> if (p.checked) "- [x] " else "- [ ] "
                ListKind.ORDERED -> {
                    val n = p.listStart ?: ((orderedCounter[p.indent] ?: 0) + 1)
                    orderedCounter[p.indent] = n
                    "$n. "
                }
            }

            val headingPrefix = if (p.headingLevel > 0) "#".repeat(p.headingLevel) + " " else ""
            val body = serializeRuns(p.runs, inHeading = p.headingLevel > 0)
            out.append(quotePrefix).append(indentStr).append(listPrefix).append(headingPrefix).append(body).append('\n')
            i++
        }
        return out.toString().trimEnd('\n')
    }

    private fun appendTable(out: StringBuilder, b: TableBlock, paras: List<Paragraph>) {
        fun cellText(r: Int, c: Int): String {
            if (!b.hasCell(r, c)) return ""
            val parts = (b.cellFirstPara(r, c)..b.cellLastPara(r, c)).map { pi ->
                serializeRuns(paras[pi].runs, inHeading = false).replace("|", "\\|")
            }
            return parts.joinToString("<br>").trim()
        }
        fun rowLine(r: Int): String =
            (0 until b.cols).joinToString(" | ", prefix = "| ", postfix = " |") { c -> cellText(r, c) }

        out.append(rowLine(0)).append('\n')
        val aligns = (0 until b.cols).map { c ->
            val align = if (b.hasCell(0, c)) paras[b.cellFirstPara(0, c)].align else ParaAlign.LEFT
            when (align) {
                ParaAlign.CENTER -> ":---:"
                ParaAlign.RIGHT -> "---:"
                else -> "---"
            }
        }
        out.append(aligns.joinToString(" | ", prefix = "| ", postfix = " |")).append('\n')
        for (r in 1 until b.rows) {
            out.append(rowLine(r)).append('\n')
        }
    }

    private fun serializeRuns(runs: List<Run>, inHeading: Boolean): String {
        if (runs.isEmpty()) return ""
        val sb = StringBuilder()
        for (run in runs) {
            sb.append(serializeRun(run.text, run.style, inHeading))
        }
        return sb.toString()
    }

    private fun serializeRun(text: String, s: CharStyle, inHeading: Boolean): String {
        if (text.isEmpty()) return ""
        if (s.math) {
            return if (s.mathDisplay) "$$${text}$$" else "$${text}$"
        }
        if (s.code) {
            val maxTicks = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0
            val ticks = "`".repeat(maxTicks + 1)
            val pad = if (text.startsWith('`') || text.endsWith('`')) " " else ""
            return "$ticks$pad$text$pad$ticks"
        }

        // Keep leading/trailing spaces outside emphasis delimiters so Markdown parses cleanly.
        val leadLen = text.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) text.length else it }
        if (leadLen == text.length) return text
        val trailStart = text.indexOfLast { !it.isWhitespace() } + 1
        val lead = text.substring(0, leadLen)
        val core = text.substring(leadLen, trailStart)
        val trail = text.substring(trailStart)

        var out = core
        val emitBold = s.bold && !inHeading
        if (emitBold && s.italic) {
            out = "***$out***"
        } else if (emitBold) {
            out = "**$out**"
        } else if (s.italic) {
            out = "*$out*"
        }
        if (s.strike) out = "~~$out~~"
        if (s.highlight != null) out = "==$out=="
        if (s.link != null) out = "[$out](${s.link})"
        return "$lead$out$trail"
    }

    /** Slices [para] to character offsets `[from, to)`, preserving every run's [CharStyle] & LaTeX flags. */
    private fun sliceParagraph(para: Paragraph, from: Int, to: Int): Paragraph {
        val len = para.length
        val a = from.coerceIn(0, len)
        val b = to.coerceIn(a, len)
        val runs = mutableListOf<Run>()
        var cursor = 0
        for (run in para.runs) {
            val rStart = cursor
            val rEnd = cursor + run.text.length
            cursor = rEnd
            if (rEnd <= a || rStart >= b) continue
            val sub = run.text.substring((a - rStart).coerceAtLeast(0), (b - rStart).coerceAtMost(run.text.length))
            if (sub.isNotEmpty()) runs.add(Run(sub, run.style))
        }
        return Paragraph(
            runs = runs,
            align = para.align,
            indent = para.indent,
            list = para.list,
            checked = para.checked,
            codeLang = para.codeLang,
            table = para.table,
            cellStart = para.cellStart,
            headingLevel = para.headingLevel,
            rule = para.rule,
            breakBefore = para.breakBefore,
            breakToPage = para.breakToPage,
            listStart = para.listStart,
            quote = para.quote,
        )
    }
}
