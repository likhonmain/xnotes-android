package com.xnotes.custom.sync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.custom.sync.CloudServices
import com.xnotes.custom.sync.FileSyncRule
import com.xnotes.custom.sync.SyncConfigStore
import com.xnotes.custom.sync.SyncCoordinator
import com.xnotes.custom.sync.SyncDirection
import com.xnotes.custom.sync.SyncManager
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.launch

private val FILE_INTERVAL_OPTIONS = listOf(
    15 to R.string.sync_interval_15m,
    30 to R.string.sync_interval_30m,
    60 to R.string.sync_interval_1h,
    360 to R.string.sync_interval_6h,
    1440 to R.string.sync_interval_daily,
    0 to R.string.sync_interval_manual,
)

private val FILE_CLOSE_DELAY_OPTIONS = listOf(
    0 to R.string.sync_close_delay_immediate,
    10 to R.string.sync_close_delay_10s,
    30 to R.string.sync_close_delay_30s,
    60 to R.string.sync_close_delay_1m,
    300 to R.string.sync_close_delay_5m,
)

/**
 * Per-file Cloud Sync modal opened from any note's three-dot (`⋮`) menu or File Preview.
 * Lets the user sync ONLY this specific file right now, or override the sync direction,
 * periodic frequency, Wi-Fi constraint, and open/close triggers (including post-close delay)
 * solely for this file.
 */
@Composable
fun FileSyncSettingsDialog(
    displayName: String,
    relativePath: String,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit = {},
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val config by remember(context) { SyncConfigStore.observe(context) }.collectAsState()
    val status by SyncManager.status.collectAsState()
    val service = CloudServices.byId(config.serviceId)
    val providerName = service?.displayName ?: stringResource(R.string.sync_section_title)

    val customRule = config.ruleFor(relativePath)
    val effectiveRule = customRule ?: config.globalAsFileRule()
    val isCustom = customRule != null

    var syncingThisFile by remember { mutableStateOf(false) }
    var lastMessage by remember { mutableStateOf<String?>(null) }
    var lastError by remember { mutableStateOf<String?>(null) }

    fun saveCustomRule(rule: FileSyncRule) {
        SyncCoordinator.setFileRule(context, relativePath, rule)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.menuBg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(SyncIcons.cloudSync, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.sync_file_dialog_title),
                        color = palette.text.toComposeColor(),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Text(
                        displayName,
                        color = palette.textDim.toComposeColor(),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(SyncIcons.close, stringResource(R.string.sync_close), tint = palette.text.toComposeColor())
                }
            }

            HorizontalDivider(color = palette.border.toComposeColor())

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Direct single-file sync button
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.panel.toComposeColor())
                        .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            relativePath,
                            color = palette.text.toComposeColor(),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        lastError?.let {
                            Text(it, color = palette.danger.toComposeColor(), fontSize = 11.sp)
                        } ?: lastMessage?.let {
                            Text(it, color = palette.accent.toComposeColor(), fontSize = 11.sp)
                        }
                    }
                    Button(
                        enabled = !syncingThisFile && !status.running && effectiveRule.direction != SyncDirection.OFF,
                        onClick = {
                            syncingThisFile = true
                            lastError = null
                            lastMessage = null
                            scope.launch {
                                val res = SyncCoordinator.syncSingleFile(context, relativePath, "file manual")
                                syncingThisFile = false
                                res.fold(
                                    { s ->
                                        val summary = context.getString(R.string.sync_status_summary, s.uploaded, s.downloaded) +
                                            (if (s.conflicts > 0) context.getString(R.string.sync_status_conflicts, s.conflicts) else "")
                                        val msg = context.getString(R.string.sync_file_done, displayName, summary)
                                        lastMessage = summary
                                        onFeedback(msg)
                                    },
                                    { e ->
                                        val err = e.message ?: "unknown error"
                                        lastError = err
                                        onFeedback(context.getString(R.string.sync_file_failed, err))
                                    },
                                )
                            }
                        },
                    ) {
                        if (syncingThisFile) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = palette.onAccent.toComposeColor(),
                            )
                            Spacer(Modifier.width(6.dp))
                        } else {
                            Icon(SyncIcons.sync, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(stringResource(R.string.sync_file_sync_this_now), fontSize = 12.sp)
                    }
                }

                // Custom override toggle
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (isCustom) {
                                SyncCoordinator.setFileRule(context, relativePath, null)
                            } else {
                                saveCustomRule(config.globalAsFileRule())
                            }
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.sync_file_use_custom),
                        color = palette.text.toComposeColor(),
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = isCustom,
                        onCheckedChange = { checked ->
                            if (checked) saveCustomRule(config.globalAsFileRule())
                            else SyncCoordinator.setFileRule(context, relativePath, null)
                        },
                    )
                }

                if (!isCustom) {
                    Text(
                        stringResource(R.string.sync_file_using_global),
                        color = palette.textDim.toComposeColor(),
                        fontSize = 12.sp,
                    )
                } else {
                    val directionOptions = listOf(
                        SyncDirection.BOTH to stringResource(R.string.sync_direction_both),
                        SyncDirection.UPLOAD to stringResource(R.string.sync_direction_up, providerName),
                        SyncDirection.DOWNLOAD to stringResource(R.string.sync_direction_down, providerName),
                        SyncDirection.OFF to stringResource(R.string.sync_direction_off),
                    )
                    FileSyncDropdownField(
                        label = stringResource(R.string.sync_direction),
                        options = directionOptions,
                        selected = effectiveRule.direction,
                        onSelect = { dir -> saveCustomRule(effectiveRule.copy(direction = dir)) },
                    )
                    FileSyncDropdownField(
                        label = stringResource(R.string.sync_frequency),
                        options = FILE_INTERVAL_OPTIONS.map { (min, res) -> min to context.getString(res) },
                        selected = effectiveRule.intervalMinutes,
                        onSelect = { min ->
                            val wasOff = effectiveRule.intervalMinutes == 0
                            saveCustomRule(effectiveRule.copy(intervalMinutes = min))
                            if (wasOff && min > 0 && !BatteryRestriction.lifted(context)) {
                                BatteryRestriction.requestLift(context)
                            }
                        },
                    )
                    HorizontalDivider(color = palette.border.toComposeColor())
                    FileSyncSwitchRow(
                        label = stringResource(R.string.sync_wifi_only),
                        checked = effectiveRule.wifiOnly,
                        onCheckedChange = { v -> saveCustomRule(effectiveRule.copy(wifiOnly = v)) },
                    )
                    FileSyncSwitchRow(
                        label = stringResource(R.string.sync_on_app_open),
                        checked = effectiveRule.syncOnAppOpen,
                        onCheckedChange = { v -> saveCustomRule(effectiveRule.copy(syncOnAppOpen = v)) },
                    )
                    FileSyncSwitchRow(
                        label = stringResource(R.string.sync_on_note_exit),
                        checked = effectiveRule.syncOnNoteExit,
                        onCheckedChange = { v -> saveCustomRule(effectiveRule.copy(syncOnNoteExit = v)) },
                    )
                    if (effectiveRule.syncOnNoteExit) {
                        FileSyncDropdownField(
                            label = stringResource(R.string.sync_close_delay),
                            options = FILE_CLOSE_DELAY_OPTIONS.map { (sec, res) -> sec to context.getString(res) },
                            selected = effectiveRule.noteExitDelaySeconds,
                            onSelect = { sec -> saveCustomRule(effectiveRule.copy(noteExitDelaySeconds = sec)) },
                        )
                    }
                    FileSyncSwitchRow(
                        label = stringResource(R.string.sync_on_app_close),
                        checked = effectiveRule.syncOnAppClose,
                        onCheckedChange = { v -> saveCustomRule(effectiveRule.copy(syncOnAppClose = v)) },
                    )
                }
            }

            HorizontalDivider(color = palette.border.toComposeColor())

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isCustom) {
                    TextButton(onClick = { SyncCoordinator.setFileRule(context, relativePath, null) }) {
                        Text(stringResource(R.string.sync_file_reset_global), fontSize = 13.sp)
                    }
                    Spacer(Modifier.weight(1f))
                }
                OutlinedButton(onClick = onDismiss) {
                    Text(stringResource(R.string.sync_done), fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun FileSyncSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = palette.text.toComposeColor(), fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun <T> FileSyncDropdownField(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val palette = LocalPalette.current
    var expanded by remember { mutableStateOf(false) }
    val selectedText = options.firstOrNull { it.first == selected }?.second.orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = palette.accent.toComposeColor(), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surface.toComposeColor())
                    .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(8.dp))
                    .clickable { expanded = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selectedText,
                    color = palette.text.toComposeColor(),
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Icon(SyncIcons.expandMore, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text,
                                color = if (value == selected) palette.accent.toComposeColor() else palette.text.toComposeColor(),
                                fontWeight = if (value == selected) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 13.sp,
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(value)
                        },
                    )
                }
            }
        }
    }
}
