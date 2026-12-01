package com.xnotes.custom.sync.gdrive

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.xnotes.R
import com.xnotes.custom.sync.ui.SyncIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.launch

/**
 * Play Services Google Drive sign-in flow (`drive.file` scope) with clear scope disclosure and
 * actionable Google Cloud Console guidance if OAuth fails with `DEVELOPER_ERROR` (status 10).
 */
@Composable
fun GoogleDriveSignIn(
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val warningColor = if (palette.isDark) Color(0xFFFFB74D) else Color(0xFFB45309)

    var busy by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<GoogleDriveService.AuthError?>(null) }
    var showNotice by remember { mutableStateOf(false) }

    fun finish(result: Result<AuthorizationResult>) {
        scope.launch {
            val done = result.fold(
                { GoogleDriveService.finishSignIn(context, it) },
                { Result.failure(it) },
            )
            busy = false
            done.fold(
                { onSignedIn() },
                { e -> authError = GoogleDriveService.friendlyAuthError(e, context.packageName) },
            )
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        val parsed = runCatching {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(activityResult.data)
        }
        finish(parsed)
    }

    fun startAuthorization() {
        authError = null
        busy = true
        runCatching {
            Identity.getAuthorizationClient(context).authorize(GoogleDriveService.request())
                .addOnSuccessListener { r ->
                    val pending = r.pendingIntent
                    if (r.hasResolution() && pending != null) {
                        consentLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    } else {
                        finish(Result.success(r))
                    }
                }
                .addOnFailureListener { e -> finish(Result.failure(e)) }
        }.onFailure { e -> finish(Result.failure(e)) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.sync_gdrive_hint),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
        )

        authError?.let { err ->
            if (err.isOAuthConfigError) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(warningColor.copy(alpha = 0.10f))
                        .border(1.dp, warningColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(SyncIcons.warning, null, tint = warningColor, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.sync_gdrive_oauth_help_title),
                            color = warningColor,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                    }
                    Text(
                        stringResource(R.string.sync_gdrive_oauth_help_body, context.packageName),
                        color = palette.text.toComposeColor(),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
            } else {
                Text(
                    err.message,
                    color = palette.danger.toComposeColor(),
                    fontSize = 12.sp,
                )
            }
        }

        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = palette.accent.toComposeColor(),
                trackColor = palette.border.toComposeColor(),
            )
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onBack, enabled = !busy) {
                Text(stringResource(R.string.sync_back), fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { showNotice = true }, enabled = !busy) {
                Text(stringResource(R.string.sync_sign_in), fontSize = 13.sp)
            }
        }
    }

    if (showNotice) {
        AlertDialog(
            onDismissRequest = { showNotice = false },
            title = {
                Text(
                    stringResource(R.string.sync_gdrive_notice_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    stringResource(R.string.sync_gdrive_notice_body),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 13.sp,
                )
            },
            dismissButton = {
                TextButton(onClick = { showNotice = false }) {
                    Text(stringResource(R.string.sync_cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNotice = false
                        startAuthorization()
                    },
                ) {
                    Text(stringResource(R.string.sync_continue))
                }
            },
        )
    }
}
