package com.xnotes.custom.export

import java.util.TreeSet

/**
 * Pure JVM parser and canonical formatter for human page ranges such as `"2-5, 8"` or `"1, 3–6, 9"`.
 *
 * Input uses 1-based page numbers (matching the UI); outputs use sorted 0-based page indices
 * (`0 until pageCount`).
 */
object PageRangeParser {

    enum class ErrorKind {
        OUT_OF_RANGE,
        REVERSED_RANGE,
        INVALID_SYNTAX,
    }

    sealed interface ParseResult {
        /** Every token parsed cleanly; [pages] holds sorted 0-based indices (empty if input is blank). */
        data class Valid(val pages: Set<Int>) : ParseResult

        /**
         * The user is mid-edit (e.g. `"2-"` or `"2-5, 8-"`): all completed tokens before the
         * trailing unfinished range are valid and returned in [partialPages], while Export stays
         * disabled without flashing an error banner.
         */
        data class Incomplete(val partialPages: Set<Int>) : ParseResult

        /** Input contains an out-of-range page, reversed range (`5-2`), or malformed token. */
        data class Error(val kind: ErrorKind, val token: String, val maxPage: Int) : ParseResult
    }

    /**
     * Parse [input] against a document with [pageCount] pages (`1..pageCount` in user notation).
     *
     * Supports commas or semicolons as separators and ASCII hyphen `-`, en-dash `–`, or em-dash `—`
     * as range delimiters. Whitespace around tokens and dashes is ignored.
     */
    fun parse(input: String, pageCount: Int): ParseResult {
        if (pageCount <= 0) {
            return if (input.isBlank()) ParseResult.Valid(emptySet())
            else ParseResult.Error(ErrorKind.OUT_OF_RANGE, input.trim(), 0)
        }
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ParseResult.Valid(emptySet())

        val normalized = trimmed
            .replace('\u2013', '-') // en-dash
            .replace('\u2014', '-') // em-dash
            .replace(';', ',')

        val rawParts = normalized.split(',')
        val out = TreeSet<Int>()
        var trailingIncomplete = false

        for (i in rawParts.indices) {
            val part = rawParts[i].trim()
            val isLast = i == rawParts.lastIndex
            if (part.isEmpty()) {
                // Allow a trailing comma while the user is about to type the next number ("2-5, ").
                if (isLast) {
                    continue
                }
                return ParseResult.Error(ErrorKind.INVALID_SYNTAX, ",", pageCount)
            }

            if ('-' in part) {
                val ends = part.split('-')
                if (ends.size != 2) {
                    return ParseResult.Error(ErrorKind.INVALID_SYNTAX, part, pageCount)
                }
                val startStr = ends[0].trim()
                val endStr = ends[1].trim()
                if (startStr.isEmpty()) {
                    return ParseResult.Error(ErrorKind.INVALID_SYNTAX, part, pageCount)
                }
                val start = startStr.toIntOrNull()
                    ?: return ParseResult.Error(ErrorKind.INVALID_SYNTAX, startStr, pageCount)
                if (start < 1 || start > pageCount) {
                    return ParseResult.Error(ErrorKind.OUT_OF_RANGE, startStr, pageCount)
                }
                if (endStr.isEmpty()) {
                    // User just typed "2-" and is typing the end number.
                    if (isLast) {
                        trailingIncomplete = true
                        continue
                    }
                    return ParseResult.Error(ErrorKind.INVALID_SYNTAX, part, pageCount)
                }
                val end = endStr.toIntOrNull()
                    ?: return ParseResult.Error(ErrorKind.INVALID_SYNTAX, endStr, pageCount)
                if (end < 1 || end > pageCount) {
                    return ParseResult.Error(ErrorKind.OUT_OF_RANGE, endStr, pageCount)
                }
                if (end < start) {
                    return ParseResult.Error(ErrorKind.REVERSED_RANGE, part, pageCount)
                }
                for (p in start..end) out.add(p - 1)
            } else {
                val num = part.toIntOrNull()
                    ?: return ParseResult.Error(ErrorKind.INVALID_SYNTAX, part, pageCount)
                if (num < 1 || num > pageCount) {
                    return ParseResult.Error(ErrorKind.OUT_OF_RANGE, part, pageCount)
                }
                out.add(num - 1)
            }
        }

        return if (trailingIncomplete) ParseResult.Incomplete(out) else ParseResult.Valid(out)
    }

    /**
     * Format a set of 0-based page indices into a compact canonical 1-based range string
     * such as `"2-5, 8"`. Out-of-bounds indices are ignored when [pageCount] > 0.
     */
    fun format(selected: Set<Int>, pageCount: Int = Int.MAX_VALUE): String {
        val sorted = selected.filter { it >= 0 && it < pageCount }.sorted()
        if (sorted.isEmpty()) return ""
        val sb = StringBuilder()
        var runStart = sorted[0]
        var runEnd = sorted[0]
        fun emit(a: Int, b: Int) {
            if (sb.isNotEmpty()) sb.append(", ")
            if (a == b) sb.append(a + 1)
            else sb.append(a + 1).append('-').append(b + 1)
        }
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == runEnd + 1) {
                runEnd = cur
            } else {
                emit(runStart, runEnd)
                runStart = cur
                runEnd = cur
            }
        }
        emit(runStart, runEnd)
        return sb.toString()
    }
}
