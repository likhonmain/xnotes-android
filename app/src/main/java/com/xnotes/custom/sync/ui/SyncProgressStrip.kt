package com.xnotes.custom.sync.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.custom.sync.SyncManager
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * Slim animated progress strip for `EditorActivity` during an active cloud sync.
 * Occupies 0 px when idle so canvas and toolbars keep full screen height.
 */
@Composable
fun SyncProgressStrip(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val status by SyncManager.status.collectAsState()

    AnimatedVisibility(
        visible = status.running,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.panel.toComposeColor()),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
            ) {
                Icon(
                    SyncIcons.cloudSync,
                    contentDescription = null,
                    tint = palette.accent.toComposeColor(),
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                val label = if (status.total > 0) {
                    stringResource(R.string.sync_syncing_progress, status.done, status.total)
                } else {
                    stringResource(R.string.sync_listing_files)
                }
                Text(
                    text = label,
                    color = palette.textDim.toComposeColor(),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (status.total > 0) {
                LinearProgressIndicator(
                    progress = { (status.done.toFloat() / status.total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = palette.accent.toComposeColor(),
                    trackColor = palette.border.toComposeColor(),
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = palette.accent.toComposeColor(),
                    trackColor = palette.border.toComposeColor(),
                )
            }
        }
    }
}
