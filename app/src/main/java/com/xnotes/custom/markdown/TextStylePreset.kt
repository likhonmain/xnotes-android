package com.xnotes.custom.markdown

import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.model.Rgba
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.TextFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A user-customizable, persistent text-formatting preset for Markdown / flowing text.
 *
 * Every styling property is nullable: leaving a property `null` ("Default") means applying this
 * preset leaves that attribute untouched on the target line or selection (for example, a preset
 * with only [textColor] set changes ONLY the colour while preserving existing size, highlight,
 * bold/italic, and alignment).
 */
data class TextStylePreset(
    val id: String,
    val name: String,
    val sizePt: Double? = null,
    val textColor: Rgba? = null,
    val backgroundColor: Rgba? = null,
    val align: ParaAlign? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
) {
    /** True if this preset modifies at least one character-level attribute. */
    val hasCharChanges: Boolean
        get() = sizePt != null || textColor != null || backgroundColor != null || bold != null || italic != null

    /** Patch [style] with ONLY the non-null character properties of this preset. */
    fun applyToCharStyle(style: CharStyle): CharStyle = style.copy(
        sizePt = sizePt ?: style.sizePt,
        color = textColor ?: style.color,
        highlight = backgroundColor ?: style.highlight,
        bold = bold ?: style.bold,
        italic = italic ?: style.italic,
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        sizePt?.let { put("size_pt", it) }
        textColor?.let { put("text_color", rgbaArr(it)) }
        backgroundColor?.let { put("bg_color", rgbaArr(it)) }
        align?.let { put("align", it.id) }
        bold?.let { put("bold", it) }
        italic?.let { put("italic", it) }
    }

    companion object {
        fun newId(): String = "p_${UUID.randomUUID().toString().take(8)}"

        val DEFAULTS: List<TextStylePreset> = listOf(
            TextStylePreset(
                id = "preset_red",
                name = "Red",
                textColor = Rgba(211, 47, 47),
            ),
            TextStylePreset(
                id = "preset_blue",
                name = "Blue",
                textColor = Rgba(25, 118, 210),
            ),
            TextStylePreset(
                id = "preset_highlight",
                name = "Highlight",
                backgroundColor = Rgba(255, 241, 118),
            ),
            TextStylePreset(
                id = "preset_title",
                name = "Title",
                sizePt = 18.0,
                align = ParaAlign.CENTER,
                bold = true,
            ),
            TextStylePreset(
                id = "preset_center",
                name = "Center",
                align = ParaAlign.CENTER,
            ),
            TextStylePreset(
                id = "preset_small",
                name = "Small",
                sizePt = 10.0,
            ),
        )

        fun fromJson(o: JSONObject): TextStylePreset? {
            val name = o.optString("name", "").trim()
            if (name.isEmpty()) return null
            val id = o.optString("id", "").ifBlank { newId() }
            val size = if (o.has("size_pt") && !o.isNull("size_pt")) {
                o.optDouble("size_pt", Double.NaN).takeIf { !it.isNaN() }?.coerceIn(6.0, 96.0)
            } else null
            val textColor = o.optJSONArray("text_color")?.let(::parseRgba)
            val bgColor = o.optJSONArray("bg_color")?.let(::parseRgba)
            val align = if (o.has("align") && !o.isNull("align")) {
                val raw = o.optString("align", "")
                ParaAlign.entries.firstOrNull { it.id == raw }
            } else null
            val bold = if (o.has("bold") && !o.isNull("bold")) o.optBoolean("bold") else null
            val italic = if (o.has("italic") && !o.isNull("italic")) o.optBoolean("italic") else null
            return TextStylePreset(id, name, size, textColor, bgColor, align, bold, italic)
        }

        fun listToJson(presets: List<TextStylePreset>): JSONArray =
            JSONArray().apply { presets.forEach { put(it.toJson()) } }

        fun listFromJson(arr: JSONArray?): List<TextStylePreset> {
            if (arr == null) return DEFAULTS
            val out = mutableListOf<TextStylePreset>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(::fromJson)?.let(out::add)
            }
            return out
        }

        /**
         * Apply [preset] to [flow] at [selection] and return `(command, updatedPendingStyle)`:
         * - When [selection] is collapsed (caret simply sitting on or next to a line with no text
         *   selected), character properties apply to the **entire current paragraph** AND
         *   [updatedPendingStyle] patches [currentCaretStyle] so typing on an empty line also picks
         *   up the preset.
         * - When [selection] is non-empty, character properties apply strictly to [selection].
         * - Paragraph alignment ([TextStylePreset.align]) applies to every paragraph touched by
         *   [selection] (or the current paragraph when collapsed).
         * - Any `null` field on [preset] leaves that property completely untouched.
         */
        fun applyToFlow(
            flow: TextFlow,
            selection: FlowRange,
            preset: TextStylePreset,
            currentCaretStyle: CharStyle,
        ): Pair<Command?, CharStyle?> {
            if (flow.paragraphs.isEmpty()) {
                val pending = if (preset.hasCharChanges) preset.applyToCharStyle(currentCaretStyle) else null
                return null to pending
            }
            val editor = FlowEditor(flow)
            val r = selection.normalized()
            val clampedStart = editor.clamp(r.start)
            val clampedEnd = editor.clamp(r.end)
            val clamped = FlowRange(clampedStart, clampedEnd)

            val cmds = mutableListOf<Command>()

            // 1. Character styling: whole current paragraph when collapsed, exact selection otherwise.
            if (preset.hasCharChanges) {
                val charTarget = if (clamped.collapsed) {
                    val para = flow.paragraphs[clampedStart.para]
                    FlowRange(FlowPos(clampedStart.para, 0), FlowPos(clampedStart.para, para.length))
                } else {
                    clamped
                }
                if (!charTarget.collapsed) {
                    editor.setCharStyle(charTarget) { preset.applyToCharStyle(it) }?.let(cmds::add)
                }
            }

            // 2. Paragraph alignment (only when non-null).
            preset.align?.let { targetAlign ->
                editor.setParaStyle(clamped) { it.align = targetAlign }?.let(cmds::add)
            }

            val cmd = when {
                cmds.isEmpty() -> null
                cmds.size == 1 -> cmds[0]
                else -> CompositeCommand(cmds)
            }
            val nextPending = if (clamped.collapsed && preset.hasCharChanges) {
                preset.applyToCharStyle(currentCaretStyle)
            } else {
                null
            }
            return cmd to nextPending
        }

        private fun rgbaArr(c: Rgba): JSONArray = JSONArray().put(c.r).put(c.g).put(c.b).put(c.a)

        private fun parseRgba(a: JSONArray): Rgba? {
            if (a.length() < 3) return null
            return Rgba(
                a.optInt(0, 0).coerceIn(0, 255),
                a.optInt(1, 0).coerceIn(0, 255),
                a.optInt(2, 0).coerceIn(0, 255),
                a.optInt(3, 255).coerceIn(0, 255),
            )
        }
    }
}
