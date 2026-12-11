package com.xnotes.custom.sync.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.xnotes.R
import com.xnotes.custom.multiwindow.WindowRegistry
import com.xnotes.custom.sync.CloudFolder
import com.xnotes.custom.sync.CloudService
import com.xnotes.custom.sync.CloudServices
import com.xnotes.custom.sync.CloudSettingsSync
import com.xnotes.custom.sync.CloudStorage
import com.xnotes.custom.sync.SyncConfig
import com.xnotes.custom.sync.SyncConfigStore
import com.xnotes.custom.sync.SyncCoordinator
import com.xnotes.custom.sync.SyncDeviceRegistry
import com.xnotes.custom.sync.SyncDirection
import com.xnotes.custom.sync.SyncEngine
import com.xnotes.custom.sync.SyncLog
import com.xnotes.custom.sync.SyncManager
import com.xnotes.custom.sync.SyncTimeFormat
import com.xnotes.ui.Editor
import com.xnotes.custom.sync.dropbox.DropboxApi
import com.xnotes.custom.sync.dropbox.DropboxService
import com.xnotes.custom.sync.gdrive.GoogleDriveService
import com.xnotes.custom.sync.gdrive.GoogleDriveSignIn
import com.xnotes.custom.sync.nextcloud.NextcloudService
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val SYNC_INTERVAL_OPTIONS = listOf(
    15 to R.string.sync_interval_15m,
    30 to R.string.sync_interval_30m,
    60 to R.string.sync_interval_1h,
    360 to R.string.sync_interval_6h,
    1440 to R.string.sync_interval_daily,
    0 to R.string.sync_interval_manual,
)

private val SYNC_CLOSE_DELAY_OPTIONS = listOf(
    0 to R.string.sync_close_delay_immediate,
    10 to R.string.sync_close_delay_10s,
    30 to R.string.sync_close_delay_30s,
    60 to R.string.sync_close_delay_1m,
    300 to R.string.sync_close_delay_5m,
)

private enum class SetupStep { PROVIDER, SIGN_IN, FOLDER, OPTIONS }

/**
 * Self-contained Cloud Sync section for `PreferencesPane`.
 * Manages provider selection, sign-in wizard, remote folder selection, sync schedule/options,
 * live status, manual Sync Now, Sign Out, and the Sync Log viewer dialog.
 */
@Composable
fun SyncPreferencesSection(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val warningColor = if (palette.isDark) Color(0xFFFFB74D) else Color(0xFFB45309)

    val configFlow = remember(context) { SyncConfigStore.observe(context) }
    val config by configFlow.collectAsState()
    val status by SyncManager.status.collectAsState()

    LaunchedEffect(config.serviceId) {
        SyncManager.primeStatus(context)
    }

    val service = CloudServices.byId(config.serviceId)
    var accountRevision by remember { mutableIntStateOf(0) }
    val account = remember(service, accountRevision) { service?.account(context) }
    val folder = service?.let { config.folderFor(it.id) }
    val isConfigured = service != null && account != null && !folder?.id.isNullOrEmpty()

    var setupOpen by rememberSaveable { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}

    fun updateConfig(transform: (SyncConfig) -> SyncConfig) {
        SyncConfigStore.update(context, transform)
        SyncManager.reschedule(context)
    }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun performSignOut() {
        service?.let { SyncManager.signOut(context, it) }
        accountRevision++
        setupOpen = false
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (isConfigured) SyncIcons.cloudDone else SyncIcons.cloud,
                contentDescription = null,
                tint = if (isConfigured) palette.accent.toComposeColor() else palette.textDim.toComposeColor(),
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isConfigured && !setupOpen) {
                    "${stringResource(R.string.sync_section_title)} · ${service!!.displayName}"
                } else {
                    stringResource(R.string.sync_section_title)
                },
                color = palette.text.toComposeColor(),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f),
            )
            when {
                setupOpen -> TextButton(onClick = { setupOpen = false }) {
                    Text(stringResource(R.string.sync_close), fontSize = 13.sp)
                }
                isConfigured -> TextButton(onClick = { confirmSignOut = true }) {
                    Text(
                        stringResource(R.string.sync_sign_out),
                        color = palette.danger.toComposeColor(),
                        fontSize = 13.sp,
                    )
                }
            }
        }

        Text(
            stringResource(R.string.sync_intro),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
        )

        when {
            setupOpen -> SyncSetupWizard(
                config = config,
                account = account,
                onUpdateConfig = ::updateConfig,
                onSignedIn = {
                    accountRevision++
                    requestNotificationsIfNeeded()
                },
                onFinished = { setupOpen = false },
            )
            isConfigured -> SignedInSyncPanel(
                service = service!!,
                account = account!!,
                folder = folder!!,
                config = config,
                status = status,
                warningColor = warningColor,
                onUpdateConfig = ::updateConfig,
                onOpenLog = { showLogDialog = true },
                onRequestNotifications = ::requestNotificationsIfNeeded,
            )
            else -> {
                Text(
                    stringResource(R.string.sync_safety_notice),
                    color = warningColor,
                    fontSize = 12.sp,
                )
                Text(
                    stringResource(
                        R.string.sync_supported_services,
                        CloudServices.all.joinToString(" · ") { it.displayName },
                    ),
                    color = palette.text.toComposeColor(),
                    fontSize = 13.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (service == null) {
                        Button(onClick = { setupOpen = true }) {
                            Text(stringResource(R.string.sync_start_setup), fontSize = 13.sp)
                        }
                    } else {
                        Button(onClick = { setupOpen = true }) {
                            Text(stringResource(R.string.sync_continue_setup), fontSize = 13.sp)
                        }
                        OutlinedButton(onClick = ::performSignOut) {
                            Text(stringResource(R.string.sync_start_over), fontSize = 13.sp)
                        }
                    }
                    if (SyncLog.lastModified(context) > 0L) {
                        OutlinedButton(onClick = { showLogDialog = true }) {
                            Text(stringResource(R.string.sync_log), fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }

    if (confirmSignOut && service != null) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = {
                Text(
                    stringResource(R.string.sync_sign_out_title, service.displayName),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    stringResource(R.string.sync_sign_out_body),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 13.sp,
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) {
                    Text(stringResource(R.string.sync_cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmSignOut = false
                        performSignOut()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger.toComposeColor()),
                ) {
                    Text(stringResource(R.string.sync_sign_out))
                }
            },
        )
    }

    if (showLogDialog) {
        SyncLogDialog(onDismiss = { showLogDialog = false })
    }
}

private fun initialSetupStep(service: CloudService?, account: String?, config: SyncConfig): SetupStep = when {
    service == null -> SetupStep.PROVIDER
    account == null -> SetupStep.SIGN_IN
    config.folderFor(service.id)?.id.isNullOrEmpty() -> SetupStep.FOLDER
    else -> SetupStep.OPTIONS
}

@Composable
private fun SyncSetupWizard(
    config: SyncConfig,
    account: String?,
    onUpdateConfig: ((SyncConfig) -> SyncConfig) -> Unit,
    onSignedIn: () -> Unit,
    onFinished: () -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val rootLabel = stringResource(R.string.sync_drive_root)
    val service = CloudServices.byId(config.serviceId)

    var step by rememberSaveable { mutableStateOf(initialSetupStep(service, account, config)) }
    var folderStack by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    val activeStep = if (service == null) SetupStep.PROVIDER else step

    LaunchedEffect(service?.id, activeStep) {
        if (service != null && activeStep == SetupStep.FOLDER && folderStack.isEmpty()) {
            folderStack = listOf(service.rootFolderId(context) to rootLabel)
        }
    }

    SyncCard {
        Text(
            text = when (activeStep) {
                SetupStep.PROVIDER -> stringResource(R.string.sync_choose_provider)
                SetupStep.SIGN_IN -> service!!.displayName
                SetupStep.FOLDER -> stringResource(R.string.sync_choose_folder, service!!.displayName)
                SetupStep.OPTIONS -> "${service!!.displayName} · Options"
            },
            color = palette.text.toComposeColor(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
        )

        when (activeStep) {
            SetupStep.PROVIDER -> {
                CloudServices.all.forEach { provider ->
                    val descRes = when (provider) {
                        GoogleDriveService -> R.string.sync_provider_gdrive_desc
                        NextcloudService -> R.string.sync_provider_nextcloud_desc
                        DropboxService -> R.string.sync_provider_dropbox_desc
                        else -> R.string.sync_intro
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.surface.toComposeColor())
                            .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(10.dp))
                            .clickable {
                                onUpdateConfig { it.copy(serviceId = provider.id) }
                                folderStack = emptyList()
                                step = initialSetupStep(provider, provider.account(context), config.copy(serviceId = provider.id))
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            SyncIcons.cloud,
                            contentDescription = null,
                            tint = palette.accent.toComposeColor(),
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                provider.displayName,
                                color = palette.text.toComposeColor(),
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                            )
                            Text(
                                stringResource(descRes),
                                color = palette.textDim.toComposeColor(),
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }

            SetupStep.SIGN_IN -> {
                val svc = service!!
                when (svc) {
                    GoogleDriveService -> GoogleDriveSignIn(
                        onBack = { step = SetupStep.PROVIDER },
                        onSignedIn = {
                            onSignedIn()
                            folderStack = listOf(svc.rootFolderId(context) to rootLabel)
                            step = initialSetupStep(svc, svc.account(context), config)
                        },
                    )
                    NextcloudService -> NextcloudSignInForm(
                        onBack = { step = SetupStep.PROVIDER },
                        onSignedIn = {
                            onSignedIn()
                            folderStack = listOf(svc.rootFolderId(context) to rootLabel)
                            step = initialSetupStep(svc, svc.account(context), config)
                        },
                    )
                    DropboxService -> DropboxSignInForm(
                        onBack = { step = SetupStep.PROVIDER },
                        onSignedIn = {
                            onSignedIn()
                            folderStack = listOf(svc.rootFolderId(context) to rootLabel)
                            step = initialSetupStep(svc, svc.account(context), config)
                        },
                    )
                    else -> Unit
                }
            }

            SetupStep.FOLDER -> {
                val svc = service!!
                val stack = folderStack.ifEmpty { listOf(svc.rootFolderId(context) to rootLabel) }
                RemoteFolderBrowserContent(
                    service = svc,
                    stack = stack,
                    onStackChanged = { folderStack = it },
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = { step = SetupStep.PROVIDER }) {
                        Text(stringResource(R.string.sync_back), fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val selectedId = stack.last().first
                            val selectedName = formatFolderPath(stack, rootLabel)
                            onUpdateConfig {
                                it.copy(folders = it.folders + (svc.id to CloudFolder(selectedId, selectedName)))
                            }
                            step = SetupStep.OPTIONS
                        },
                    ) {
                        Text(stringResource(R.string.sync_use_this_folder), fontSize = 13.sp)
                    }
                }
            }

            SetupStep.OPTIONS -> {
                SyncOptionsControls(
                    service = service!!,
                    config = config,
                    onUpdateConfig = onUpdateConfig,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = { step = SetupStep.FOLDER }) {
                        Text(stringResource(R.string.sync_back), fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (config.intervalMinutes > 0 && !BatteryRestriction.lifted(context)) {
                                BatteryRestriction.requestLift(context)
                            }
                            onFinished()
                        },
                    ) {
                        Text(stringResource(R.string.sync_done), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NextcloudSignInForm(
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var server by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var genericWebDav by rememberSaveable { mutableStateOf(false) }
    var httpsOnly by rememberSaveable { mutableStateOf(true) }
    var confirmHttp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text(stringResource(R.string.sync_server_address)) },
            placeholder = {
                Text(
                    stringResource(
                        if (genericWebDav) R.string.sync_server_placeholder_webdav else R.string.sync_server_placeholder_nextcloud,
                    ),
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text(stringResource(R.string.sync_user_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.sync_app_password)) },
            singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) SyncIcons.hidePassword else SyncIcons.showPassword,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.sync_nextcloud_hint),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
        )

        SyncCheckboxRow(
            label = stringResource(R.string.sync_generic_webdav),
            subtitle = stringResource(R.string.sync_generic_webdav_hint),
            checked = genericWebDav,
            onCheckedChange = { genericWebDav = it },
        )

        SyncSwitchRow(
            label = stringResource(R.string.sync_https_only),
            checked = httpsOnly,
            onCheckedChange = { checked ->
                if (checked) httpsOnly = true else confirmHttp = true
            },
        )

        error?.let { Text(it, color = palette.danger.toComposeColor(), fontSize = 12.sp) }
        if (busy) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(),
                color = palette.accent.toComposeColor(),
                trackColor = palette.border.toComposeColor(),
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OutlinedButton(onClick = onBack, enabled = !busy) {
                Text(stringResource(R.string.sync_back), fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = !busy && server.isNotBlank() && user.isNotBlank() && password.isNotBlank(),
                onClick = {
                    error = null
                    busy = true
                    scope.launch {
                        val res = NextcloudService.signIn(context, server, user, password, httpsOnly, genericWebDav)
                        busy = false
                        res.fold(
                            { onSignedIn() },
                            { e -> error = e.message ?: context.getString(R.string.sync_sign_in_failed) },
                        )
                    }
                },
            ) {
                Text(stringResource(R.string.sync_sign_in), fontSize = 13.sp)
            }
        }
    }

    if (confirmHttp) {
        AlertDialog(
            onDismissRequest = { confirmHttp = false },
            title = { Text(stringResource(R.string.sync_https_off_title), fontWeight = FontWeight.SemiBold) },
            text = { Text(stringResource(R.string.sync_https_off_body), fontSize = 13.sp) },
            dismissButton = {
                TextButton(onClick = { httpsOnly = false; confirmHttp = false }) {
                    Text(stringResource(R.string.sync_allow_http), color = palette.danger.toComposeColor())
                }
            },
            confirmButton = {
                Button(onClick = { confirmHttp = false }) {
                    Text(stringResource(R.string.sync_keep_https))
                }
            },
        )
    }
}

@Composable
private fun DropboxSignInForm(
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val verifier = rememberSaveable { DropboxApi.newVerifier() }
    var code by rememberSaveable { mutableStateOf("") }
    var useCustomKey by rememberSaveable { mutableStateOf(false) }
    var customKey by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.sync_dropbox_hint),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
        )

        SyncCheckboxRow(
            label = stringResource(R.string.sync_dropbox_custom_key_toggle),
            subtitle = stringResource(R.string.sync_dropbox_custom_key_hint),
            checked = useCustomKey,
            onCheckedChange = { useCustomKey = it },
        )
        if (useCustomKey) {
            OutlinedTextField(
                value = customKey,
                onValueChange = { customKey = it },
                label = { Text(stringResource(R.string.sync_dropbox_custom_key_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        OutlinedButton(
            onClick = {
                val key = if (useCustomKey) customKey else DropboxApi.DEFAULT_APP_KEY
                val url = DropboxApi.authorizeUrl(verifier, key)
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { e -> error = e.message }
            },
        ) {
            Icon(SyncIcons.openExternal, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.sync_dropbox_open), fontSize = 13.sp)
        }

        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text(stringResource(R.string.sync_dropbox_code)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let { Text(it, color = palette.danger.toComposeColor(), fontSize = 12.sp) }
        if (busy) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(),
                color = palette.accent.toComposeColor(),
                trackColor = palette.border.toComposeColor(),
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OutlinedButton(onClick = onBack, enabled = !busy) {
                Text(stringResource(R.string.sync_back), fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = !busy && code.isNotBlank(),
                onClick = {
                    error = null
                    busy = true
                    val key = if (useCustomKey) customKey else ""
                    scope.launch {
                        val res = DropboxService.signIn(context, code, verifier, key)
                        busy = false
                        res.fold(
                            { onSignedIn() },
                            { e -> error = e.message ?: context.getString(R.string.sync_sign_in_failed) },
                        )
                    }
                },
            ) {
                Text(stringResource(R.string.sync_sign_in), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SignedInSyncPanel(
    service: CloudService,
    account: String,
    folder: CloudFolder,
    config: SyncConfig,
    status: SyncManager.Status,
    warningColor: Color,
    onUpdateConfig: ((SyncConfig) -> SyncConfig) -> Unit,
    onOpenLog: () -> Unit,
    onRequestNotifications: () -> Unit = {},
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showFolderDialog by remember { mutableStateOf(false) }

    Text(
        stringResource(R.string.sync_signed_in_as, account),
        color = palette.text.toComposeColor(),
        fontSize = 13.sp,
    )

    // Live status + actions card
    SyncCard {
        val summaryLine = buildString {
            if (status.lastSyncMs > 0L) {
                val formatted = SyncTimeFormat.formatDateTime12h(status.lastSyncMs)
                append(context.getString(R.string.sync_last_synced, formatted))
            }
            if (status.message.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append(status.message)
            }
        }
        Text(
            summaryLine.ifEmpty { stringResource(R.string.sync_never_synced) },
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
        )

        if (status.running) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (status.total > 0) {
                    LinearProgressIndicator(
                        progress = { (status.done.toFloat() / status.total.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f),
                        color = palette.accent.toComposeColor(),
                        trackColor = palette.border.toComposeColor(),
                    )
                    Text("${status.done}/${status.total}", color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.weight(1f),
                        color = palette.accent.toComposeColor(),
                        trackColor = palette.border.toComposeColor(),
                    )
                    Text(stringResource(R.string.sync_listing_files), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                }
            }
        }

        val lastError = status.lastError
        if (!status.running && !lastError.isNullOrEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.danger.toComposeColor().copy(alpha = 0.10f))
                    .border(1.dp, palette.danger.toComposeColor().copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(SyncIcons.error, null, tint = palette.danger.toComposeColor(), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    lastError,
                    color = palette.danger.toComposeColor(),
                    fontSize = 12.sp,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val anySyncEnabled = config.direction != SyncDirection.OFF ||
                config.fileRules.values.any { it.direction != SyncDirection.OFF }
            Button(
                enabled = !status.running && anySyncEnabled,
                onClick = {
                    onRequestNotifications()
                    scope.launch { SyncManager.syncNow(context, "manual") }
                },
            ) {
                Icon(SyncIcons.sync, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sync_now), fontSize = 13.sp)
            }
            OutlinedButton(onClick = onOpenLog) {
                Icon(SyncIcons.log, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sync_log), fontSize = 13.sp)
            }
        }
    }

    // Battery restriction warning for periodic sync
    if (config.effectivePeriodicIntervalMinutes() > 0 && !rememberBatteryUnrestricted()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(warningColor.copy(alpha = 0.10f))
                .border(1.dp, warningColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.sync_battery_restricted),
                color = warningColor,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { BatteryRestriction.requestLift(context) }) {
                Text(stringResource(R.string.sync_battery_allow), fontSize = 12.sp)
            }
        }
    }

    // Remote folder card
    SyncCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(SyncIcons.folder, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.sync_remote_folder),
                    color = palette.accent.toComposeColor(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    folder.name.ifBlank { context.getString(R.string.sync_drive_root) },
                    color = palette.text.toComposeColor(),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(onClick = { showFolderDialog = true }) {
                Text(stringResource(R.string.sync_change_folder), fontSize = 12.sp)
            }
        }
    }

    // Sync options card
    SyncCard {
        SyncOptionsControls(service = service, config = config, onUpdateConfig = onUpdateConfig)
    }

    // Device priority for conflicts card
    DevicePriorityCard(config = config, onUpdateConfig = onUpdateConfig)

    // Manual on-demand App Settings & Preferences cloud sync card
    ManualSettingsSyncCard(serviceId = service.id, folderId = folder.id)

    // Per-file custom sync rules summary (shown only when any file has a custom override)
    if (config.fileRules.isNotEmpty()) {
        SyncCard {
            var expandedRules by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().clickable { expandedRules = !expandedRules },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(SyncIcons.tune, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.sync_file_custom_rules_count, config.fileRules.size),
                    color = palette.text.toComposeColor(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onUpdateConfig { it.copy(fileRules = emptyMap()) } }) {
                    Text(stringResource(R.string.sync_file_clear_all_rules), color = palette.danger.toComposeColor(), fontSize = 12.sp)
                }
                Icon(
                    if (expandedRules) SyncIcons.expandLess else SyncIcons.expandMore,
                    contentDescription = null,
                    tint = palette.textDim.toComposeColor(),
                    modifier = Modifier.size(18.dp),
                )
            }
            if (expandedRules) {
                config.fileRules.entries.sortedBy { it.key.lowercase(Locale.US) }.forEach { (path, rule) ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(path, color = palette.text.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val desc = buildString {
                                append(rule.direction.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() })
                                if (rule.syncOnNoteExit && rule.noteExitDelaySeconds > 0) append(" · close +${rule.noteExitDelaySeconds}s")
                                if (rule.intervalMinutes > 0) append(" · ${rule.intervalMinutes}m") else append(" · manual")
                                if (rule.wifiOnly) append(" · Wi-Fi")
                            }
                            Text(desc, color = palette.textDim.toComposeColor(), fontSize = 11.sp)
                        }
                        IconButton(
                            onClick = { SyncCoordinator.setFileRule(context, path, null) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(SyncIcons.close, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }

    if (showFolderDialog) {
        RemoteFolderBrowserDialog(
            service = service,
            onDismiss = { showFolderDialog = false },
            onSelected = { id, path ->
                showFolderDialog = false
                onUpdateConfig { it.copy(folders = it.folders + (service.id to CloudFolder(id, path))) }
            },
        )
    }
}

@Composable
private fun SyncOptionsControls(
    service: CloudService,
    config: SyncConfig,
    onUpdateConfig: ((SyncConfig) -> SyncConfig) -> Unit,
) {
    val context = LocalContext.current
    val directionOptions = listOf(
        SyncDirection.BOTH to stringResource(R.string.sync_direction_both),
        SyncDirection.UPLOAD to stringResource(R.string.sync_direction_up, service.displayName),
        SyncDirection.DOWNLOAD to stringResource(R.string.sync_direction_down, service.displayName),
        SyncDirection.OFF to stringResource(R.string.sync_direction_off),
    )

    SyncDropdownField(
        label = stringResource(R.string.sync_direction),
        options = directionOptions,
        selected = config.direction,
        onSelect = { dir -> onUpdateConfig { it.copy(direction = dir) } },
    )

    SyncDropdownField(
        label = stringResource(R.string.sync_frequency),
        options = SYNC_INTERVAL_OPTIONS.map { (min, res) -> min to context.getString(res) },
        selected = config.intervalMinutes,
        onSelect = { minutes ->
            val wasOff = config.intervalMinutes == 0
            onUpdateConfig { it.copy(intervalMinutes = minutes) }
            if (wasOff && minutes > 0 && !BatteryRestriction.lifted(context)) {
                BatteryRestriction.requestLift(context)
            }
        },
    )

    HorizontalDivider(color = LocalPalette.current.border.toComposeColor())

    SyncSwitchRow(
        label = stringResource(R.string.sync_wifi_only),
        checked = config.wifiOnly,
        onCheckedChange = { v -> onUpdateConfig { it.copy(wifiOnly = v) } },
    )
    SyncSwitchRow(
        label = stringResource(R.string.sync_on_app_open),
        checked = config.syncOnAppOpen,
        onCheckedChange = { v -> onUpdateConfig { it.copy(syncOnAppOpen = v) } },
    )
    SyncSwitchRow(
        label = stringResource(R.string.sync_on_note_exit),
        checked = config.syncOnNoteExit,
        onCheckedChange = { v -> onUpdateConfig { it.copy(syncOnNoteExit = v) } },
    )
    if (config.syncOnNoteExit) {
        SyncDropdownField(
            label = stringResource(R.string.sync_close_delay),
            options = SYNC_CLOSE_DELAY_OPTIONS.map { (sec, res) -> sec to context.getString(res) },
            selected = config.noteExitDelaySeconds,
            onSelect = { sec -> onUpdateConfig { it.copy(noteExitDelaySeconds = sec) } },
        )
    }
    SyncSwitchRow(
        label = stringResource(R.string.sync_on_app_close),
        checked = config.syncOnAppClose,
        onCheckedChange = { v -> onUpdateConfig { it.copy(syncOnAppClose = v) } },
    )
    SyncSwitchRow(
        label = stringResource(R.string.sync_include_trash),
        checked = config.syncTrash,
        onCheckedChange = { v -> onUpdateConfig { it.copy(syncTrash = v) } },
    )
}

@Composable
private fun DevicePriorityCard(
    config: SyncConfig,
    onUpdateConfig: ((SyncConfig) -> SyncConfig) -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val devicesSnap by SyncManager.devices.collectAsState()
    val localName = remember(context) { SyncEngine.localDeviceName(context) }

    val priorityOptions = remember(context) {
        SyncDeviceRegistry.ALLOWED_PRIORITIES.map { rank ->
            val label = when (rank) {
                0 -> context.getString(R.string.sync_priority_auto)
                1 -> context.getString(R.string.sync_priority_rank_1)
                else -> context.getString(R.string.sync_priority_rank_n, rank)
            }
            rank to label
        }
    }

    val otherDevices = remember(devicesSnap, config.deviceId) {
        devicesSnap.devices.values
            .filter { it.deviceId != config.deviceId }
            .sortedWith(compareBy({ if (it.priority > 0) it.priority else Int.MAX_VALUE }, { -it.lastSeenAt }))
    }

    SyncCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(SyncIcons.devices, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.sync_priority_title),
                color = palette.text.toComposeColor(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
        }
        Text(
            stringResource(R.string.sync_priority_hint),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
        )

        SyncDropdownField(
            label = stringResource(R.string.sync_priority_this_device, localName),
            options = priorityOptions,
            selected = config.devicePriority,
            onSelect = { rank ->
                SyncCoordinator.updateDevicePriority(context, config.deviceId, rank)
            },
        )

        if (otherDevices.isNotEmpty()) {
            HorizontalDivider(color = palette.border.toComposeColor())
            Text(
                stringResource(R.string.sync_priority_other_devices),
                color = palette.accent.toComposeColor(),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            otherDevices.forEach { dev ->
                val seen = if (dev.lastSeenAt > 0L) {
                    stringResource(R.string.sync_priority_seen, SyncTimeFormat.formatDateTime12h(dev.lastSeenAt))
                } else ""
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SyncDropdownField(
                        label = if (seen.isNotEmpty()) "${dev.name} · $seen" else dev.name,
                        options = priorityOptions,
                        selected = dev.priority,
                        onSelect = { rank ->
                            SyncCoordinator.updateDevicePriority(context, dev.deviceId, rank)
                        },
                    )
                }
            }
        }

        HorizontalDivider(color = palette.border.toComposeColor())

        SyncCheckboxRow(
            label = stringResource(R.string.sync_priority_keep_copy),
            subtitle = stringResource(R.string.sync_priority_keep_copy_hint),
            checked = config.keepConflictCopyOnPriorityOverride,
            onCheckedChange = { checked ->
                onUpdateConfig { it.copy(keepConflictCopyOnPriorityOverride = checked) }
            },
        )
    }
}

@Composable
private fun ManualSettingsSyncCard(
    serviceId: String,
    folderId: String,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var meta by remember(serviceId, folderId) { mutableStateOf<CloudSettingsSync.RemoteSettingsMeta?>(null) }
    var loadingMeta by remember(serviceId, folderId) { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingApply by remember { mutableStateOf<Pair<CloudSettingsSync.RemoteSettingsMeta, Editor.SettingsBackup>?>(null) }
    var keepFingerDraws by remember { mutableStateOf(true) }

    LaunchedEffect(serviceId, folderId) {
        loadingMeta = true
        CloudSettingsSync.fetchMeta(context).fold(
            { m ->
                meta = m
                loadingMeta = false
            },
            {
                loadingMeta = false
            },
        )
    }

    SyncCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(SyncIcons.tune, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.sync_settings_title),
                color = palette.text.toComposeColor(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
        }
        Text(
            stringResource(R.string.sync_settings_hint),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
        )

        val statusText = when {
            loadingMeta -> stringResource(R.string.sync_settings_checking)
            meta != null -> stringResource(
                R.string.sync_settings_meta,
                meta!!.deviceName,
                SyncTimeFormat.formatDateTime12h(meta!!.uploadedAt),
            )
            else -> stringResource(R.string.sync_settings_none)
        }
        Text(statusText, color = palette.textDim.toComposeColor(), fontSize = 12.sp)

        if (busy) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(),
                color = palette.accent.toComposeColor(),
                trackColor = palette.border.toComposeColor(),
            )
        }
        error?.let { Text(it, color = palette.danger.toComposeColor(), fontSize = 12.sp) }
        feedback?.let { Text(it, color = palette.accent.toComposeColor(), fontSize = 12.sp) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = !busy,
                onClick = {
                    val ed = WindowRegistry.anyLivePrimaryEditor()
                    if (ed == null) {
                        error = "Editor not ready"
                        return@Button
                    }
                    busy = true
                    error = null
                    feedback = null
                    scope.launch {
                        val res = CloudSettingsSync.uploadSettings(context) { out -> ed.exportSettings(out) }
                        busy = false
                        res.fold(
                            { uploaded ->
                                meta = uploaded
                                feedback = context.getString(R.string.sync_settings_uploaded)
                            },
                            { e ->
                                error = e.message ?: "Upload failed"
                            },
                        )
                    }
                },
            ) {
                Icon(SyncIcons.cloudUpload, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sync_settings_upload), fontSize = 12.sp)
            }

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    val ed = WindowRegistry.anyLivePrimaryEditor()
                    if (ed == null) {
                        error = "Editor not ready"
                        return@OutlinedButton
                    }
                    busy = true
                    error = null
                    feedback = null
                    scope.launch {
                        val res = CloudSettingsSync.downloadSettings(context) { input -> ed.readSettingsBackup(input) }
                        busy = false
                        res.fold(
                            { pair ->
                                meta = pair.first
                                keepFingerDraws = true
                                pendingApply = pair
                            },
                            { e ->
                                error = e.message ?: "Download failed"
                            },
                        )
                    }
                },
            ) {
                Icon(SyncIcons.cloudDownload, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sync_settings_download), fontSize = 12.sp)
            }
        }
    }

    pendingApply?.let { (remoteMeta, backup) ->
        AlertDialog(
            onDismissRequest = { pendingApply = null },
            title = {
                Text(
                    stringResource(R.string.sync_settings_confirm_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(
                            R.string.sync_settings_confirm_body,
                            remoteMeta.deviceName,
                            SyncTimeFormat.formatDateTime12h(remoteMeta.uploadedAt),
                        ),
                        color = palette.textDim.toComposeColor(),
                        fontSize = 13.sp,
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { keepFingerDraws = !keepFingerDraws },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = keepFingerDraws, onCheckedChange = { keepFingerDraws = it })
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.sync_settings_keep_finger_draws),
                            color = palette.text.toComposeColor(),
                            fontSize = 13.sp,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingApply = null }) {
                    Text(stringResource(R.string.sync_cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ed = WindowRegistry.anyLivePrimaryEditor()
                        pendingApply = null
                        if (ed != null) {
                            ed.applySettingsBackup(backup, preserveFingerDraws = keepFingerDraws)
                            feedback = context.getString(R.string.sync_settings_applied)
                        }
                    },
                ) {
                    Text(stringResource(R.string.sync_settings_apply))
                }
            },
        )
    }
}

/** Modal dialog for browsing remote cloud folders and creating a new sync folder. */
@Composable
fun RemoteFolderBrowserDialog(
    service: CloudService,
    onDismiss: () -> Unit,
    onSelected: (folderId: String, displayPath: String) -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val rootLabel = stringResource(R.string.sync_drive_root)
    var stack by remember { mutableStateOf(listOf(service.rootFolderId(context) to rootLabel)) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.menuBg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.sync_choose_folder, service.displayName),
                color = palette.text.toComposeColor(),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
            RemoteFolderBrowserContent(
                service = service,
                stack = stack,
                onStackChanged = { stack = it },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.sync_cancel))
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSelected(stack.last().first, formatFolderPath(stack, rootLabel)) }) {
                    Text(stringResource(R.string.sync_use_this_folder))
                }
            }
        }
    }
}

@Composable
private fun RemoteFolderBrowserContent(
    service: CloudService,
    stack: List<Pair<String, String>>,
    onStackChanged: (List<Pair<String, String>>) -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rootLabel = stringResource(R.string.sync_drive_root)

    var folders by remember { mutableStateOf<List<CloudStorage.RemoteFolder>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var newFolderName by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }
    val current = stack.last()

    LaunchedEffect(current.first, reloadKey) {
        loading = true
        error = null
        SyncManager.listFolders(context, service, current.first).fold(
            { list ->
                folders = list.sortedBy { it.name.lowercase(Locale.US) }
                loading = false
            },
            { e ->
                error = e.message ?: "Unable to list folders"
                loading = false
            },
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (stack.size > 1) {
            OutlinedButton(
                onClick = { onStackChanged(stack.dropLast(1)) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(SyncIcons.folderUp, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.sync_folder_up), fontSize = 12.sp)
            }
        }
        Text(
            formatFolderPath(stack, rootLabel),
            color = palette.textDim.toComposeColor(),
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surface.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(10.dp)),
    ) {
        val err = error
        when {
            loading -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(24.dp),
                color = palette.accent.toComposeColor(),
                strokeWidth = 2.dp,
            )
            err != null -> Text(
                err,
                color = palette.danger.toComposeColor(),
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.Center).padding(16.dp),
            )
            folders.isEmpty() -> Text(
                stringResource(R.string.sync_no_subfolders),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                folders.forEach { folder ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onStackChanged(stack + (folder.id to folder.name)) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(SyncIcons.folder, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            folder.name,
                            color = palette.text.toComposeColor(),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = newFolderName,
            onValueChange = { newFolderName = it },
            placeholder = { Text(stringResource(R.string.sync_new_folder_name), fontSize = 13.sp) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            enabled = newFolderName.isNotBlank() && !creating,
            onClick = {
                val name = newFolderName.trim()
                creating = true
                error = null
                scope.launch {
                    SyncManager.createFolder(context, service, current.first, name).fold(
                        {
                            newFolderName = ""
                            reloadKey++
                        },
                        { e -> error = e.message },
                    )
                    creating = false
                }
            },
        ) {
            Icon(SyncIcons.newFolder, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.sync_create), fontSize = 12.sp)
        }
    }
}

private data class SyncLogRun(val header: String, val details: List<String>, val result: String?)

private fun groupLogRuns(lines: List<String>): List<SyncLogRun> {
    val runs = mutableListOf<Pair<String, MutableList<String>>>()
    for (line in lines) {
        if (!line.startsWith(" ") || runs.isEmpty()) {
            runs.add(line to mutableListOf())
        } else {
            runs.last().second.add(line.trim())
        }
    }
    return runs.map { (header, body) ->
        val result = body.lastOrNull()?.takeIf { it.startsWith("OK") || it.startsWith("FAILED") }
        SyncLogRun(header, if (result != null) body.dropLast(1) else body, result)
    }.asReversed()
}

/** Modal Sync Log viewer with expandable runs and live refresh while syncing. */
@Composable
fun SyncLogDialog(onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val warningColor = if (palette.isDark) Color(0xFFFFB74D) else Color(0xFFB45309)

    var lines by remember { mutableStateOf<List<String>?>(null) }
    var expandedHeaders by remember { mutableStateOf(emptySet<String>()) }

    LaunchedEffect(Unit) {
        var seen = -1L
        while (true) {
            val modified = SyncLog.lastModified(context)
            if (modified != seen) {
                seen = modified
                lines = withContext(Dispatchers.IO) { SyncLog.read(context) }
            }
            delay(1_000L)
        }
    }

    val runs = remember(lines) { groupLogRuns(lines.orEmpty()) }

    fun lineColor(line: String): Color = when {
        line.startsWith("FAILED") || line.startsWith("Error") -> palette.danger.toComposeColor()
        line.startsWith("Conflict") || line.startsWith("Skipped") -> warningColor
        line.startsWith("OK") -> palette.accent.toComposeColor()
        else -> palette.textDim.toComposeColor()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .heightIn(min = 260.dp, max = 560.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.menuBg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(SyncIcons.log, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.sync_log),
                    color = palette.text.toComposeColor(),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f),
                )
                if (runs.isNotEmpty()) {
                    TextButton(onClick = { SyncLog.clear(context); lines = emptyList() }) {
                        Text(stringResource(R.string.sync_clear), color = palette.danger.toComposeColor(), fontSize = 13.sp)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(SyncIcons.close, stringResource(R.string.sync_close), tint = palette.text.toComposeColor())
                }
            }

            HorizontalDivider(color = palette.border.toComposeColor())

            if (lines != null && runs.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.sync_log_empty), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(runs, key = { idx, run -> "$idx:${run.header}" }) { idx, run ->
                        val runKey = "$idx:${run.header}"
                        val expanded = runKey in expandedHeaders
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.surface.toComposeColor())
                                .clickable(enabled = run.details.isNotEmpty()) {
                                    expandedHeaders = if (expanded) expandedHeaders - runKey else expandedHeaders + runKey
                                }
                                .padding(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        run.header,
                                        color = palette.text.toComposeColor(),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        run.result ?: stringResource(R.string.sync_running),
                                        color = lineColor(run.result ?: ""),
                                        fontSize = 12.sp,
                                    )
                                }
                                if (run.details.isNotEmpty()) {
                                    Text("${run.details.size}", color = palette.textDim.toComposeColor(), fontSize = 11.sp)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        if (expanded) SyncIcons.expandLess else SyncIcons.expandMore,
                                        contentDescription = stringResource(
                                            if (expanded) R.string.sync_hide_details else R.string.sync_show_details,
                                        ),
                                        tint = palette.textDim.toComposeColor(),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            if (expanded) {
                                Column(
                                    Modifier.padding(top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    run.details.forEach { detail ->
                                        Text(
                                            detail,
                                            color = lineColor(detail),
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatFolderPath(stack: List<Pair<String, String>>, rootLabel: String): String =
    if (stack.size <= 1) rootLabel else stack.drop(1).joinToString("/") { it.second }

@Composable
private fun SyncCard(content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.panel.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@Composable
private fun SyncSwitchRow(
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
private fun SyncCheckboxRow(
    label: String,
    subtitle: String,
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
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = palette.text.toComposeColor(), fontSize = 13.sp)
            Text(subtitle, color = palette.textDim.toComposeColor(), fontSize = 11.sp)
        }
    }
}

@Composable
private fun <T> SyncDropdownField(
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
