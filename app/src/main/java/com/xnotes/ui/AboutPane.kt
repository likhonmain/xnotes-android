package com.xnotes.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.platform.AppIcons
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.AppleInsetDivider
import com.xnotes.ui.theme.AppleInsetGroup
import com.xnotes.ui.theme.AppleInsetRow
import com.xnotes.ui.theme.AppleSectionHeader
import com.xnotes.ui.theme.AppleSquircleGradients
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.applePressClickable

/**
 * The About backstage pane for BrokenNote: app identity, launcher icon switcher,
 * build/version copy pill, and Apple Inset Grouped system overview.
 */
@Composable
fun AboutPane() {
    val tokens = LocalAppleTokens.current
    val ctx = LocalContext.current

    var icon by remember { mutableStateOf(AppIcons.current(ctx)) }
    var picking by remember { mutableStateOf(false) }
    val openPicker = remember { { picking = true } }
    val version = remember {
        runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
            "${pi.versionName} ($code)"
        }.getOrDefault("1.0.0")
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 18.dp, bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .shadow(14.dp, RoundedCornerShape(22.dp), ambientColor = Color(0x22000000), spotColor = Color(0x2C000000))
                    .clip(RoundedCornerShape(22.dp))
                    .applePressClickable(haptic = true, onClick = openPicker),
            ) {
                AppIconImage(icon, 88.dp, stringResource(R.string.app_name), Modifier.holdForIconPicker(openPicker))
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.app_name),
                color = tokens.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                letterSpacing = (-0.6).sp,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = stringResource(R.string.app_tagline),
                color = tokens.textSecondary,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            if (version.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Tooltip(stringResource(R.string.copy_version)) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.cardBg)
                            .border(0.8.dp, tokens.separator, CircleShape)
                            .applePressClickable(haptic = true) { copyVersion(ctx, version) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.version_n, version),
                            color = tokens.textSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Icon(
                            imageVector = XnotesIcons.copy,
                            contentDescription = stringResource(R.string.copy_version),
                            tint = tokens.accentText,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(26.dp))

            Column(Modifier.fillMaxWidth()) {
                AppleSectionHeader("Personalization")
                AppleInsetGroup {
                    AppleInsetRow(
                        title = stringResource(R.string.app_icon),
                        subtitle = stringResource(icon.label),
                        leadingIcon = XnotesIcons.palette,
                        iconGradient = AppleSquircleGradients.Blue,
                        onClick = openPicker,
                        trailing = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.change),
                                    color = tokens.accentText,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Icon(
                                    imageVector = XnotesIcons.next,
                                    contentDescription = null,
                                    tint = tokens.textMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        },
                    )
                }

                Spacer(Modifier.height(8.dp))
                AppleSectionHeader("Application")
                AppleInsetGroup {
                    AppleInsetRow(
                        title = "Package ID",
                        subtitle = ctx.packageName,
                        leadingIcon = XnotesIcons.info,
                        iconGradient = AppleSquircleGradients.Indigo,
                        onClick = { copyVersion(ctx, "$version · ${ctx.packageName}") },
                    )
                    AppleInsetDivider()
                    AppleInsetRow(
                        title = "Interface",
                        subtitle = "Liquid Glass Studio · Light & OLED Dark",
                        leadingIcon = XnotesIcons.sliders,
                        iconGradient = AppleSquircleGradients.Teal,
                    )
                    AppleInsetDivider()
                    AppleInsetRow(
                        title = "Workspace Engine",
                        subtitle = "Low-Latency Stylus Ink · Markdown + LaTeX · Local-First Storage",
                        leadingIcon = XnotesIcons.edit,
                        iconGradient = AppleSquircleGradients.Green,
                    )
                    AppleInsetDivider()
                    AppleInsetRow(
                        title = "Device",
                        subtitle = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}",
                        leadingIcon = XnotesIcons.database,
                        iconGradient = AppleSquircleGradients.Slate,
                    )
                }
            }
        }
    }

    if (picking) {
        IconPicker(
            current = icon,
            onPick = { AppIcons.apply(ctx, it); icon = it },
            onDismiss = { picking = false },
        )
    }
}

private fun copyVersion(ctx: Context, version: String) {
    runCatching {
        val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText("BrokenNote version", "BrokenNote $version"))
        Toast.makeText(ctx, ctx.getString(R.string.version_copied), Toast.LENGTH_SHORT).show()
    }
}
