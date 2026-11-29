package com.xnotes.custom.markdown

import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FontFace
import com.xnotes.core.text.Paragraph

/**
 * Preprocesses raw AI Markdown (ChatGPT, DeepSeek, Gemini, Claude) before feeding it into
 * XNotes's [com.xnotes.core.text.MarkdownParser], and applies the user's active bottom-bar
 * font color, font face, and font size to the parsed paragraphs.
 *
 * Kept in its own package (`com.xnotes.custom.markdown`) so upstream merges remain clean.
 */
object AiMarkdownNormalizer {

    private val FENCE_RE = Regex("^(\\s*(?:>\\s?)*)(`{3,}|~{3,})")
    private val LIST_QUOTE_PREFIX_RE = Regex("^(\\s*(?:>\\s?)*)((?:[*+-]|\\d{1,9}[.)])[ \\t]+)?(.*)$")
    private val SINGLE_LINE_DOLLAR_RE = Regex("^\\$\\$(.+?)\\$\\$\\s*$")
    private val SINGLE_LINE_BRACKET_RE = Regex("^\\\\\\[(.+?)\\\\\\]\\s*$")
    private val INLINE_CODE_SPLIT_RE = Regex("(`+[^`]*?`+)")
    private val INLINE_PAREN_MATH_RE = Regex("(^|[^\\\\])\\\\\\((.+?)\\\\\\)")
    private val INLINE_BRACKET_MATH_RE = Regex("(^|[^\\\\])\\\\\\[(.+?)\\\\\\]")
    private val INLINE_DOUBLE_DOLLAR_RE = Regex("(?<!\\\\)\\$\\$([^\\n]+?)\\$\\$")
    private val BR_TAG_RE = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val HEADING_LINE_RE = Regex("^#{1,6}\\s+\\S", RegexOption.MULTILINE)
    private val LIST_LINE_RE = Regex("^\\s*(?:[-*+]|\\d{1,9}[.)])\\s+\\S", RegexOption.MULTILINE)
    private val TABLE_SEP_RE = Regex("^\\s*\\|?\\s*:?-{3,}:?\\s*(?:\\|\\s*:?-{3,}:?\\s*)+\\|?\\s*$", RegexOption.MULTILINE)
    private val INLINE_DOLLAR_MATH_RE = Regex("(?<!\\\\)\\$(?!\\s)([^$\\n]+?)(?<!\\s)\\$")
    private val BOLD_RE = Regex("\\*\\*[^*\\n]+?\\*\\*")
    private val BLOCKQUOTE_RE = Regex("^>\\s+\\S", RegexOption.MULTILINE)

    // KaTeX / MathJax / AI command aliases that com.hrm.latex.parser 1.5.0 does not recognize natively
    // (unrecognized commands fall through as LatexNode.Command and render as red error text).
    private val UNSUPPORTED_LATEX_ALIASES = mapOf(
        "lt" to "<",
        "gt" to ">",
        "impliedby" to "\\Leftarrow",
        "ohm" to "\\Omega",
        "colon" to ":",
        "Box" to "\\square",
        "Diamond" to "\\diamond",
        "sout" to "\\cancel",
        "phase" to "\\angle",
        "newline" to "\\\\",
    )

    /**
     * Rewrites KaTeX/AI-emitted LaTeX command aliases that `com.hrm.latex.parser` does not know
     * (such as `\lt`, `\gt`, `\impliedby`, `\ohm`, `\colon`, `\Box`, `\Diamond`, `\sout`, `\phase`,
     * `\newline`) into standard LaTeX tokens it renders natively. Walks character-by-character so
     * escaped `\\` line breaks immediately followed by letters (e.g. `a \\lt`) are never altered.
     */
    fun sanitizeLatexForRenderer(latex: String): String {
        if ('\\' !in latex) return latex
        val n = latex.length
        val sb = StringBuilder(n)
        var i = 0
        while (i < n) {
            val c = latex[i]
            if (c != '\\') {
                sb.append(c)
                i++
                continue
            }
            // Escaped backslash `\\` (line break in aligned/cases/matrix): preserve verbatim
            if (i + 1 < n && latex[i + 1] == '\\') {
                sb.append("\\\\")
                i += 2
                continue
            }
            if (i + 1 < n && latex[i + 1].isLetter()) {
                var j = i + 1
                while (j < n && latex[j].isLetter()) j++
                val cmd = latex.substring(i + 1, j)
                val replacement = UNSUPPORTED_LATEX_ALIASES[cmd]
                if (replacement != null) {
                    sb.append(replacement)
                } else {
                    sb.append(latex, i, j)
                }
                i = j
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /**
     * Normalizes AI-generated Markdown quirks (mixed `\[...\]` / `\(...\)` / inline `$$...$$`,
     * display math inside list items, TeX `%` comments inside multi-line math blocks, `<br>` tags,
     * asymmetric spaces in `$ x $` math expressions, and CRLF endings) without altering code blocks.
     */
    fun normalize(raw: String): String {
        if (raw.isEmpty()) return raw
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = ArrayList<String>(lines.size + 8)

        var fenceChar = '\u0000'
        var fenceLen = 0
        var mathMode = 0 // 0 = none, 1 = $$, 2 = \[
        var mathPrefix = ""

        for (line in lines) {
            val fm = FENCE_RE.find(line)
            if (fenceLen > 0) {
                out.add(line)
                if (fm != null && fm.groupValues[2][0] == fenceChar && fm.groupValues[2].length >= fenceLen &&
                    line.substring(fm.range.last + 1).trim().isEmpty()
                ) {
                    fenceLen = 0
                }
                continue
            }

            if (mathMode == 2) { // inside \[ ... \]
                val trimmedEnd = line.trimEnd()
                if (trimmedEnd.endsWith("\\]") && !trimmedEnd.endsWith("\\\\]")) {
                    val body = sanitizeLatexForRenderer(stripLatexComment(trimmedEnd.dropLast(2)))
                    if (body.isNotBlank()) out.add(body)
                    out.add("$mathPrefix$$")
                    mathMode = 0
                } else {
                    out.add(sanitizeLatexForRenderer(stripLatexComment(line)))
                }
                continue
            }

            if (mathMode == 1) { // inside $$ ... $$
                val trimmedEnd = line.trimEnd()
                if (trimmedEnd.trim() == "$$") {
                    out.add("$mathPrefix$$")
                    mathMode = 0
                } else if (trimmedEnd.endsWith("$$") && !trimmedEnd.endsWith("\\$$")) {
                    val body = sanitizeLatexForRenderer(stripLatexComment(trimmedEnd.dropLast(2)))
                    if (body.isNotBlank()) out.add(body)
                    out.add("$mathPrefix$$")
                    mathMode = 0
                } else {
                    out.add(sanitizeLatexForRenderer(stripLatexComment(line)))
                }
                continue
            }

            if (fm != null) {
                fenceChar = fm.groupValues[2][0]
                fenceLen = fm.groupValues[2].length
                out.add(line)
                continue
            }

            val pm = LIST_QUOTE_PREFIX_RE.find(line)
            val pre = pm?.groupValues?.get(1).orEmpty()
            val marker = pm?.groupValues?.get(2).orEmpty()
            val body = pm?.groupValues?.get(3) ?: line
            val cont = pre + " ".repeat(marker.replace("\t", "    ").length)
            val open = pre + marker

            val singleDollar = SINGLE_LINE_DOLLAR_RE.find(body)
            val singleBracket = SINGLE_LINE_BRACKET_RE.find(body)
            when {
                singleDollar != null && singleDollar.groupValues[1].isNotBlank() && !singleDollar.groupValues[1].contains("$$") -> {
                    out.add("$open$$")
                    out.add("$cont${sanitizeLatexForRenderer(stripLatexComment(singleDollar.groupValues[1])).trim()}")
                    out.add("$cont$$")
                }
                singleBracket != null && singleBracket.groupValues[1].isNotBlank() -> {
                    out.add("$open$$")
                    out.add("$cont${sanitizeLatexForRenderer(stripLatexComment(singleBracket.groupValues[1])).trim()}")
                    out.add("$cont$$")
                }
                body.trim() == "\\[" -> {
                    out.add("$open$$")
                    mathMode = 2
                    mathPrefix = cont
                }
                body.startsWith("\\[") && !body.contains("\\]") -> {
                    out.add("$open$$")
                    val rest = sanitizeLatexForRenderer(stripLatexComment(body.substring(2))).trim()
                    if (rest.isNotEmpty()) out.add("$cont$rest")
                    mathMode = 2
                    mathPrefix = cont
                }
                body.trim() == "$$" -> {
                    out.add("$open$$")
                    mathMode = 1
                    mathPrefix = cont
                }
                body.startsWith("$$") && !body.substring(2).contains("$$") -> {
                    out.add("$open$$")
                    val rest = sanitizeLatexForRenderer(stripLatexComment(body.substring(2))).trim()
                    if (rest.isNotEmpty()) out.add("$cont$rest")
                    mathMode = 1
                    mathPrefix = cont
                }
                else -> {
                    val normalizedInline = normalizeInlineOutsideCode(line)
                    // Convert `<br>` outside code spans to Markdown hard breaks (preserving table rows).
                    if (normalizedInline.trimStart().startsWith("|")) {
                        out.add(BR_TAG_RE.replace(normalizedInline, " "))
                    } else if (BR_TAG_RE.containsMatchIn(normalizedInline)) {
                        val pieces = BR_TAG_RE.split(normalizedInline)
                        for ((idx, piece) in pieces.withIndex()) {
                            out.add(if (idx < pieces.lastIndex) "$piece  " else piece)
                        }
                    } else {
                        out.add(normalizedInline)
                    }
                }
            }
        }

        // Close any unclosed math block gracefully so the parser still formats it.
        if (mathMode != 0) out.add("$mathPrefix$$")

        return out.joinToString("\n")
    }

    /**
     * Heuristic: true when [text] clearly looks like Markdown/AI output (contains headings,
     * LaTeX delimiters, fenced code, GFM tables, bold spans, or multi-item lists).
     * Plain sentences and single words return false.
     */
    fun looksLikeMarkdown(text: String): Boolean {
        val t = text.trim()
        if (t.length < 3) return false
        if (t.contains("$$") || t.contains("\\[") || t.contains("\\(") || t.contains("```")) return true
        if (HEADING_LINE_RE.containsMatchIn(t)) return true
        if (TABLE_SEP_RE.containsMatchIn(t)) return true
        if (BOLD_RE.containsMatchIn(t)) return true
        if (INLINE_DOLLAR_MATH_RE.find(t)?.let { looksLikeMathBody(it.groupValues[1]) } == true) return true
        val listMatches = LIST_LINE_RE.findAll(t).take(2).count()
        if (listMatches >= 2) return true
        if (BLOCKQUOTE_RE.containsMatchIn(t) && '\n' in t) return true
        return false
    }

    /**
     * Applies the user's selected bottom-bar font [color], [face], and [sizePt] to freshly
     * parsed Markdown paragraphs so pasted Markdown immediately respects their active style.
     */
    fun applyPasteStyle(
        paras: List<Paragraph>,
        color: Rgba?,
        face: FontFace?,
        sizePt: Double?,
    ) {
        if (color == null && face == null && sizePt == null) return
        for (p in paras) {
            val isHeading = p.headingLevel > 0
            val isCode = p.codeLang != null
            for (run in p.runs) {
                var st = run.style
                if (color != null && st.color == null && st.link == null) {
                    st = st.copy(color = color)
                }
                if (face != null && st.face == null && !isCode && !st.code && !st.math) {
                    st = st.copy(face = face)
                }
                if (sizePt != null && !isHeading && st.sizePt == null) {
                    st = st.copy(sizePt = sizePt)
                }
                run.style = st
            }
        }
    }

    /**
     * Picks high-contrast default ink for [paperColor] (dark ink on light/white paper,
     * off-white ink on dark paper), regardless of whether the app UI chrome is in dark mode.
     */
    fun contrastInkForPaper(paperColor: Rgba, darkInk: Rgba = Rgba(28, 28, 28, 255), lightInk: Rgba = Rgba(236, 236, 236, 255)): Rgba =
        if (paperColor.luminance() > 0.5) darkInk else lightInk

    private fun normalizeInlineOutsideCode(line: String): String {
        val sb = StringBuilder(line.length + 8)
        var last = 0
        for (m in INLINE_CODE_SPLIT_RE.findAll(line)) {
            if (m.range.first > last) {
                sb.append(normalizeInlineMathSegment(line.substring(last, m.range.first)))
            }
            sb.append(m.value)
            last = m.range.last + 1
        }
        if (last < line.length) {
            sb.append(normalizeInlineMathSegment(line.substring(last)))
        }
        return sb.toString()
    }

    private fun normalizeInlineMathSegment(seg: String): String {
        var s = INLINE_PAREN_MATH_RE.replace(seg) { m ->
            "${m.groupValues[1]}$${sanitizeLatexForRenderer(m.groupValues[2].trim())}$"
        }
        s = INLINE_BRACKET_MATH_RE.replace(s) { m ->
            "${m.groupValues[1]}$$${sanitizeLatexForRenderer(m.groupValues[2].trim())}$$"
        }
        if ("$$" in s) {
            s = INLINE_DOUBLE_DOLLAR_RE.replace(s) { m ->
                "$$${sanitizeLatexForRenderer(m.groupValues[1])}$$"
            }
        }
        s = trimAsymmetricInlineDollars(s)
        return s
    }

    /**
     * Fixes AI outputs with asymmetric spaces inside `$ ...$` or `$... $` ONLY when the body
     * clearly looks like LaTeX/math (contains `\`, `^`, `_`, `=`, etc.), and sanitizes
     * unsupported KaTeX/AI aliases inside valid `$...$` math spans, leaving currency like
     * `$5 and $10` completely untouched.
     */
    private fun trimAsymmetricInlineDollars(s: String): String {
        if ('$' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '$' && (i == 0 || s[i - 1] != '\\') && !(i + 1 < s.length && s[i + 1] == '$')) {
                val close = findUnescapedSingleDollar(s, i + 1)
                if (close > i + 1) {
                    val inner = s.substring(i + 1, close)
                    val trimmed = inner.trim()
                    val asymmetric = inner.isNotEmpty() && (inner.first().isWhitespace() != inner.last().isWhitespace())
                    val tight = inner.isNotEmpty() && !inner.first().isWhitespace() && !inner.last().isWhitespace()
                    if (asymmetric && trimmed.isNotEmpty() && looksLikeMathBody(trimmed)) {
                        out.append('$').append(sanitizeLatexForRenderer(trimmed)).append('$')
                        i = close + 1
                        continue
                    } else if (tight && '\\' in inner) {
                        out.append('$').append(sanitizeLatexForRenderer(inner)).append('$')
                        i = close + 1
                        continue
                    }
                }
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }

    private fun findUnescapedSingleDollar(s: String, from: Int): Int {
        var j = from
        while (j < s.length) {
            if (s[j] == '\\' && j + 1 < s.length) {
                j += 2
                continue
            }
            if (s[j] == '$') {
                if (j + 1 < s.length && s[j + 1] == '$') return -1
                return j
            }
            j++
        }
        return -1
    }

    private fun looksLikeMathBody(body: String): Boolean {
        if (body.isEmpty()) return false
        if ('\\' in body || '^' in body || '_' in body || '=' in body) return true
        // Currency check: pure digits/commas/periods like "5" or "10.50" is money, not math.
        if (body.all { it.isDigit() || it == '.' || it == ',' }) return false
        return body.any { it in "+-*/<>()[]{}" } && body.any { it.isLetter() }
    }

    /** Strips trailing unescaped `%` LaTeX comments so joining lines never comments out the rest. */
    private fun stripLatexComment(line: String): String {
        var i = 0
        while (i < line.length) {
            if (line[i] == '\\' && i + 1 < line.length) {
                i += 2
                continue
            }
            if (line[i] == '%') return line.substring(0, i).trimEnd()
            i++
        }
        return line
    }
}
