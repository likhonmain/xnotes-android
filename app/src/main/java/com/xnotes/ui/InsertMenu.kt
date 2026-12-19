package com.xnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.AppleSquircleGradients
import com.xnotes.ui.theme.FrostedInnerRow
import com.xnotes.ui.theme.FrostedModalSheet
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.PastelBentoTile
import com.xnotes.ui.theme.PastelBentoTone
import com.xnotes.ui.theme.toComposeColor

/** One row of the Insert sheet's Image group; [more] marks a row that opens a further menu. */
class InsertRow(val icon: ImageVector, val label: String, val more: Boolean = false, val onPick: () -> Unit)

/**
 * The Insert button, redesigned as an interactive swipe-down Frosted Liquid Glass Sheet
 * with a 2x2 Frosted Pastel Bento grid (matching frosted-sheet-reference.png) for Photos / Camera /
 * Paste / Stickers plus Frosted Inner Rows for Audio Recording & Audio Files.
 */
@Composable
internal fun InsertButton(
    owner: AudioHost,
    imageRows: List<InsertRow>,
    onAudioFromFile: () -> Unit,
    onRecord: () -> Unit,
    popups: @Composable () -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    val recording = AudioRecording.session
    Box {
        ToolbarIcon(XnotesIcons.paperclip, stringResource(R.string.insert), active = expanded) { expanded = true }
        if (expanded) {
            val tones = listOf(PastelBentoTone.SKY, PastelBentoTone.INDIGO, PastelBentoTone.MINT, PastelBentoTone.CORAL)
            FrostedModalSheet(
                title = stringResource(R.string.insert),
                subtitle = "Swipe grabber down to dismiss · Add images, stickers, or audio to your note",
                onDismiss = { expanded = false },
                maxWidth = 460.dp,
            ) { dismissAnimated ->
                // 2x2 Frosted Pastel Bento grid for Image / Camera / Paste / Stickers
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    imageRows.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            pair.forEachIndexed { colIdx, row ->
                                val tone = tones[(rowIdx * 2 + colIdx) % tones.size]
                                PastelBentoTile(
                                    title = row.label,
                                    subtitle = if (row.more) "Browse library" else "Add to page",
                                    icon = row.icon,
                                    tone = tone,
                                    onClick = {
                                        expanded = false
                                        row.onPick()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    // Translucent inner frosted rows for Audio Recording & Audio File
                    val recSub = when {
                        recording == null -> "Capture voice notes while writing"
                        recording.owner === owner -> stringResource(R.string.recording_in_progress)
                        else -> stringResource(R.string.recording_other_pane)
                    }
                    FrostedInnerRow(
                        title = stringResource(R.string.record_audio),
                        subtitle = recSub,
                        icon = XnotesIcons.mic,
                        gradient = AppleSquircleGradients.Coral,
                        trailingText = if (recording == null) "Record" else null,
                        onClick = {
                            if (recording == null) {
                                expanded = false
                                onRecord()
                            } else {
                                dismissAnimated()
                            }
                        },
                    )
                    FrostedInnerRow(
                        title = stringResource(R.string.audio_from_file),
                        subtitle = "Attach an existing audio recording",
                        icon = XnotesIcons.music,
                        gradient = AppleSquircleGradients.Teal,
                        trailingText = "Add",
                        onClick = {
                            expanded = false
                            onAudioFromFile()
                        },
                    )
                }
            }
        }
        popups()
    }
    val playback = AudioPlayback.session
    when {
        recording != null && recording.owner === owner -> RecordingChip(recording)
        playback != null && playback.owner === owner -> PlaybackChip(playback)
    }
}

@Composable
internal fun InsertMenuRow(
    icon: ImageVector,
    label: String,
    more: Boolean = false,
    enabled: Boolean = true,
    color: androidx.compose.ui.graphics.Color? = null,
    supporting: String? = null,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            if (supporting == null) {
                Text(label, color = color ?: androidx.compose.ui.graphics.Color.Unspecified)
            } else {
                Column {
                    Text(label)
                    Text(supporting, fontSize = 12.sp, color = LocalPalette.current.textDim.toComposeColor())
                }
            }
        },
        leadingIcon = { Icon(icon, contentDescription = null, tint = color ?: androidx.compose.material3.LocalContentColor.current, modifier = Modifier.size(20.dp)) },
        trailingIcon = if (more) ({ Icon(XnotesIcons.next, contentDescription = null, modifier = Modifier.size(16.dp)) }) else null,
        enabled = enabled,
        onClick = onClick,
    )
}
