package com.xnotes.custom.sync

import android.content.Context
import java.io.File

/**
 * Plain-text rolling log of recent sync runs stored at `filesDir/config/sync_log.txt`.
 * Never log credentials, access tokens, or authorization headers here.
 */
object SyncLog {
    private const val MAX_LINES = 2000

    private fun file(context: Context): File =
        File(File(context.applicationContext.filesDir, "config").apply { mkdirs() }, "sync_log.txt")

    @Synchronized
    fun append(context: Context, lines: List<String>) {
        if (lines.isEmpty()) return
        runCatching { file(context).appendText(lines.joinToString("\n", postfix = "\n"), Charsets.UTF_8) }
    }

    @Synchronized
    fun trim(context: Context) {
        runCatching {
            val f = file(context)
            if (!f.exists()) return
            val lines = f.readLines(Charsets.UTF_8)
            if (lines.size > MAX_LINES) {
                f.writeText(lines.takeLast(MAX_LINES).joinToString("\n", postfix = "\n"), Charsets.UTF_8)
            }
        }
    }

    fun lastModified(context: Context): Long = file(context).lastModified()

    @Synchronized
    fun read(context: Context): List<String> =
        runCatching { file(context).readLines(Charsets.UTF_8) }.getOrDefault(emptyList())

    @Synchronized
    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}
