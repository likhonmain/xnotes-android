package com.xnotes.custom.sync

import android.net.Uri
import android.provider.DocumentsContract
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks documents currently open in any editor window/pane so background sync never overwrites
 * or deletes an active note under the editor. Supports both direct registration and an external
 * pluggable checker (wired to `WindowRegistry` by Stage 2).
 */
object OpenNotes {
    private val byEditor = ConcurrentHashMap<Any, String>()

    @Volatile
    private var externalChecker: ((String) -> Boolean)? = null

    fun set(editor: Any, uri: String?) {
        if (uri == null) byEditor.remove(editor) else byEditor[editor] = docId(uri)
    }

    /** Installs a process-wide open-document checker (e.g. querying all live multi-window editors). */
    fun setExternalChecker(checker: ((String) -> Boolean)?) {
        externalChecker = checker
    }

    fun isOpen(uri: String): Boolean {
        val id = docId(uri)
        if (id in byEditor.values) return true
        return externalChecker?.let { runCatching { it(uri) }.getOrDefault(false) } == true
    }

    internal fun clearAll() {
        byEditor.clear()
        externalChecker = null
    }

    private fun docId(uri: String): String =
        runCatching { DocumentsContract.getDocumentId(Uri.parse(uri)) }.getOrNull() ?: uri
}
