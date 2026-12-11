package com.xnotes.custom.sync

import com.xnotes.custom.sync.dropbox.DropboxApi
import com.xnotes.custom.sync.gdrive.GoogleDriveService
import com.xnotes.custom.sync.nextcloud.NextcloudDav
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class SyncConfigAndProvidersTest {

    @Test
    fun syncConfigJsonRoundTripPreservesFieldsAndNeverStoresSecrets() {
        val original = SyncConfig(
            serviceId = "nextcloud",
            folders = mapOf(
                "nextcloud" to CloudFolder("/remote.php/dav/files/alice/Notes/", "Notes"),
                "gdrive" to CloudFolder("folder123", "XNotes"),
            ),
            direction = SyncDirection.UPLOAD,
            intervalMinutes = 360,
            wifiOnly = true,
            syncOnAppOpen = false,
            syncOnNoteExit = true,
            syncOnAppClose = false,
            syncTrash = true,
        )

        val json = original.toJson()
        val raw = json.toString()
        assertFalse("Config JSON must never contain password keys", "password" in raw.lowercase())
        assertFalse("Config JSON must never contain token keys", "token" in raw.lowercase())

        val restored = SyncConfig.fromJson(JSONObject(raw))
        assertEquals(original, restored)

        // Unknown interval falls back safely to 60 minutes
        val weirdInterval = SyncConfig.fromJson(JSONObject(raw).put("interval_minutes", 999))
        assertEquals(60, weirdInterval.intervalMinutes)
    }

    @Test
    fun nextcloudAndGenericWebDavUrlResolutionWorks() {
        assertEquals("https://cloud.example.com", NextcloudDav.normalizeServerUrl("  cloud.example.com/  "))
        assertEquals("http://192.168.1.50:8080", NextcloudDav.normalizeServerUrl("http://192.168.1.50:8080/"))

        assertTrue(NextcloudDav.schemeAllowed("https://cloud.example.com", httpsOnly = true))
        assertFalse(NextcloudDav.schemeAllowed("http://192.168.1.50", httpsOnly = true))
        assertTrue(NextcloudDav.schemeAllowed("http://192.168.1.50", httpsOnly = false))

        assertFalse(NextcloudDav.looksLikeDirectWebDavUrl("https://cloud.example.com"))
        assertTrue(NextcloudDav.looksLikeDirectWebDavUrl("https://cloud.example.com/remote.php/dav/files/alice/"))
        assertTrue(NextcloudDav.looksLikeDirectWebDavUrl("https://app.koofr.net/dav/Koofr/Notes"))
        assertTrue(NextcloudDav.looksLikeDirectWebDavUrl("https://nas.local:5006/webdav/notes"))

        assertEquals(
            "/nextcloud/remote.php/dav/files/alice%20smith/",
            NextcloudDav.resolveNextcloudRootHref("https://home.example.com/nextcloud", "alice smith"),
        )
        assertEquals(
            "/dav/Koofr/Notes/",
            NextcloudDav.resolveGenericWebDavRootHref("https://app.koofr.net/dav/Koofr/Notes"),
        )
        assertEquals(
            "/",
            NextcloudDav.resolveGenericWebDavRootHref("https://dav.example.com"),
        )
        assertEquals(
            "/dav/notes/a.xnote",
            NextcloudDav.normalizeHref("https://dav.example.com/dav/notes/a.xnote"),
        )
    }

    @Test
    fun dropboxContentHashAsciiEscapeAndCustomAppKeyWork() {
        // Known Dropbox content_hash vector for empty input: SHA-256("") = e3b0c442...
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            DropboxApi.contentHash(ByteArrayInputStream(ByteArray(0))),
        )
        // Non-empty single-block content_hash must be 64 lowercase hex chars
        val hash = DropboxApi.contentHash(ByteArrayInputStream("hello xnotes".toByteArray(Charsets.UTF_8)))
        assertEquals(64, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })

        assertEquals("""{"path":"/caf\u00e9.xnote"}""", DropboxApi.asciiEscape("""{"path":"/café.xnote"}"""))

        val verifier = DropboxApi.newVerifier()
        val defaultUrl = DropboxApi.authorizeUrl(verifier)
        assertTrue("client_id=${DropboxApi.DEFAULT_APP_KEY}" in defaultUrl)
        val customUrl = DropboxApi.authorizeUrl(verifier, appKey = "my_custom_key_123")
        assertTrue("client_id=my_custom_key_123" in customUrl)
    }

    @Test
    fun googleDriveDeveloperErrorExplainsOAuthClientSetup() {
        val devErr = GoogleDriveService.classifyErrorCode(10, "10: DEVELOPER_ERROR", "com.xnotes.md.debug")
        assertTrue(devErr.isOAuthConfigError)
        assertTrue("com.xnotes.md.debug" in devErr.message)
        assertTrue("SHA-1" in devErr.message)
        assertTrue("Google Drive API" in devErr.message)
        assertTrue("Test users" in devErr.message)

        val cancelled = GoogleDriveService.classifyErrorCode(
            GoogleDriveService.STATUS_SIGN_IN_CANCELLED,
            null,
            "com.xnotes.md.debug",
        )
        assertFalse(cancelled.isOAuthConfigError)
    }

    @Test
    fun sidecarMergeAndConflictCopyNamingWork() {
        val merged = JSONObject(
            SidecarMerge.merge(
                local = """{"colors":{"a.xnote":"#ff0000"},"pins":["p1","p2"]}""",
                remote = """{"colors":{"a.xnote":"#00ff00","b.xnote":"#0000ff"},"pins":["p2","p3"]}""",
            ),
        )
        assertEquals("#ff0000", merged.getJSONObject("colors").getString("a.xnote"))
        assertEquals("#0000ff", merged.getJSONObject("colors").getString("b.xnote"))
        assertEquals(3, merged.getJSONArray("pins").length())

        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse("2026-12-01 14:30:45")!!
        val first = SyncConflict.copyPath("notes/math.xnote", now = date)
        assertEquals("notes/math (Sync Conflict 2026-12-01 1430).xnote", first)
        assertTrue(SyncConflict.isCopy(first))

        val second = SyncConflict.copyPath("notes/math.xnote", now = date, taken = { it == first })
        assertEquals("notes/math (Sync Conflict 2026-12-01 143045).xnote", second)
        assertTrue(SyncConflict.isCopy(second))
        assertNotNull(SyncConflict.explain(second, null))
    }

    @Test
    fun syncTimeFormatUses12HourClockWithAmPm() {
        val utc = TimeZone.getTimeZone("UTC")
        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = utc }

        val midnight = parser.parse("2026-12-01 00:05:09")!!.time
        assertEquals("12:05 AM", SyncTimeFormat.formatShortTime12h(midnight, Locale.US, utc))
        assertEquals("Dec 1, 12:05 AM", SyncTimeFormat.formatDateTime12h(midnight, Locale.US, utc))
        assertEquals("2026-12-01 12:05:09 AM", SyncTimeFormat.formatLogTimestamp12h(midnight, Locale.US, utc))

        val morning = parser.parse("2026-12-01 09:30:00")!!.time
        assertEquals("9:30 AM", SyncTimeFormat.formatShortTime12h(morning, Locale.US, utc))
        assertEquals("Dec 1, 9:30 AM", SyncTimeFormat.formatDateTime12h(morning, Locale.US, utc))

        val noon = parser.parse("2026-12-01 12:00:00")!!.time
        assertEquals("12:00 PM", SyncTimeFormat.formatShortTime12h(noon, Locale.US, utc))
        assertEquals("Dec 1, 12:00 PM", SyncTimeFormat.formatDateTime12h(noon, Locale.US, utc))

        val evening = parser.parse("2026-12-01 23:45:19")!!.time
        assertEquals("11:45 PM", SyncTimeFormat.formatShortTime12h(evening, Locale.US, utc))
        assertEquals("Dec 1, 11:45 PM", SyncTimeFormat.formatDateTime12h(evening, Locale.US, utc))
        assertEquals("2026-12-01 11:45:19 PM", SyncTimeFormat.formatLogTimestamp12h(evening, Locale.US, utc))
    }

    @Test
    fun syncConfigPerFileRulesPriorityAndMoveCleanupRoundTrip() {
        val cfg = SyncConfig(
            serviceId = "gdrive",
            direction = SyncDirection.OFF,
            intervalMinutes = 0,
            wifiOnly = false,
            syncOnAppOpen = false,
            syncOnNoteExit = false,
            noteExitDelaySeconds = 30,
            syncOnAppClose = false,
            deviceId = "tab-uuid-1",
            devicePriority = 1,
            devicePriorityUpdatedAt = 5000L,
            keepConflictCopyOnPriorityOverride = false,
            fileRules = mapOf(
                "math/ch1.xnote" to FileSyncRule(
                    direction = SyncDirection.BOTH,
                    intervalMinutes = 15,
                    wifiOnly = true,
                    syncOnAppOpen = true,
                    syncOnNoteExit = true,
                    noteExitDelaySeconds = 60,
                    syncOnAppClose = false,
                ),
                "math/ch2.xnote" to FileSyncRule(
                    direction = SyncDirection.UPLOAD,
                    intervalMinutes = 0,
                    wifiOnly = false,
                    syncOnAppOpen = false,
                    syncOnNoteExit = true,
                    noteExitDelaySeconds = 10,
                    syncOnAppClose = true,
                ),
            ),
        )

        val restored = SyncConfig.fromJson(JSONObject(cfg.toJson().toString()))
        assertEquals(cfg, restored)
        assertEquals(15, restored.effectivePeriodicIntervalMinutes())
        assertTrue("Only active periodic rule requires Wi-Fi", restored.allPeriodicRequireWifi())
        assertTrue(restored.anySyncsOnAppOpen())
        assertTrue(restored.anySyncsOnAppClose())

        // Folder rename rekeys all descendant file rules
        val moved = restored.withMovedFileRule("math", "physics")
        assertTrue(moved.hasCustomRule("physics/ch1.xnote"))
        assertTrue(moved.hasCustomRule("physics/ch2.xnote"))
        assertFalse(moved.hasCustomRule("math/ch1.xnote"))

        // Deleting a folder drops all descendant file rules
        val deleted = moved.withoutFileRule("physics")
        assertTrue(deleted.fileRules.isEmpty())
        assertEquals(0, deleted.effectivePeriodicIntervalMinutes())
    }

    @Test
    fun deviceRegistryMergeAndConflictWinnerRulesWork() {
        val tabSnap = SyncDeviceRegistry.Snapshot(
            devices = mapOf(
                "tab" to SyncDeviceRegistry.DeviceInfo("tab", "Galaxy Tab S9", priority = 1, priorityUpdatedAt = 200L, lastSeenAt = 300L),
                "phone" to SyncDeviceRegistry.DeviceInfo("phone", "Phone", priority = 2, priorityUpdatedAt = 250L, lastSeenAt = 100L),
            ),
            writers = mapOf(
                "a.xnote" to SyncDeviceRegistry.FileWriter("tab", 1, writtenAt = 500L),
            ),
        )
        val phoneSnap = SyncDeviceRegistry.Snapshot(
            devices = mapOf(
                "phone" to SyncDeviceRegistry.DeviceInfo("phone", "My Phone", priority = 0, priorityUpdatedAt = 100L, lastSeenAt = 400L),
            ),
            writers = mapOf(
                "a.xnote" to SyncDeviceRegistry.FileWriter("phone", 2, writtenAt = 200L),
                "b.xnote" to SyncDeviceRegistry.FileWriter("phone", 2, writtenAt = 350L),
            ),
        )

        val merged = SyncDeviceRegistry.merge(phoneSnap, tabSnap)
        // Newer priorityUpdatedAt (250 > 100) wins for phone priority, while newer lastSeenAt (400 > 100) keeps phone's fresh name
        assertEquals(2, merged.devices["phone"]!!.priority)
        assertEquals("My Phone", merged.devices["phone"]!!.name)
        assertEquals("tab", merged.writers["a.xnote"]!!.deviceId)
        assertEquals("phone", merged.writers["b.xnote"]!!.deviceId)

        // JSON round-trip
        assertEquals(merged, SyncDeviceRegistry.fromJson(SyncDeviceRegistry.toJson(merged)))

        // Priority conflict winner matrix
        assertEquals(
            SyncDeviceRegistry.ConflictWinner.LOCAL,
            SyncDeviceRegistry.decideConflictWinner(localPriority = 1, remotePriority = 2, localModifiedMs = 100L, remoteModifiedMs = 999L),
        )
        assertEquals(
            SyncDeviceRegistry.ConflictWinner.REMOTE,
            SyncDeviceRegistry.decideConflictWinner(localPriority = 2, remotePriority = 1, localModifiedMs = 999L, remoteModifiedMs = 100L),
        )
        assertEquals(
            SyncDeviceRegistry.ConflictWinner.LOCAL,
            SyncDeviceRegistry.decideConflictWinner(localPriority = 1, remotePriority = 0, localModifiedMs = 100L, remoteModifiedMs = 999L),
        )
        assertEquals(
            SyncDeviceRegistry.ConflictWinner.REMOTE,
            SyncDeviceRegistry.decideConflictWinner(localPriority = 0, remotePriority = 2, localModifiedMs = 999L, remoteModifiedMs = 100L),
        )
        // Equal priorities -> Newest Modified Wins
        assertEquals(
            SyncDeviceRegistry.ConflictWinner.REMOTE,
            SyncDeviceRegistry.decideConflictWinner(localPriority = 0, remotePriority = 0, localModifiedMs = 100L, remoteModifiedMs = 200L),
        )
        assertEquals(
            SyncDeviceRegistry.ConflictWinner.LOCAL,
            SyncDeviceRegistry.decideConflictWinner(localPriority = 1, remotePriority = 1, localModifiedMs = 300L, remoteModifiedMs = 200L),
        )
    }
}
