package com.xnotes.custom.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.core.util.DocumentKind
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * SAF tree crawler and crash-safe writer for the explorer browse root.
 *
 * Syncs `.xnote`, `.xcanvas`, `.pdf`, per-folder/root `.xnote/{colors,color-names,pins,conflicts}.json`,
 * and root `.xnote/templates/` (`.xtemplate` files). Excludes `.xnote/trash/` by default unless `includeTrash` is enabled.
 */
object LocalNoteStore {
    private const val SIDECAR_DIR = ".xnote"
    private const val TEMPLATES_SUBDIR = "templates"
    private const val TRASH_SUBDIR = "trash"
    private const val TRASH_INFO = "trash.json"
    private const val TEMPLATE_EXT = ".xtemplate"
    const val LEGACY_TRASH_DIR = ".trash"

    private val SIDECAR_FILES = setOf(
        "colors.json",
        "color-names.json",
        "pins.json",
        "conflicts.json",
        "descriptions.json",
        "sync-devices.json",
    )

    private const val TEMP_SUFFIX = ".synctmp"
    private const val BACKUP_SUFFIX = ".syncold"

    /** Folders whose provider does not support path-preserving rename swap. */
    private val noSwap: MutableSet<String> = ConcurrentHashMap.newKeySet()

    data class LocalEntry(
        val relativePath: String,
        val documentUri: String,
        val size: Long,
        val modified: Long,
    )

    class LocalTree(val files: List<LocalEntry>, val folders: Set<String>)

    /** Action needed to recover a leftover `.syncold` or `.synctmp` file after a crash. */
    data class SwapFix(val name: String, val to: String?)

    fun nfc(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC)

    fun isTrashPath(relativePath: String): Boolean =
        relativePath == LEGACY_TRASH_DIR ||
            relativePath.startsWith("$LEGACY_TRASH_DIR/") ||
            relativePath == "$SIDECAR_DIR/$TRASH_SUBDIR" ||
            relativePath.startsWith("$SIDECAR_DIR/$TRASH_SUBDIR/")

    fun isHiddenPath(relativePath: String): Boolean =
        relativePath.split("/").any { it.startsWith(".") }

    /** True for small JSON sidecars merged key-by-key via [SidecarMerge] (never binary `.xtemplate` ZIPs). */
    fun isSidecarJson(relativePath: String): Boolean {
        val parent = relativePath.substringBeforeLast('/', "")
        val name = relativePath.substringAfterLast('/')
        return (parent == SIDECAR_DIR || parent.endsWith("/$SIDECAR_DIR")) && name in SIDECAR_FILES
    }

    /**
     * Whether sync mirrors the directory at [relativePath]:
     * normal folders, any folder's `.xnote` sidecar, root `.xnote/templates`, and optionally trash.
     */
    fun syncsDir(relativePath: String, includeTrash: Boolean = false): Boolean {
        if (relativePath.isEmpty()) return false
        val segs = relativePath.split("/")
        return segs.indices.all { i ->
            val seg = segs[i]
            when {
                !seg.startsWith(".") -> true
                seg == LEGACY_TRASH_DIR -> includeTrash
                seg == SIDECAR_DIR -> when {
                    i == segs.lastIndex -> true
                    i == 0 && segs.size == 2 && segs[1] == TEMPLATES_SUBDIR -> true
                    i == 0 && includeTrash && segs[1] == TRASH_SUBDIR -> true
                    else -> false
                }
                else -> false
            }
        }
    }

    /**
     * Whether sync tracks the file at [relativePath]:
     * `.xnote`, `.xcanvas`, `.pdf`, `.xnote/{colors,color-names,pins,conflicts,descriptions}.json`,
     * `.xnote/templates/` (`.xtemplate` files), and (when [includeTrash]) trash metadata & trashed docs.
     */
    fun syncsFile(relativePath: String, includeTrash: Boolean = false): Boolean {
        if (relativePath.isEmpty()) return false
        val parent = relativePath.substringBeforeLast('/', "")
        val name = relativePath.substringAfterLast('/')
        if (name.endsWith(TEMP_SUFFIX) || name.endsWith(BACKUP_SUFFIX)) return false
        if (parent.isNotEmpty() && !syncsDir(parent, includeTrash)) return false
        if (parent == SIDECAR_DIR || parent.endsWith("/$SIDECAR_DIR")) return name in SIDECAR_FILES
        if (parent == "$SIDECAR_DIR/$TEMPLATES_SUBDIR") return name.endsWith(TEMPLATE_EXT, ignoreCase = true)
        if (name == TRASH_INFO) return includeTrash && relativePath.startsWith("$SIDECAR_DIR/$TRASH_SUBDIR/")
        return DocumentKind.isDocument(name)
    }

    fun listTree(
        context: Context,
        treeUri: String,
        recover: Boolean = false,
        includeTrash: Boolean = false,
    ): LocalTree {
        val tree = Uri.parse(treeUri)
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val out = ArrayList<LocalEntry>()
        val folders = HashSet<String>()
        val seen = HashSet<String>()
        val stack = ArrayDeque<Pair<String, String>>().apply { addLast(rootId to "") }
        while (stack.isNotEmpty()) {
            val (docId, prefix) = stack.removeLast()
            if (!seen.add(docId)) continue
            val initialKids = children(context, tree, docId)
            val kids = if (recover && finishSwaps(context, tree, docId, initialKids)) {
                children(context, tree, docId)
            } else {
                initialKids
            }
            for (child in kids) {
                val rel = if (prefix.isEmpty()) nfc(child.name) else "$prefix/${nfc(child.name)}"
                if (child.isDir) {
                    if (!syncsDir(rel, includeTrash)) continue
                    folders.add(rel)
                    stack.addLast(child.docId to rel)
                } else if (syncsFile(rel, includeTrash)) {
                    out.add(LocalEntry(rel, child.uri, child.size, child.modified))
                }
            }
        }
        return LocalTree(out, folders)
    }

    fun ensureDir(context: Context, treeUri: String, relativePath: String): String? {
        val tree = Uri.parse(treeUri)
        var parentId = DocumentsContract.getTreeDocumentId(tree)
        for (seg in relativePath.split("/")) {
            parentId = findChild(context, tree, parentId, seg, dir = true)
                ?: createDir(context, tree, parentId, seg)
                ?: return null
        }
        return parentId
    }

    /** Deletes [relativePath] only when empty (or holding solely a leaf `.xnote` sidecar with no subdirs). */
    fun deleteDirIfEmpty(context: Context, treeUri: String, relativePath: String): Boolean {
        val tree = Uri.parse(treeUri)
        var id = DocumentsContract.getTreeDocumentId(tree)
        for (seg in relativePath.split("/")) {
            id = findChild(context, tree, id, seg, dir = true) ?: return true
        }
        val kids = children(context, tree, id)
        val nonEmpty = kids.any { child ->
            if (!child.isDir || child.name != SIDECAR_DIR) return@any true
            children(context, tree, child.docId).any { it.isDir }
        }
        if (nonEmpty) return false
        return runCatching {
            DocumentsContract.deleteDocument(
                context.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, id),
            )
        }.getOrDefault(false)
    }

    fun copyTo(context: Context, documentUri: String, to: File): Boolean = runCatching {
        context.contentResolver.openInputStream(Uri.parse(documentUri))?.use { input ->
            to.outputStream().use { input.copyTo(it) }
        } != null
    }.getOrDefault(false)

    fun modifiedOf(context: Context, documentUri: String): Long = runCatching {
        context.contentResolver.query(
            Uri.parse(documentUri),
            arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null,
            null,
            null,
        )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L } ?: 0L
    }.getOrDefault(0L)

    /**
     * Crash-safely writes [from] to [relativePath] under [treeUri] using `.synctmp`/`.syncold`
     * rename swap where the SAF provider supports path-preserving renames, falling back to
     * direct overwrite otherwise.
     */
    fun writeNote(context: Context, treeUri: String, relativePath: String, from: File): String {
        val tree = Uri.parse(treeUri)
        val segments = relativePath.split("/")
        var parentId = DocumentsContract.getTreeDocumentId(tree)
        for (i in 0 until segments.size - 1) {
            parentId = findChild(context, tree, parentId, segments[i], dir = true)
                ?: createDir(context, tree, parentId, segments[i])
                ?: error("cannot create folder ${segments[i]}")
        }
        val fileName = segments.last()
        val resolver = context.contentResolver
        val doc = { id: String -> DocumentsContract.buildDocumentUriUsingTree(tree, id) }
        var why: String? = null
        fun write(uri: Uri): Boolean = try {
            (resolver.openOutputStream(uri, "wt")?.use { out -> from.inputStream().use { it.copyTo(out) } } != null)
                .also { if (!it) why = why ?: "write: no output stream" }
        } catch (e: Exception) {
            why = why ?: "write: ${e.message}"
            false
        }
        fun move(uri: Uri, name: String): Uri? = try {
            DocumentsContract.renameDocument(resolver, uri, name)
                .also { if (it == null) why = why ?: "rename to $name failed" }
        } catch (e: Exception) {
            why = why ?: "rename to $name: ${e.message}"
            null
        }

        val existing = findChild(context, tree, parentId, fileName, dir = false)?.let(doc)
        val tempName = fileName + TEMP_SUFFIX
        val folderKey = "$treeUri|$parentId"
        val temp = if (folderKey in noSwap) {
            null
        } else {
            findChild(context, tree, parentId, tempName, dir = false)?.let {
                runCatching { DocumentsContract.deleteDocument(resolver, doc(it)) }
            }
            runCatching {
                DocumentsContract.createDocument(resolver, doc(parentId), "application/octet-stream", tempName)
            }.getOrNull()
        }

        if (temp == null || !supportsRename(context, temp) || DocumentsContract.getDocumentId(temp) != "$parentId/$tempName") {
            if (temp != null) noSwap.add(folderKey)
            temp?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            val uri = existing ?: try {
                DocumentsContract.createDocument(resolver, doc(parentId), "application/octet-stream", fileName)
            } catch (e: Exception) {
                error("cannot create $fileName: ${e.message}")
            } ?: error("cannot create $fileName")
            if (!write(uri)) error("cannot write local file: $why")
            return uri.toString()
        }

        val placed = if (!write(temp)) {
            null
        } else if (existing == null) {
            move(temp, fileName)
        } else {
            val backup = move(existing, fileName + BACKUP_SUFFIX)
            val swapped = backup?.let { move(temp, fileName) }
            if (backup != null) {
                if (swapped != null) {
                    runCatching { DocumentsContract.deleteDocument(resolver, backup) }
                } else {
                    move(backup, fileName)
                }
            }
            swapped
        }
        if (placed == null) {
            runCatching { DocumentsContract.deleteDocument(resolver, temp) }
            error("cannot write local file: $why")
        }
        return placed.toString()
    }

    /**
     * Computes recovery actions for leftover `.syncold` and `.synctmp` files:
     * `.syncold` restores the original if missing (or is deleted if the new file already landed);
     * `.synctmp` is always deleted as it may be truncated.
     */
    fun swapFixes(names: List<String>): List<SwapFix> {
        val present = names.mapTo(HashSet()) { it.lowercase() }
        val fixes = ArrayList<SwapFix>()
        for (name in names) {
            when {
                name.endsWith(BACKUP_SUFFIX) -> fixes += SwapFix(
                    name,
                    name.removeSuffix(BACKUP_SUFFIX).takeIf { it.lowercase() !in present },
                )
                name.endsWith(TEMP_SUFFIX) -> fixes += SwapFix(name, null)
            }
        }
        return fixes
    }

    fun relativePathOf(treeUri: String, documentUri: String, includeTrash: Boolean = false): String? {
        val root = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(treeUri)) }.getOrNull() ?: return null
        val id = runCatching { DocumentsContract.getDocumentId(Uri.parse(documentUri)) }.getOrNull() ?: return null
        return id.removePrefix("$root/").takeIf {
            id.startsWith("$root/") && it.isNotEmpty() && syncsFile(it, includeTrash)
        }
    }

    fun entryAt(context: Context, treeUri: String, relativePath: String): LocalEntry? = runCatching {
        val tree = Uri.parse(treeUri)
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree,
            "${DocumentsContract.getTreeDocumentId(tree)}/$relativePath",
        )
        context.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null,
            null,
            null,
        )?.use { c ->
            if (!c.moveToFirst()) return@use null
            LocalEntry(
                relativePath = relativePath,
                documentUri = uri.toString(),
                size = if (c.isNull(0)) 0L else c.getLong(0),
                modified = if (c.isNull(1)) 0L else c.getLong(1),
            )
        }
    }.getOrNull()

    fun deleteLocal(context: Context, treeUri: String, relativePath: String): Boolean {
        val tree = Uri.parse(treeUri)
        var parentId = DocumentsContract.getTreeDocumentId(tree)
        val segments = relativePath.split("/")
        for (i in 0 until segments.size - 1) {
            parentId = findChild(context, tree, parentId, segments[i], dir = true) ?: return true
        }
        val fileId = findChild(context, tree, parentId, segments.last(), dir = false) ?: return true
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, fileId)
        return runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)
    }

    private data class Child(
        val name: String,
        val docId: String,
        val uri: String,
        val isDir: Boolean,
        val size: Long,
        val modified: Long,
    )

    private fun rename(context: Context, uri: Uri, name: String): Uri? =
        runCatching { DocumentsContract.renameDocument(context.contentResolver, uri, name) }.getOrNull()

    private fun supportsRename(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c ->
            c.moveToFirst() && (c.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0
        }
    }.getOrNull() == true

    private fun finishSwaps(context: Context, tree: Uri, folderId: String, kids: List<Child>): Boolean {
        val resolver = context.contentResolver
        val fixes = swapFixes(kids.filter { !it.isDir }.map { it.name })
        for (fix in fixes) {
            val uri = Uri.parse(kids.first { it.name == fix.name }.uri)
            if (fix.to == null || rename(context, uri, fix.to) != null) {
                if (fix.to == null) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                continue
            }
            val target = runCatching {
                DocumentsContract.createDocument(
                    resolver,
                    DocumentsContract.buildDocumentUriUsingTree(tree, folderId),
                    "application/octet-stream",
                    fix.to,
                )
            }.getOrNull()
            val copied = target != null && runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    resolver.openOutputStream(target, "wt")?.use { input.copyTo(it) }
                } != null
            }.getOrDefault(false)
            if (!copied) {
                target?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                error("Could not restore ${fix.to} from ${fix.name}")
            }
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
        }
        return fixes.isNotEmpty()
    }

    private fun children(context: Context, tree: Uri, parentDocId: String): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        val out = ArrayList<Child>()
        val cursor = context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            ),
            null,
            null,
            null,
        ) ?: throw IOException("Cannot list local folder $parentDocId")
        cursor.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val id = c.getString(1) ?: continue
                val isDir = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                val size = if (!c.isNull(3)) c.getLong(3) else 0L
                val modified = if (!c.isNull(4)) c.getLong(4) else 0L
                out.add(Child(name, id, uri, isDir, size, modified))
            }
        }
        return out
    }

    private fun findChild(context: Context, tree: Uri, parentDocId: String, name: String, dir: Boolean): String? =
        children(context, tree, parentDocId)
            .firstOrNull { it.isDir == dir && nfc(it.name).equals(nfc(name), ignoreCase = true) }
            ?.docId

    private fun createDir(context: Context, tree: Uri, parentDocId: String, name: String): String? {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentDocId)
        val uri = runCatching {
            DocumentsContract.createDocument(context.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)
        }.getOrNull() ?: return null
        return DocumentsContract.getDocumentId(uri)
    }
}
