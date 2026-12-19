package com.xnotes.custom.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.theme.AppleProminentButton
import com.xnotes.ui.theme.AppleTintedButton
import com.xnotes.ui.theme.FrostedModalSheet
import com.xnotes.ui.theme.LocalAppleTokens

/**
 * Obsidian-style Raw Markdown Source editor hosted inside BrokenNote's swipe-down FrostedModalSheet.
 * Allows inspecting, copying, exporting, or bulk-editing raw Markdown + LaTeX cleanly.
 */
@Composable
fun MarkdownSourceDialog(
    initialMarkdown: String,
    onCopy: (String) -> Unit,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit,
    onExport: ((String) -> Unit)? = null,
) {
    val tokens = LocalAppleTokens.current
    var text by remember(initialMarkdown) { mutableStateOf(initialMarkdown) }
    val fieldShape = RoundedCornerShape(16.dp)

    FrostedModalSheet(
        title = stringResource(R.string.markdown_source_title),
        subtitle = "Edit or paste Markdown & LaTeX · Swipe grabber down to close",
        onDismiss = onDismiss,
        maxWidth = 680.dp,
        scrollable = false,
        headerAction = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onExport != null) {
                    AppleTintedButton(
                        text = stringResource(R.string.export_markdown),
                        onClick = { onExport(text) },
                    )
                }
                AppleTintedButton(
                    text = stringResource(R.string.copy_markdown),
                    onClick = { onCopy(text) },
                )
            }
        },
    ) { dismissAnimated ->
        val scroll = rememberScrollState()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 440.dp)
                .clip(fieldShape)
                .background(tokens.glassInnerTile)
                .border(1.dp, tokens.glassInnerRim, fieldShape)
                .verticalScroll(scroll)
                .padding(14.dp),
        ) {
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(
                    color = tokens.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                ),
                cursorBrush = SolidColor(tokens.accent),
                decorationBox = { inner ->
                    if (text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.markdown_source_hint),
                            color = tokens.textSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.5.sp,
                        )
                    }
                    inner()
                },
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            AppleTintedButton(
                text = stringResource(R.string.cancel),
                onClick = { dismissAnimated() },
            )
            AppleProminentButton(
                text = stringResource(R.string.apply_markdown),
                onClick = { onApply(text) },
            )
        }
    }
}
