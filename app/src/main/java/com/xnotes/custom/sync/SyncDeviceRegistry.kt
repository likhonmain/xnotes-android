package com.xnotes.custom.sync

import org.json.JSONObject

/**
 * Synced multi-device priority registry and per-file last-writer index stored in
 * `.xnote/sync-devices.json` inside the cloud sync folder.
 *
 * Works identically across Google Drive, Nextcloud / Generic WebDAV, and Dropbox.
 * Priority is ONLY consulted during genuine two-sided conflicts (or missing-baseline clashes);
 * normal one-sided edits from any device (Priority 1 → 2 OR Priority 2 → 1) always sync cleanly.
 */
object SyncDeviceRegistry {
    /** Relative path of the synced device registry inside the notes tree. */
    const val REGISTRY_PATH = ".xnote/sync-devices.json"

    /** Allowed priority ranks: `0` = Auto (Newest wins), `1..5` where `1` is highest priority. */
    val ALLOWED_PRIORITIES = listOf(0, 1, 2, 3, 4, 5)

    enum class ConflictWinner { LOCAL, REMOTE }

    data class DeviceInfo(
        val deviceId: String,
        val name: String,
        /** `0` = Auto / unset, `1..9` = explicit priority rank (`1` is highest). */
        val priority: Int = 0,
        val priorityUpdatedAt: Long = 0L,
        val lastSeenAt: Long = 0L,
    )

    data class FileWriter(
        val deviceId: String,
        val priority: Int = 0,
        val writtenAt: Long = 0L,
    )

    data class Snapshot(
        val devices: Map<String, DeviceInfo> = emptyMap(),
        val writers: Map<String, FileWriter> = emptyMap(),
    )

    fun fromJson(raw: String?): Snapshot {
        if (raw.isNullOrBlank()) return Snapshot()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return Snapshot()
        val devices = LinkedHashMap<String, DeviceInfo>()
        root.optJSONObject("devices")?.let { dObj ->
            for (id in dObj.keys()) {
                val item = dObj.optJSONObject(id) ?: continue
                val cleanId = id.trim()
                if (cleanId.isEmpty()) continue
                devices[cleanId] = DeviceInfo(
                    deviceId = cleanId,
                    name = item.optString("name", cleanId).ifBlank { cleanId },
                    priority = item.optInt("priority", 0).coerceIn(0, 9),
                    priorityUpdatedAt = item.optLong("priorityUpdatedAt", 0L).coerceAtLeast(0L),
                    lastSeenAt = item.optLong("lastSeenAt", 0L).coerceAtLeast(0L),
                )
            }
        }
        val writers = LinkedHashMap<String, FileWriter>()
        root.optJSONObject("writers")?.let { wObj ->
            for (path in wObj.keys()) {
                val item = wObj.optJSONObject(path) ?: continue
                val devId = item.optString("deviceId", "").trim()
                if (devId.isEmpty()) continue
                writers[LocalNoteStore.nfc(path)] = FileWriter(
                    deviceId = devId,
                    priority = item.optInt("priority", 0).coerceIn(0, 9),
                    writtenAt = item.optLong("writtenAt", 0L).coerceAtLeast(0L),
                )
            }
        }
        return Snapshot(devices = devices, writers = writers)
    }

    fun toJson(snapshot: Snapshot): String {
        val dObj = JSONObject()
        for ((id, d) in snapshot.devices) {
            dObj.put(
                id,
                JSONObject()
                    .put("name", d.name)
                    .put("priority", d.priority)
                    .put("priorityUpdatedAt", d.priorityUpdatedAt)
                    .put("lastSeenAt", d.lastSeenAt),
            )
        }
        val wObj = JSONObject()
        for ((path, w) in snapshot.writers) {
            wObj.put(
                path,
                JSONObject()
                    .put("deviceId", w.deviceId)
                    .put("priority", w.priority)
                    .put("writtenAt", w.writtenAt),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("devices", dObj)
            .put("writers", wObj)
            .toString()
    }

    /**
     * Merges two registry snapshots cleanly:
     * - Each device's `(priority, priorityUpdatedAt)` comes from the newer `priorityUpdatedAt`
     *   so changing a device's priority on any synced device propagates everywhere.
     * - Each device's `(name, lastSeenAt)` comes from the newer `lastSeenAt`.
     * - Each file's writer comes from the newer `writtenAt`.
     */
    fun merge(local: Snapshot, remote: Snapshot): Snapshot {
        val devices = LinkedHashMap<String, DeviceInfo>()
        val allDeviceIds = LinkedHashSet<String>().apply {
            addAll(remote.devices.keys)
            addAll(local.devices.keys)
        }
        for (id in allDeviceIds) {
            val l = local.devices[id]
            val r = remote.devices[id]
            devices[id] = when {
                l != null && r != null -> {
                    val useRemotePriority = r.priorityUpdatedAt > l.priorityUpdatedAt
                    val useRemoteSeen = r.lastSeenAt > l.lastSeenAt
                    DeviceInfo(
                        deviceId = id,
                        name = if (useRemoteSeen) r.name else l.name,
                        priority = if (useRemotePriority) r.priority else l.priority,
                        priorityUpdatedAt = if (useRemotePriority) r.priorityUpdatedAt else l.priorityUpdatedAt,
                        lastSeenAt = maxOf(l.lastSeenAt, r.lastSeenAt),
                    )
                }
                l != null -> l
                else -> r!!
            }
        }
        val writers = LinkedHashMap<String, FileWriter>()
        val allPaths = LinkedHashSet<String>().apply {
            addAll(remote.writers.keys)
            addAll(local.writers.keys)
        }
        for (path in allPaths) {
            val l = local.writers[path]
            val r = remote.writers[path]
            writers[path] = when {
                l != null && r != null -> if (r.writtenAt > l.writtenAt) r else l
                l != null -> l
                else -> r!!
            }
        }
        return Snapshot(devices = devices, writers = writers)
    }

    fun mergeJson(localRaw: String, remoteRaw: String): String =
        toJson(merge(fromJson(localRaw), fromJson(remoteRaw)))

    /**
     * Registers or updates the current device in [snapshot]. If another device updated this
     * device's priority more recently (`existing.priorityUpdatedAt > priorityUpdatedAt`), that
     * remote priority is preserved so cross-device priority edits take effect cleanly.
     */
    fun withLocalDevice(
        snapshot: Snapshot,
        deviceId: String,
        name: String,
        priority: Int,
        priorityUpdatedAt: Long,
        nowMs: Long,
    ): Snapshot {
        if (deviceId.isBlank()) return snapshot
        val existing = snapshot.devices[deviceId]
        val keepExistingPriority = existing != null && existing.priorityUpdatedAt > priorityUpdatedAt
        val info = DeviceInfo(
            deviceId = deviceId,
            name = name.ifBlank { existing?.name ?: deviceId },
            priority = if (keepExistingPriority) existing!!.priority else priority.coerceIn(0, 9),
            priorityUpdatedAt = if (keepExistingPriority) existing!!.priorityUpdatedAt else priorityUpdatedAt,
            lastSeenAt = maxOf(existing?.lastSeenAt ?: 0L, nowMs),
        )
        return snapshot.copy(devices = snapshot.devices + (deviceId to info))
    }

    fun withDevicePriorityOverride(
        snapshot: Snapshot,
        targetDeviceId: String,
        newPriority: Int,
        updatedAt: Long,
    ): Snapshot {
        val existing = snapshot.devices[targetDeviceId] ?: return snapshot
        val updated = existing.copy(
            priority = newPriority.coerceIn(0, 9),
            priorityUpdatedAt = maxOf(updatedAt, existing.priorityUpdatedAt + 1L),
        )
        return snapshot.copy(devices = snapshot.devices + (targetDeviceId to updated))
    }

    fun withFileWriter(
        snapshot: Snapshot,
        relativePath: String,
        deviceId: String,
        priority: Int,
        writtenAt: Long,
    ): Snapshot {
        if (deviceId.isBlank()) return snapshot
        val key = LocalNoteStore.nfc(relativePath)
        return snapshot.copy(
            writers = snapshot.writers + (key to FileWriter(deviceId, priority.coerceIn(0, 9), writtenAt)),
        )
    }

    fun withoutFileWriter(snapshot: Snapshot, relativePath: String): Snapshot {
        val key = LocalNoteStore.nfc(relativePath)
        return if (key in snapshot.writers) snapshot.copy(writers = snapshot.writers - key) else snapshot
    }

    /** Resolves a device's current effective priority from [snapshot], falling back to [fallbackPriority]. */
    fun effectivePriorityOf(snapshot: Snapshot, deviceId: String?, fallbackPriority: Int = 0): Int {
        if (!deviceId.isNullOrBlank()) {
            snapshot.devices[deviceId]?.let { return it.priority.coerceIn(0, 9) }
        }
        return fallbackPriority.coerceIn(0, 9)
    }

    /**
     * Resolves which side stays as the canonical main file during a **genuine conflict**:
     * 1. Lower positive priority number wins (`1` beats `2`, `2` beats `3`, any `1..9` beats `0`/Auto).
     * 2. If both devices have the same priority (including both Auto/`0`), **Newest Modified Wins**.
     */
    fun decideConflictWinner(
        localPriority: Int,
        remotePriority: Int,
        localModifiedMs: Long,
        remoteModifiedMs: Long,
    ): ConflictWinner {
        val lp = if (localPriority > 0) localPriority else Int.MAX_VALUE
        val rp = if (remotePriority > 0) remotePriority else Int.MAX_VALUE
        return when {
            lp < rp -> ConflictWinner.LOCAL
            rp < lp -> ConflictWinner.REMOTE
            remoteModifiedMs > localModifiedMs -> ConflictWinner.REMOTE
            else -> ConflictWinner.LOCAL
        }
    }
}
