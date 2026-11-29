package com.xnotes.custom.markdown

import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FontFace
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.MarkdownParser
import com.xnotes.core.text.TextFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiMarkdownTest {

    @Test
    fun normalizesDisplayMathInsideListItemsAndBrackets() {
        val raw = """
            - Step one:
              - ${'$'}${'$'}E = mc^2${'$'}${'$'}
            - Step two:
              \[
              \begin{aligned}
              a &= b + c \\ % trailing latex comment
              d &= e
              \end{aligned}
              \]
            Inline \(\alpha + \beta\) and `${'$'} \text{code} ${'$'}`.
        """.trimIndent()

        val norm = AiMarkdownNormalizer.normalize(raw)
        val paras = MarkdownParser.parse(norm)

        // Display math inside list item becomes a mathDisplay run
        assertTrue(paras.any { p -> p.runs.any { it.style.math && it.style.mathDisplay && it.text == "E = mc^2" } })
        // Multi-line aligned block preserves \\ and strips % comment
        val aligned = paras.firstOrNull { p -> p.runs.any { it.style.math && it.style.mathDisplay && it.text.contains("\\begin{aligned}") } }
        assertTrue("Aligned math block should parse cleanly", aligned != null)
        val alignedLatex = aligned!!.runs.single().text
        assertTrue("Should preserve \\\\ row break", alignedLatex.contains("\\\\"))
        assertFalse("Should strip % comment", alignedLatex.contains("trailing latex comment"))
        // Inline \(...\) becomes inline math, while backtick code span stays code
        val lastPara = paras.last()
        assertTrue(lastPara.runs.any { it.style.math && !it.style.mathDisplay && it.text == "\\alpha + \\beta" })
        assertTrue(lastPara.runs.any { it.style.code && it.text.contains("\\text{code}") })
    }

    @Test
    fun trimsAsymmetricMathSpacesWithoutBreakingCurrency() {
        val raw = "Price is \$5 and \$10, while energy is \$ E = mc^2\$ and force is \$F = ma \$."
        val paras = MarkdownParser.parse(AiMarkdownNormalizer.normalize(raw))
        val p = paras.single()
        assertTrue(p.plainText().contains("\$5 and \$10"))
        assertTrue(p.runs.any { it.style.math && it.text == "E = mc^2" })
        assertTrue(p.runs.any { it.style.math && it.text == "F = ma" })
    }

    @Test
    fun fencedCodeBlocksRemainUntouched() {
        val raw = "```python\n# not a heading\nx = \"\\(not math\\)\"\n\$\$not_math\$\$\n```"
        val norm = AiMarkdownNormalizer.normalize(raw)
        assertEquals(raw, norm)
    }

    @Test
    fun looksLikeMarkdownDetectsAiOutputAndRejectsPlainProse() {
        assertTrue(AiMarkdownNormalizer.looksLikeMarkdown("## Heading\nBody text"))
        assertTrue(AiMarkdownNormalizer.looksLikeMarkdown("Compute \$\$\\int_0^1 x^2 dx\$\$"))
        assertTrue(AiMarkdownNormalizer.looksLikeMarkdown("Using \\(a^2 + b^2 = c^2\\)"))
        assertTrue(AiMarkdownNormalizer.looksLikeMarkdown("This is **important** text"))
        assertTrue(AiMarkdownNormalizer.looksLikeMarkdown("| A | B |\n|---|---|\n| 1 | 2 |"))
        assertTrue(AiMarkdownNormalizer.looksLikeMarkdown("- item 1\n- item 2"))

        assertFalse(AiMarkdownNormalizer.looksLikeMarkdown("Hello"))
        assertFalse(AiMarkdownNormalizer.looksLikeMarkdown("Just a normal sentence with no markdown."))
        assertFalse(AiMarkdownNormalizer.looksLikeMarkdown("It costs \$5 and \$10 today."))
    }

    @Test
    fun contrastInkMatchesPaperLuminanceNotAppTheme() {
        val whitePaper = Rgba(255, 255, 255, 255)
        val creamPaper = Rgba(250, 245, 232, 255)
        val darkPaper = Rgba(24, 24, 28, 255)

        val onWhite = AiMarkdownNormalizer.contrastInkForPaper(whitePaper)
        val onCream = AiMarkdownNormalizer.contrastInkForPaper(creamPaper)
        val onDark = AiMarkdownNormalizer.contrastInkForPaper(darkPaper)

        assertTrue("Light paper must get dark ink", onWhite.luminance() < 0.25)
        assertTrue("Cream paper must get dark ink", onCream.luminance() < 0.25)
        assertTrue("Dark paper must get light ink", onDark.luminance() > 0.75)
    }

    @Test
    fun applyPasteStyleAppliesSelectedColorFaceAndSizeCorrectly() {
        val md = """
            # Title
            Hello **world** with ${'$'}x^2${'$'} and [link](https://example.com) and `code`.
            | Col1 | Col2 |
            | --- | --- |
            | A | B |
        """.trimIndent()
        val paras = MarkdownParser.parse(AiMarkdownNormalizer.normalize(md))
        val customColor = Rgba(20, 40, 180, 255)
        val customFace = FontFace.SERIF

        AiMarkdownNormalizer.applyPasteStyle(paras, color = customColor, face = customFace, sizePt = 14.0)

        // Heading gets color & face, keeps null sizePt so heading level scales it
        val heading = paras[0]
        assertEquals(1, heading.headingLevel)
        assertEquals(customColor, heading.runs.single().style.color)
        assertEquals(customFace, heading.runs.single().style.face)
        assertNull(heading.runs.single().style.sizePt)

        // Body text, bold, and math formula all take customColor; code/math skip face; link keeps link color
        val body = paras[1]
        val plain = body.runs.first { it.text.startsWith("Hello") }
        assertEquals(customColor, plain.style.color)
        assertEquals(customFace, plain.style.face)
        assertEquals(14.0, plain.style.sizePt!!, 1e-6)

        val math = body.runs.first { it.style.math }
        assertEquals(customColor, math.style.color)
        assertNull(math.style.face)

        val code = body.runs.first { it.style.code }
        assertEquals(customColor, code.style.color)
        assertNull(code.style.face)

        val link = body.runs.first { it.style.link != null }
        assertNull(link.style.color)

        // Table cells also take selected color & face
        val cells = CellIndex(paras)
        val tableCellPara = paras[cells.tables.single().cellFirstPara(1, 0)]
        assertEquals(customColor, tableCellPara.runs.single().style.color)
        assertEquals(customFace, tableCellPara.runs.single().style.face)
    }

    @Test
    fun flowToMarkdownRoundTripsRichDocument() {
        val md = """
            # Physics Notes
            Energy is **conserved** and ${'$'}E = mc^2${'$'}.
            $$
            F = ma
            $$
            - First item
            - [x] Done item
            > [!NOTE]
            > Remember units
            ```kotlin
            val g = 9.81
            ```
            | Symbol | Meaning |
            | :---: | ---: |
            | m | mass |
        """.trimIndent()

        val flow = TextFlow()
        flow.paragraphs.addAll(MarkdownParser.parse(AiMarkdownNormalizer.normalize(md)))
        val out = FlowToMarkdown.serialize(flow)

        assertTrue(out.contains("# Physics Notes"))
        assertTrue(out.contains("**conserved**"))
        assertTrue(out.contains("\$E = mc^2\$"))
        assertTrue(out.contains("$$\nF = ma\n$$"))
        assertTrue(out.contains("- First item"))
        assertTrue(out.contains("- [x] Done item"))
        assertTrue(out.contains("> [!NOTE]"))
        assertTrue(out.contains("```kotlin"))
        assertTrue(out.contains("| Symbol | Meaning |"))
    }

    @Test
    fun flowToMarkdownRangeSerializesExactSubParagraphAndMultiParagraphSlices() {
        val md = """
            # Physics Notes
            Energy is **conserved** and ${'$'}E = mc^2${'$'} forever.
            - Bullet item with `code`
        """.trimIndent()
        val flow = TextFlow()
        flow.paragraphs.addAll(MarkdownParser.parse(AiMarkdownNormalizer.normalize(md)))

        // 1. Sub-paragraph slice inside paragraph 1: select "**conserved** and $E = mc^2$"
        val p1Text = flow.paragraphs[1].plainText()
        val startOff = p1Text.indexOf("conserved")
        val endOff = p1Text.indexOf(" forever")
        val sub = FlowToMarkdown.serialize(
            flow,
            com.xnotes.core.text.FlowRange(
                com.xnotes.core.text.FlowPos(1, startOff),
                com.xnotes.core.text.FlowPos(1, endOff),
            ),
        )
        assertEquals("**conserved** and \$E = mc^2\$", sub)

        // 2. Partial slice inside heading should NOT prepend "# "
        val headPart = FlowToMarkdown.serialize(
            flow,
            com.xnotes.core.text.FlowRange(
                com.xnotes.core.text.FlowPos(0, 8),
                com.xnotes.core.text.FlowPos(0, 13),
            ),
        )
        assertEquals("Notes", headPart)

        // 3. Multi-paragraph selection preserves block prefixes and partial boundaries
        val multi = FlowToMarkdown.serialize(
            flow,
            com.xnotes.core.text.FlowRange(
                com.xnotes.core.text.FlowPos(0, 0),
                com.xnotes.core.text.FlowPos(2, flow.paragraphs[2].length),
            ),
        )
        assertTrue(multi.contains("# Physics Notes"))
        assertTrue(multi.contains("**conserved**"))
        assertTrue(multi.contains("\$E = mc^2\$"))
        assertTrue(multi.contains("- Bullet item with `code`"))
    }

    @Test
    fun studyTypographyFlowXmlRoundTripsCustomValuesAndOmitsDefaults() {
        // Default flow must omit custom attributes so upstream plain-XML invariant holds
        val plain = TextFlow()
        plain.paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("just words", com.xnotes.core.text.CharStyle.DEFAULT))))
        val plainXml = String(com.xnotes.format.FlowXml.write(plain), Charsets.UTF_8)
        assertFalse(plainXml.contains("line-spacing"))
        assertFalse(plainXml.contains("heading-color"))
        assertFalse(plainXml.contains("math-color"))

        // Custom lineSpacing + headingColor + mathColor round-trip cleanly
        val styled = TextFlow().apply {
            lineSpacing = 1.5
            headingColor = Rgba(25, 118, 210, 255)
            mathColor = Rgba(156, 39, 176, 255)
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("Title", com.xnotes.core.text.CharStyle.DEFAULT)), headingLevel = 1))
        }
        val bytes = com.xnotes.format.FlowXml.write(styled)
        val reloaded = TextFlow()
        com.xnotes.format.FlowXml.readInto(reloaded, bytes)
        assertEquals(1.5, reloaded.lineSpacing, 1e-4)
        assertEquals(Rgba(25, 118, 210, 255), reloaded.headingColor)
        assertEquals(Rgba(156, 39, 176, 255), reloaded.mathColor)
    }

    @Test
    fun lineSpacingExpandsProseLinesWhileKeepingCodeBlocksCompact() {
        val measurer = object : com.xnotes.core.pal.TextMeasurer {
            override fun measure(text: String, font: com.xnotes.core.pal.FontSpec, wrapWidth: Double, flags: com.xnotes.core.pal.TextFlags) =
                com.xnotes.core.geometry.Rect(0.0, 0.0, wrapWidth, lineHeight(font))
            override fun lineHeight(font: com.xnotes.core.pal.FontSpec) = metrics(font).height
            override fun advances(text: String, font: com.xnotes.core.pal.FontSpec) = DoubleArray(text.length) { font.pointSize * 1.2 }
            override fun metrics(font: com.xnotes.core.pal.FontSpec) = com.xnotes.core.pal.LineMetrics(font.pointSize * 1.6, font.pointSize * 0.4)
        }
        val flow = TextFlow()
        flow.paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("Prose line 1", com.xnotes.core.text.CharStyle.DEFAULT))))
        flow.paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("Prose line 2", com.xnotes.core.text.CharStyle.DEFAULT))))
        flow.paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("code line 1", com.xnotes.core.text.CharStyle.DEFAULT)), codeLang = "kt"))
        flow.paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("code line 2", com.xnotes.core.text.CharStyle.DEFAULT)), codeLang = "kt"))

        val layout = com.xnotes.core.text.FlowLayout(measurer)
        val pages = listOf(com.xnotes.core.text.PageBox(800.0, 1200.0))

        flow.lineSpacing = 1.0
        val f1 = layout.layout(flow, pages, 150)
        val proseGap1 = f1.placedLineFor(com.xnotes.core.text.FlowPos(1, 0))!!.second.top - f1.placedLineFor(com.xnotes.core.text.FlowPos(0, 0))!!.second.top
        val codeGap1 = f1.placedLineFor(com.xnotes.core.text.FlowPos(3, 0))!!.second.top - f1.placedLineFor(com.xnotes.core.text.FlowPos(2, 0))!!.second.top

        flow.lineSpacing = 1.75
        flow.touch()
        val f2 = layout.layout(flow, pages, 150)
        val proseGap2 = f2.placedLineFor(com.xnotes.core.text.FlowPos(1, 0))!!.second.top - f2.placedLineFor(com.xnotes.core.text.FlowPos(0, 0))!!.second.top
        val codeGap2 = f2.placedLineFor(com.xnotes.core.text.FlowPos(3, 0))!!.second.top - f2.placedLineFor(com.xnotes.core.text.FlowPos(2, 0))!!.second.top

        assertTrue("1.75x line spacing must significantly increase prose line spacing", proseGap2 > proseGap1 + 10.0)
        assertEquals("Code blocks should remain compact regardless of prose line spacing", codeGap1, codeGap2, 0.5)
    }

    @Test
    fun sanitizesUnsupportedLatexAliasesWithoutTouchingLineBreaksOrCode() {
        // Direct sanitizer checks (used by MathRendering for existing notes too)
        assertEquals("0 < s < 1", AiMarkdownNormalizer.sanitizeLatexForRenderer("0 \\lt s \\lt 1"))
        assertEquals("s > 1", AiMarkdownNormalizer.sanitizeLatexForRenderer("s \\gt 1"))
        assertEquals("N_r < N_s", AiMarkdownNormalizer.sanitizeLatexForRenderer("N_r \\lt N_s"))
        assertEquals("R = 10 \\Omega", AiMarkdownNormalizer.sanitizeLatexForRenderer("R = 10 \\ohm"))
        assertEquals("A \\Leftarrow B", AiMarkdownNormalizer.sanitizeLatexForRenderer("A \\impliedby B"))
        assertEquals("f: X \\to Y", AiMarkdownNormalizer.sanitizeLatexForRenderer("f\\colon X \\to Y"))
        assertEquals("\\square \\diamond \\cancel{x} \\angle 30^\\circ", AiMarkdownNormalizer.sanitizeLatexForRenderer("\\Box \\Diamond \\sout{x} \\phase 30^\\circ"))
        // Must NOT corrupt `\\` LaTeX line break followed by letters `lt`, nor prefixes like `\lty`, nor supported `\le`/`\ge`
        assertEquals("a &= b \\\\lt &= c", AiMarkdownNormalizer.sanitizeLatexForRenderer("a &= b \\\\lt &= c"))
        assertEquals("\\lty + \\le + \\ge", AiMarkdownNormalizer.sanitizeLatexForRenderer("\\lty + \\le + \\ge"))

        // Full normalize pipeline sanitizes inline & display math while preserving code & currency
        val md = """
            Motoring (${'$'}0 \lt s \lt 1${'$'}), Braking (${'$'}s \gt 1${'$'}), cost ${'$'}5 and ${'$'}10, code `\lt \gt`.
            $$
            N_r \lt N_s \impliedby s \gt 0
            $$
        """.trimIndent()
        val norm = AiMarkdownNormalizer.normalize(md)
        assertTrue(norm.contains("\$0 < s < 1\$"))
        assertTrue(norm.contains("\$s > 1\$"))
        assertTrue(norm.contains("\$5 and \$10"))
        assertTrue(norm.contains("`\\lt \\gt`"))
        assertTrue(norm.contains("N_r < N_s \\Leftarrow s > 0"))
    }

    @Test
    fun typographyPolishKeepsHeadingsWithContentAndAvoidsTallMathChasms() {
        val measurer = com.xnotes.core.FakeTextMeasurer()
        val math = com.xnotes.core.FakeMathTypesetter()
        val layout = com.xnotes.core.text.FlowLayout(measurer, math)

        // 1. Tall inline math at 1.5x lineSpacing must NOT multiply full formula height by 1.5x
        val mathFlow = TextFlow().apply {
            margins = com.xnotes.core.text.FlowMargins(0.0, 0.0, 0.0, 0.0)
            lineSpacing = 1.5
            paragraphs.add(
                com.xnotes.core.text.Paragraph(
                    mutableListOf(
                        com.xnotes.core.text.Run("a "),
                        com.xnotes.core.text.Run("x/y", com.xnotes.core.text.CharStyle(math = true)),
                    ),
                ),
            )
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("next line"))))
        }
        val mf = layout.layout(mathFlow, listOf(com.xnotes.core.text.PageBox(400.0, 400.0)), 150)
        val line0 = mf.pages[0].lines[0]
        val line1 = mf.pages[0].lines[1]
        val gapBelowFormula = line1.top - line0.bottom
        // Naive `bl.height * 1.5` would leave 0.5 * 39.6 = 19.8px empty chasm; capped leading keeps it <= 0.30 * 15.6 = 4.68px
        assertTrue("Tall inline math gap ($gapBelowFormula) should be capped tightly", gapBelowFormula < 6.0)
        // Prose textAscent stays at 12.0 even though inline math raised line ascent to 36.0
        assertEquals(12.0, line0.textAscent, 1e-6)

        // 2. Keep-with-next prevents orphan heading at page bottom
        val orphanFlow = TextFlow().apply {
            margins = com.xnotes.core.text.FlowMargins(0.0, 0.0, 0.0, 0.0)
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("line 1"))))
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("line 2"))))
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("Heading", com.xnotes.core.text.Paragraph.HEADING_STYLE)), headingLevel = 3))
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("Body under heading"))))
        }
        // Page height 55px holds line1 (15.6) + line2 (15.6) = 31.2, leaving 23.8px (fits H3=19.65 alone, NOT H3+Body=35.25)
        val of = layout.layout(orphanFlow, listOf(com.xnotes.core.text.PageBox(400.0, 55.0), com.xnotes.core.text.PageBox(400.0, 200.0)), 150)
        assertEquals("Heading must move off page 0 rather than being orphaned", 2, of.pages[0].lines.size)
        assertEquals("Heading and its body must stay together on page 1", listOf(2, 3), of.pages[1].lines.map { it.paraIndex })

        // 3. Consecutive sibling list items get subtle inter-item breathing room
        val listFlow = TextFlow().apply {
            margins = com.xnotes.core.text.FlowMargins(0.0, 0.0, 0.0, 0.0)
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("item 1")), list = com.xnotes.core.text.ListKind.BULLET))
            paragraphs.add(com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run("item 2")), list = com.xnotes.core.text.ListKind.BULLET))
        }
        val lf = layout.layout(listFlow, listOf(com.xnotes.core.text.PageBox(400.0, 200.0)), 150)
        val listGap = lf.pages[0].lines[1].top - lf.pages[0].lines[0].bottom
        assertTrue("Consecutive bullets should have clean breathing room ($listGap)", listGap > 2.0)

        // 4. Inline code resolves optically smaller (0.90x) in mono face
        val inlineCodeFont = com.xnotes.core.text.resolveFont(
            TextFlow(),
            com.xnotes.core.text.Paragraph(),
            com.xnotes.core.text.CharStyle(code = true),
        )
        assertEquals(FontFace.MONO, inlineCodeFont.face)
        assertEquals(12.0 * 0.90, inlineCodeFont.pointSize, 1e-6)
    }
}
