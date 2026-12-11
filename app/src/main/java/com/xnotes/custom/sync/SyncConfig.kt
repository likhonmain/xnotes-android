package com.xnotes.custom.sync

import android.content.Context
import com.xnotes.platform.JsonStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Sync direction for the active provider or an individual file rule. */
enum class SyncDirection(val id: String) {
    BOTH("both"),
    UPLOAD("up"),
    DOWNLOAD("down"),
    OFF("off");

    val allowsUpload: Boolean get() = this == BOTH || this == UPLOAD
    val allowsDownload: Boolean get() = this == BOTH || this == DOWNLOAD

    companion object {
        fun fromId(id: String?): SyncDirection = entries.firstOrNull { it.id == id } ?: BOTH
    }
}

/** Selected remote folder for one cloud provider. */
data class CloudFolder(val id: String, val name: String)

/**
 * Per-file sync override mirroring the global sync timing and direction options for one
 * specific note/PDF/canvas (keyed by NFC-normalized relative path inside [SyncConfig.fileRules]).
 */
data class FileSyncRule(
    val direction: SyncDirection = SyncDirection.BOTH,
    /** Periodic sync interval in minutes; `0` means manual only. */
    val intervalMinutes: Int = 60,
    val wifiOnly: Boolean = false,
    val syncOnAppOpen: Boolean = true,
    val syncOnNoteExit: Boolean = true,
    /** Delay in seconds after closing this note before syncing (`0` = immediately). */
    val noteExitDelaySeconds: Int = 0,
    val syncOnAppClose: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("direction", direction.id)
        .put("interval_minutes", intervalMinutes)
        .put("wifi_only", wifiOnly)
        .put("sync_on_app_open", syncOnAppOpen)
        .put("sync_on_note_exit", syncOnNoteExit)
        .put("note_exit_delay_seconds", noteExitDelaySeconds)
        .put("sync_on_app_close", syncOnAppClose)

    companion object {
        fun fromJson(obj: JSONObject): FileSyncRule {
            val rawInterval = obj.optInt("interval_minutes", 60)
            val interval = if (rawInterval in SyncConfig.ALLOWED_INTERVALS) rawInterval else 60
            val rawDelay = obj.optInt("note_exit_delay_seconds", 0)
            val delay = if (rawDelay in SyncConfig.ALLOWED_CLOSE_DELAYS) rawDelay else 0
            return FileSyncRule(
                direction = SyncDirection.fromId(obj.optString("direction", SyncDirection.BOTH.id)),
                intervalMinutes = interval,
                wifiOnly = obj.optBoolean("wifi_only", false),
                syncOnAppOpen = obj.optBoolean("sync_on_app_open", true),
                syncOnNoteExit = obj.optBoolean("sync_on_note_exit", true),
                noteExitDelaySeconds = delay,
                syncOnAppClose = obj.optBoolean("sync_on_app_close", true),
            )
        }
    }
}

/**
 * Dedicated sync configuration stored at `filesDir/config/sync_config.json`.
 *
 * Intentionally separated from `settings.json` so cloud sync settings never conflict with
 * upstream `Settings.kt` and credentials/provider selections never leak into settings backups.
 * Secrets (OAuth tokens, app passwords) are NEVER stored here; they live exclusively in [SecureBlob].
 */
data class SyncConfig(
    val serviceId: String = CloudServices.NONE,
    val folders: Map<String, CloudFolder> = emptyMap(),
    val direction: SyncDirection = SyncDirection.BOTH,
    /** Periodic background sync interval in minutes; `0` means manual only. */
    val intervalMinutes: Int = 60,
    val wifiOnly: Boolean = false,
    val syncOnAppOpen: Boolean = true,
    val syncOnNoteExit: Boolean = true,
    /** Global delay in seconds after closing a note before syncing (`0` = immediately). */
    val noteExitDelaySeconds: Int = 0,
    val syncOnAppClose: Boolean = true,
    /** Whether to also sync `.xnote/trash/` (off by default to keep backups lean). */
    val syncTrash: Boolean = false,
    /** Persistent per-install device ID used in `.xnote/sync-devices.json`. */
    val deviceId: String = "",
    /** Explicit conflict-resolution priority (`0` = Auto / Newest wins, `1..5` where `1` is highest). */
    val devicePriority: Int = 0,
    val devicePriorityUpdatedAt: Long = 0L,
    /** When true, genuine conflicts still save the lower-priority device's diverging copy as `(Sync Conflict ...)`. */
    val keepConflictCopyOnPriorityOverride: Boolean = true,
    /** Per-file sync setting overrides keyed by NFC-normalized relative path. */
    val fileRules: Map<String, FileSyncRule> = emptyMap(),
) {
    fun folderFor(serviceId: String): CloudFolder? = folders[serviceId]

    fun globalAsFileRule(): FileSyncRule = FileSyncRule(
        direction = direction,
        intervalMinutes = intervalMinutes,
        wifiOnly = wifiOnly,
        syncOnAppOpen = syncOnAppOpen,
        syncOnNoteExit = syncOnNoteExit,
        noteExitDelaySeconds = noteExitDelaySeconds,
        syncOnAppClose = syncOnAppClose,
    )

    fun ruleFor(relativePath: String): FileSyncRule? = fileRules[LocalNoteStore.nfc(relativePath)]

    fun hasCustomRule(relativePath: String): Boolean = LocalNoteStore.nfc(relativePath) in fileRules

    fun effectiveRuleFor(relativePath: String): FileSyncRule =
        ruleFor(relativePath) ?: globalAsFileRule()

    /** Minimum active periodic interval across global settings and per-file rules, or `0` if all manual. */
    fun effectivePeriodicIntervalMinutes(): Int {
        val candidates = ArrayList<Int>()
        if (direction != SyncDirection.OFF && intervalMinutes > 0) candidates.add(intervalMinutes)
        for (rule in fileRules.values) {
            if (rule.direction != SyncDirection.OFF && rule.intervalMinutes > 0) {
                candidates.add(rule.intervalMinutes)
            }
        }
        return candidates.minOrNull() ?: 0
    }

    /** True only when EVERY active periodic target requires unmetered Wi-Fi. */
    fun allPeriodicRequireWifi(): Boolean {
        var any = false
        if (direction != SyncDirection.OFF && intervalMinutes > 0) {
            any = true
            if (!wifiOnly) return false
        }
        for (rule in fileRules.values) {
            if (rule.direction != SyncDirection.OFF && rule.intervalMinutes > 0) {
                any = true
                if (!rule.wifiOnly) return false
            }
        }
        return any
    }

    fun anySyncsOnAppOpen(): Boolean =
        (direction != SyncDirection.OFF && syncOnAppOpen) ||
            fileRules.values.any { it.direction != SyncDirection.OFF && it.syncOnAppOpen }

    fun anySyncsOnAppClose(): Boolean =
        (direction != SyncDirection.OFF && syncOnAppClose) ||
            fileRules.values.any { it.direction != SyncDirection.OFF && it.syncOnAppClose }

    fun withFileRule(relativePath: String, rule: FileSyncRule?): SyncConfig {
        val key = LocalNoteStore.nfc(relativePath)
        val next = if (rule == null) fileRules - key else fileRules + (key to rule)
        return copy(fileRules = next)
    }

    fun withMovedFileRule(oldRelativePath: String, newRelativePath: String): SyncConfig {
        val oldKey = LocalNoteStore.nfc(oldRelativePath)
        val newKey = LocalNoteStore.nfc(newRelativePath)
        if (oldKey == newKey || fileRules.isEmpty()) return this
        val next = LinkedHashMap<String, FileSyncRule>(fileRules.size)
        var changed = false
        for ((k, v) in fileRules) {
            when {
                k == oldKey -> {
                    next[newKey] = v
                    changed = true
                }
                k.startsWith("$oldKey/") -> {
                    next[newKey + k.removePrefix(oldKey)] = v
                    changed = true
                }
                else -> next[k] = v
            }
        }
        return if (changed) copy(fileRules = next) else this
    }

    fun withoutFileRule(relativePath: String): SyncConfig {
        val key = LocalNoteStore.nfc(relativePath)
        if (fileRules.isEmpty()) return this
        val next = fileRules.filterKeys { it != key && !it.startsWith("$key/") }
        return if (next.size != fileRules.size) copy(fileRules = next) else this
    }

    fun toJson(): JSONObject {
        val foldersObj = JSONObject()
        for ((k, v) in folders) {
            foldersObj.put(k, JSONObject().put("id", v.id).put("name", v.name))
        }
        val out = JSONObject()
            .put("version", 2)
            .put("service_id", serviceId)
            .put("folders", foldersObj)
            .put("direction", direction.id)
            .put("interval_minutes", intervalMinutes)
            .put("wifi_only", wifiOnly)
            .put("sync_on_app_open", syncOnAppOpen)
            .put("sync_on_note_exit", syncOnNoteExit)
            .put("sync_on_app_close", syncOnAppClose)
            .put("sync_trash", syncTrash)
        if (noteExitDelaySeconds != 0) out.put("note_exit_delay_seconds", noteExitDelaySeconds)
        if (deviceId.isNotEmpty()) out.put("device_id", deviceId)
        if (devicePriority != 0) out.put("device_priority", devicePriority)
        if (devicePriorityUpdatedAt != 0L) out.put("device_priority_updated_at", devicePriorityUpdatedAt)
        if (!keepConflictCopyOnPriorityOverride) out.put("keep_conflict_copy_on_priority_override", false)
        if (fileRules.isNotEmpty()) {
            val rulesObj = JSONObject()
            for ((path, rule) in fileRules) rulesObj.put(path, rule.toJson())
            out.put("file_rules", rulesObj)
        }
        return out
    }

    companion object {
        val ALLOWED_INTERVALS = listOf(0, 15, 30, 60, 360, 1440)
        val ALLOWED_CLOSE_DELAYS = listOf(0, 10, 30, 60, 300)

        fun fromJson(obj: JSONObject): SyncConfig {
            val folders = LinkedHashMap<String, CloudFolder>()
            obj.optJSONObject("folders")?.let { fObj ->
                for (key in fObj.keys()) {
                    val item = fObj.optJSONObject(key) ?: continue
                    val id = item.optString("id", "")
                    val name = item.optString("name", "")
                    if (id.isNotEmpty()) folders[key] = CloudFolder(id, name)
                }
            }
            val rules = LinkedHashMap<String, FileSyncRule>()
            obj.optJSONObject("file_rules")?.let { rObj ->
                for (key in rObj.keys()) {
                    val item = rObj.optJSONObject(key) ?: continue
                    val clean = LocalNoteStore.nfc(key).trim()
                    if (clean.isNotEmpty()) rules[clean] = FileSyncRule.fromJson(item)
                }
            }
            val rawInterval = obj.optInt("interval_minutes", 60)
            val interval = if (rawInterval in ALLOWED_INTERVALS) rawInterval else 60
            val rawDelay = obj.optInt("note_exit_delay_seconds", 0)
            val delay = if (rawDelay in ALLOWED_CLOSE_DELAYS) rawDelay else 0
            return SyncConfig(
                serviceId = obj.optString("service_id", CloudServices.NONE).ifBlank { CloudServices.NONE },
                folders = folders,
                direction = SyncDirection.fromId(obj.optString("direction", SyncDirection.BOTH.id)),
                intervalMinutes = interval,
                wifiOnly = obj.optBoolean("wifi_only", false),
                syncOnAppOpen = obj.optBoolean("sync_on_app_open", true),
                syncOnNoteExit = obj.optBoolean("sync_on_note_exit", true),
                noteExitDelaySeconds = delay,
                syncOnAppClose = obj.optBoolean("sync_on_app_close", true),
                syncTrash = obj.optBoolean("sync_trash", false),
                deviceId = obj.optString("device_id", "").trim(),
                devicePriority = obj.optInt("device_priority", 0).coerceIn(0, 9),
                devicePriorityUpdatedAt = obj.optLong("device_priority_updated_at", 0L).coerceAtLeast(0L),
                keepConflictCopyOnPriorityOverride = obj.optBoolean("keep_conflict_copy_on_priority_override", true),
                fileRules = rules,
            )
        }
    }
}

/** Process-wide atomic store for [SyncConfig] backed by `filesDir/config/sync_config.json`. */
object SyncConfigStore {
    private const val FILE_NAME = "sync_config.json"

    private val lock = Any()
    private val _flow = MutableStateFlow(SyncConfig())
    @Volatile private var loaded = false

    val flow: StateFlow<SyncConfig> = _flow.asStateFlow()

    fun file(context: Context): File = File(File(context.applicationContext.filesDir, "config"), FILE_NAME)

    fun load(context: Context): SyncConfig {
        if (loaded) return _flow.value
        synchronized(lock) {
            if (!loaded) {
                val store = JsonStore(file(context))
                var cfg = SyncConfig.fromJson(store.read())
                if (cfg.deviceId.isBlank()) {
                    cfg = cfg.copy(deviceId = UUID.randomUUID().toString())
                    runCatching { store.write(cfg.toJson()) }
                }
                _flow.value = cfg
                loaded = true
            }
            return _flow.value
        }
    }

    fun observe(context: Context): StateFlow<SyncConfig> {
        load(context)
        return flow
    }

    fun save(context: Context, config: SyncConfig): SyncConfig = synchronized(lock) {
        val withId = if (config.deviceId.isBlank()) config.copy(deviceId = UUID.randomUUID().toString()) else config
        JsonStore(file(context)).write(withId.toJson())
        _flow.value = withId
        loaded = true
        withId
    }

    fun update(context: Context, transform: (SyncConfig) -> SyncConfig): SyncConfig = synchronized(lock) {
        val current = if (loaded) _flow.value else SyncConfig.fromJson(JsonStore(file(context)).read())
        val ensured = if (current.deviceId.isBlank()) current.copy(deviceId = UUID.randomUUID().toString()) else current
        val nextRaw = transform(ensured)
        val next = if (nextRaw.deviceId.isBlank()) nextRaw.copy(deviceId = ensured.deviceId) else nextRaw
        JsonStore(file(context)).write(next.toJson())
        _flow.value = next
        loaded = true
        next
    }
}
