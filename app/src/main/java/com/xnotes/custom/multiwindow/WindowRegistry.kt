package com.xnotes.custom.multiwindow

import android.app.Activity
import android.content.Intent
import com.xnotes.EditorActivity
import com.xnotes.ui.Editor
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Pure JVM slot, lifecycle, and open-document conflict manager for multi-instance windows.
 *
 * Enforces a hard cap of [maxInstances] concurrent windows (default 10), assigns stable slots
 * `0 until maxInstances` for isolated session persistence, gates shared temp-directory purges
 * so opening a second window never deletes live PDFs/images owned by an already-open window,
 * and tracks open document keys across all windows to prevent concurrent autosave clobbering.
 */
class WindowSlotManager(val maxInstances: Int = MAX_INSTANCES) {

    data class Acquisition(val slot: Int, val isFirstWindow: Boolean)

    private val lock = Any()
    private val tokenToSlot = LinkedHashMap<String, Int>()
    private val startedTokens = LinkedHashSet<String>()
    private val openDocuments = LinkedHashMap<Pair<String, String>, String>()

    val activeCount: Int
        get() = synchronized(lock) { tokenToSlot.size }

    val canOpenAnother: Boolean
        get() = synchronized(lock) { tokenToSlot.size < maxInstances }

    /**
     * Acquire a window slot for [token], preferring [preferredSlot] when recreating an activity.
     * Returns `null` when [maxInstances] distinct windows are already active.
     */
    fun acquire(token: String, preferredSlot: Int? = null): Acquisition? = synchronized(lock) {
        tokenToSlot[token]?.let { existing ->
            return Acquisition(existing, isFirstWindow = tokenToSlot.size == 1)
        }
        if (tokenToSlot.size >= maxInstances) return null
        val wasEmpty = tokenToSlot.isEmpty()
        val used = tokenToSlot.values.toSet()
        val slot = if (preferredSlot != null && preferredSlot in 0 until maxInstances && preferredSlot !in used) {
            preferredSlot
        } else {
            (0 until maxInstances).firstOrNull { it !in used } ?: return null
        }
        tokenToSlot[token] = slot
        Acquisition(slot, isFirstWindow = wasEmpty)
    }

    /** Release [token]'s slot, started flag, and any tracked open documents. */
    fun release(token: String): Int? = synchronized(lock) {
        startedTokens.remove(token)
        openDocuments.entries.removeAll { it.key.first == token }
        tokenToSlot.remove(token)
    }

    fun markStarted(token: String) = synchronized(lock) {
        if (token in tokenToSlot) startedTokens.add(token)
    }

    fun markStopped(token: String) = synchronized(lock) {
        startedTokens.remove(token)
    }

    fun hasAnyStartedWindows(): Boolean = synchronized(lock) {
        startedTokens.isNotEmpty()
    }

    /** Record that `(windowToken, paneId)` currently holds [docKey] open (or clear when null). */
    fun setOpenDocument(windowToken: String, paneId: String, docKey: String?) = synchronized(lock) {
        val key = windowToken to paneId
        if (docKey.isNullOrEmpty()) openDocuments.remove(key)
        else openDocuments[key] = docKey
    }

    /** True if any live window/pane currently holds [docKey] open. */
    fun isDocumentOpen(docKey: String?): Boolean = synchronized(lock) {
        if (docKey.isNullOrEmpty()) return false
        openDocuments.any { (_, v) -> v == docKey }
    }

    /** True if any OTHER live window/pane currently holds [docKey] open. */
    fun isDocumentOpenElsewhere(windowToken: String, paneId: String, docKey: String?): Boolean = synchronized(lock) {
        if (docKey.isNullOrEmpty()) return false
        val self = windowToken to paneId
        openDocuments.any { (k, v) -> k != self && v == docKey }
    }

    /** Clear all open-document records belonging to [windowToken]. */
    fun clearDocumentsForWindow(windowToken: String) = synchronized(lock) {
        openDocuments.entries.removeAll { it.key.first == windowToken }
    }

    /**
     * Session directory name for a given [slot] and pane:
     * slot 0 keeps the exact upstream `"session"` / `"session-b"` names; extra windows isolate
     * into `"session-w1"` .. `"session-w9"` (and `"-b"` for their split secondary pane).
     */
    fun sessionDirName(slot: Int, secondaryPane: Boolean): String = when {
        slot <= 0 && !secondaryPane -> "session"
        slot <= 0 -> "session-b"
        !secondaryPane -> "session-w$slot"
        else -> "session-w$slot-b"
    }

    companion object {
        const val MAX_INSTANCES = 10
    }
}

/**
 * Process-wide multi-instance registry bridging [EditorActivity], [Editor], and `PdfExports`.
 */
object WindowRegistry {
    const val MAX_INSTANCES = WindowSlotManager.MAX_INSTANCES
    const val EXTRA_OPEN_URI = "com.xnotes.extra.OPEN_URI"
    const val EXTRA_WINDOW_TOKEN = "com.xnotes.extra.WINDOW_TOKEN"
    const val STATE_WINDOW_SLOT = "com.xnotes.state.WINDOW_SLOT"
    const val STATE_WINDOW_TOKEN = "com.xnotes.state.WINDOW_TOKEN"

    val slots = WindowSlotManager(MAX_INSTANCES)

    private val livePrimaryEditors = CopyOnWriteArrayList<Editor>()

    fun newToken(): String = UUID.randomUUID().toString()

    fun registerPrimaryEditor(editor: Editor) {
        if (livePrimaryEditors.none { it === editor }) livePrimaryEditors.add(editor)
    }

    fun unregisterPrimaryEditor(editor: Editor) {
        livePrimaryEditors.removeAll { it === editor }
    }

    /** Returns any currently live primary [Editor] (for background `PdfExports` queue delegation). */
    fun anyLivePrimaryEditor(): Editor? = livePrimaryEditors.firstOrNull()

    /** Nudge other open windows' Explorers so newly created/renamed/deleted files appear cleanly. */
    fun notifyTreeChanged(except: Editor? = null) {
        for (ed in livePrimaryEditors) {
            if (ed !== except) ed.refreshExplorerIfVisible()
        }
    }

    /**
     * Launch an independent XNotes MD window task (supports Split Screen, Floating/Pop-up Window,
     * and Android Desktop Windowing). Returns `false` if [MAX_INSTANCES] windows are already open.
     */
    fun launchNewWindow(activity: Activity, openUri: String? = null, adjacent: Boolean = true): Boolean {
        if (!slots.canOpenAnother) return false
        val intent = Intent(activity, EditorActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            if (adjacent) addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            putExtra(EXTRA_WINDOW_TOKEN, newToken())
            if (!openUri.isNullOrEmpty()) putExtra(EXTRA_OPEN_URI, openUri)
        }
        return runCatching {
            activity.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
