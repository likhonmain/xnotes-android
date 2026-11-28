package com.xnotes.custom.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * Obsidian-style Raw Markdown Source editor dialog for the active note's text flow.
 * Allows inspecting, copying, or bulk-editing raw Markdown + LaTeX and re-rendering
 * directly back into the note (preserving the active bottom-bar font color and font face).
 */
@Composable
fun MarkdownSourceDialog(
    initialMarkdown: String,
    onCopy: (String) -> Unit,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit,
    onExport: ((String) -> Unit)? = null,
) {
    val palette = LocalPalette.current
    var text by remember(initialMarkdown) { mutableStateOf(initialMarkdown) }
    val shape = RoundedCornerShape(16.dp)
    val fieldShape = RoundedCornerShape(10.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(min = 320.dp, max = 680.dp)
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.78f)
                .clip(shape)
                .background(palette.panel.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), shape)
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.markdown_source_title),
                    color = palette.text.toComposeColor(),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onExport != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.bg.toComposeColor())
                                .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(8.dp))
                                .clickable { onExport(text) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.export_markdown),
                                color = palette.text.toComposeColor(),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.bg.toComposeColor())
                            .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(8.dp))
                            .clickable { onCopy(text) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.copy_markdown),
                            color = palette.text.toComposeColor(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            val scroll = rememberScrollState()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(fieldShape)
                    .background(palette.bg.toComposeColor())
                    .border(1.dp, palette.border.toComposeColor(), fieldShape)
                    .verticalScroll(scroll)
                    .padding(12.dp),
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(
                        color = palette.text.toComposeColor(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    ),
                    cursorBrush = SolidColor(palette.accent.toComposeColor()),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text(
                                text = stringResource(R.string.markdown_source_hint),
                                color = palette.textDim.toComposeColor(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                            )
                        }
                        inner()
                    },
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                Box(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = palette.textDim.toComposeColor(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .background(palette.accent.toComposeColor())
                        .clickable { onApply(text) }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    val onAccent = if (palette.accent.luminance() > 0.55) {
                        androidx.compose.ui.graphics.Color.Black
                    } else {
                        androidx.compose.ui.graphics.Color.White
                    }
                    Text(
                        text = stringResource(R.string.apply_markdown),
                        color = onAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
