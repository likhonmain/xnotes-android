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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.custom.sync.CloudServices
import com.xnotes.custom.sync.SyncConfigStore
import com.xnotes.custom.sync.SyncConflict
import com.xnotes.custom.sync.SyncCoordinator
import com.xnotes.custom.sync.SyncDirection
import com.xnotes.custom.sync.SyncManager
import com.xnotes.custom.sync.SyncTimeFormat
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * Compact Cloud Sync status & 1-tap Sync Now row for `Backstage` expanded sidebar,
 * complete with an inline conflict alert badge and modal conflict/log dialogs.
 */
@Composable
fun SyncStatusRow(
    selected: Boolean = false,
    onOpenSyncSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val warningColor = if (palette.isDark) Color(0xFFFFB74D) else Color(0xFFB45309)

    val config by remember(context) { SyncConfigStore.observe(context) }.collectAsState()
    val status by SyncManager.status.collectAsState()

    LaunchedEffect(config.serviceId) {
        SyncManager.primeStatus(context)
    }

    val service = CloudServices.byId(config.serviceId)
    val configured = remember(config, status.lastSyncMs) { SyncManager.isConfigured(context) }

    var showConflicts by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .then(if (selected) Modifier.background(palette.selectionBackground.toComposeColor()) else Modifier)
                .clickable { onOpenSyncSettings() }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (status.running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = (if (selected) palette.selectionForeground else palette.accent).toComposeColor(),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = when {
                        !configured -> SyncIcons.cloudOff
                        status.lastError != null -> SyncIcons.warning
                        else -> SyncIcons.cloudDone
                    },
                    contentDescription = null,
                    tint = when {
                        selected -> palette.selectionForeground.toComposeColor()
                        !configured -> palette.textDim.toComposeColor()
                        status.lastError != null -> palette.danger.toComposeColor()
                        else -> palette.accent.toComposeColor()
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (configured && service != null) service.displayName else stringResource(R.string.sync_section_title),
                    color = (if (selected) palette.selectionForeground else palette.text).toComposeColor(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val lastError = status.lastError
                val subtitle = when {
                    !configured -> stringResource(R.string.sync_start_setup)
                    status.running && status.total > 0 -> stringResource(R.string.sync_syncing_progress, status.done, status.total)
                    status.running -> stringResource(R.string.sync_listing_files)
                    !lastError.isNullOrEmpty() -> lastError
                    status.lastSyncMs > 0L -> stringResource(
                        R.string.sync_last_synced,
                        SyncTimeFormat.formatShortTime12h(status.lastSyncMs),
                    )
                    else -> stringResource(R.string.sync_never_synced)
                }
                Text(
                    text = subtitle,
                    color = if (!lastError.isNullOrEmpty() && !status.running) palette.danger.toComposeColor() else palette.textDim.toComposeColor(),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val anySyncEnabled = config.direction != SyncDirection.OFF ||
                config.fileRules.values.any { it.direction != SyncDirection.OFF }
            if (configured && anySyncEnabled) {
                IconButton(
                    onClick = { SyncCoordinator.triggerSyncNow(context, "sidebar") },
                    enabled = !status.running,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        SyncIcons.sync,
                        contentDescription = stringResource(R.string.sync_now),
                        tint = if (status.running) palette.disabled.toComposeColor() else palette.text.toComposeColor(),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (status.conflicts.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(warningColor.copy(alpha = 0.14f))
                    .border(1.dp, warningColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .clickable { showConflicts = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(SyncIcons.warning, null, tint = warningColor, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.sync_conflicts_badge, status.conflicts.size),
                    color = warningColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showConflicts && status.conflicts.isNotEmpty()) {
        SyncConflictDialog(
            conflicts = status.conflicts,
            onDismiss = {
                showConflicts = false
                SyncCoordinator.clearConflicts(context)
            },
            onViewLog = {
                showConflicts = false
                SyncCoordinator.clearConflicts(context)
                showLog = true
            },
        )
    }

    if (showLog) {
        SyncLogDialog(onDismiss = { showLog = false })
    }
}

/** Compact icon control for `BackstageRail` (collapsed sidebar). */
@Composable
fun SyncRailButton(
    selected: Boolean = false,
    onOpenSyncSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val warningColor = if (palette.isDark) Color(0xFFFFB74D) else Color(0xFFB45309)

    val config by remember(context) { SyncConfigStore.observe(context) }.collectAsState()
    val status by SyncManager.status.collectAsState()
    val configured = remember(config, status.lastSyncMs) { SyncManager.isConfigured(context) }

    var showConflicts by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }

    Box(modifier = modifier.size(width = 56.dp, height = 40.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(width = 56.dp, height = 32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) palette.selectionBackground.toComposeColor() else Color.Transparent)
                .clickable {
                    if (status.conflicts.isNotEmpty() && selected) showConflicts = true
                    else onOpenSyncSettings()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (status.running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = (if (selected) palette.selectionForeground else palette.accent).toComposeColor(),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = if (configured) SyncIcons.cloudSync else SyncIcons.cloudOff,
                    contentDescription = stringResource(R.string.sync_section_title),
                    tint = when {
                        selected -> palette.selectionForeground.toComposeColor()
                        status.lastError != null -> palette.danger.toComposeColor()
                        configured -> palette.accent.toComposeColor()
                        else -> palette.textDim.toComposeColor()
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (status.conflicts.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 8.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(warningColor),
            )
        }
    }

    if (showConflicts && status.conflicts.isNotEmpty()) {
        SyncConflictDialog(
            conflicts = status.conflicts,
            onDismiss = {
                showConflicts = false
                SyncCoordinator.clearConflicts(context)
            },
            onViewLog = {
                showConflicts = false
                SyncCoordinator.clearConflicts(context)
                showLog = true
            },
        )
    }

    if (showLog) {
        SyncLogDialog(onDismiss = { showLog = false })
    }
}

/** Modal dialog listing sync conflicts from recent runs with a shortcut to the full Sync Log. */
@Composable
fun SyncConflictDialog(
    conflicts: List<String>,
    onDismiss: () -> Unit,
    onViewLog: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    SyncIcons.warning,
                    contentDescription = null,
                    tint = if (palette.isDark) Color(0xFFFFB74D) else Color(0xFFB45309),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sync_conflict_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                conflicts.take(6).forEach { line ->
                    Text("• $line", color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                }
                if (conflicts.size > 6) {
                    Text(
                        stringResource(R.string.sync_conflicts_more, conflicts.size - 6),
                        color = palette.textDim.toComposeColor(),
                        fontSize = 12.sp,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sync_close))
            }
        },
        confirmButton = {
            if (onViewLog != null) {
                Button(onClick = onViewLog) {
                    Text(stringResource(R.string.sync_see_log))
                }
            } else {
                Button(onClick = onDismiss) {
                    Text(stringResource(R.string.sync_done))
                }
            }
        },
    )
}

/** Explains why a specific conflict-copy file was preserved on disk. */
@Composable
fun SyncConflictCopyDialog(
    copyName: String,
    record: SyncConflict.Record?,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.sync_conflict_copy_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    SyncConflict.explain(copyName, record),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 13.sp,
                )
                record?.let { r ->
                    val at = SyncTimeFormat.formatDateTime12h(r.at)
                    Text(
                        stringResource(R.string.sync_found_by, r.device, at),
                        color = palette.textDim.toComposeColor(),
                        fontSize = 12.sp,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.sync_close))
            }
        },
    )
}
