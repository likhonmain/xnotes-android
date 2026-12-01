package com.xnotes.custom.sync

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Consistent 12-hour AM/PM timestamp formatters for Cloud Sync UI and run logs.
 */
object SyncTimeFormat {
    fun formatShortTime12h(
        epochMs: Long,
        locale: Locale = Locale.US,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String = format(epochMs, "h:mm a", locale, timeZone)

    fun formatDateTime12h(
        epochMs: Long,
        locale: Locale = Locale.US,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String = format(epochMs, "MMM d, h:mm a", locale, timeZone)

    fun formatLogTimestamp12h(
        epochMs: Long,
        locale: Locale = Locale.US,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String = format(epochMs, "yyyy-MM-dd h:mm:ss a", locale, timeZone)

    private fun format(
        epochMs: Long,
        pattern: String,
        locale: Locale,
        timeZone: TimeZone,
    ): String = SimpleDateFormat(pattern, locale).apply {
        this.timeZone = timeZone
    }.format(Date(epochMs))
}
