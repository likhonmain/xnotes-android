package com.xnotes.custom.sync

import android.content.Context
import com.xnotes.platform.JsonStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

/** Sync direction for the active provider. */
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
    val syncOnAppClose: Boolean = true,
    /** Whether to also sync `.xnote/trash/` (off by default to keep backups lean). */
    val syncTrash: Boolean = false,
) {
    fun folderFor(serviceId: String): CloudFolder? = folders[serviceId]

    fun toJson(): JSONObject {
        val foldersObj = JSONObject()
        for ((k, v) in folders) {
            foldersObj.put(k, JSONObject().put("id", v.id).put("name", v.name))
        }
        return JSONObject()
            .put("version", 1)
            .put("service_id", serviceId)
            .put("folders", foldersObj)
            .put("direction", direction.id)
            .put("interval_minutes", intervalMinutes)
            .put("wifi_only", wifiOnly)
            .put("sync_on_app_open", syncOnAppOpen)
            .put("sync_on_note_exit", syncOnNoteExit)
            .put("sync_on_app_close", syncOnAppClose)
            .put("sync_trash", syncTrash)
    }

    companion object {
        val ALLOWED_INTERVALS = listOf(0, 15, 30, 60, 360, 1440)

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
            val rawInterval = obj.optInt("interval_minutes", 60)
            val interval = if (rawInterval in ALLOWED_INTERVALS) rawInterval else 60
            return SyncConfig(
                serviceId = obj.optString("service_id", CloudServices.NONE).ifBlank { CloudServices.NONE },
                folders = folders,
                direction = SyncDirection.fromId(obj.optString("direction", SyncDirection.BOTH.id)),
                intervalMinutes = interval,
                wifiOnly = obj.optBoolean("wifi_only", false),
                syncOnAppOpen = obj.optBoolean("sync_on_app_open", true),
                syncOnNoteExit = obj.optBoolean("sync_on_note_exit", true),
                syncOnAppClose = obj.optBoolean("sync_on_app_close", true),
                syncTrash = obj.optBoolean("sync_trash", false),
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
                val cfg = SyncConfig.fromJson(JsonStore(file(context)).read())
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
        JsonStore(file(context)).write(config.toJson())
        _flow.value = config
        loaded = true
        config
    }

    fun update(context: Context, transform: (SyncConfig) -> SyncConfig): SyncConfig = synchronized(lock) {
        val current = if (loaded) _flow.value else SyncConfig.fromJson(JsonStore(file(context)).read())
        val next = transform(current)
        JsonStore(file(context)).write(next.toJson())
        _flow.value = next
        loaded = true
        next
    }
}
