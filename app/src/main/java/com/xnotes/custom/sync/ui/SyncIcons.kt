package com.xnotes.custom.sync.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Self-contained icon set for Cloud Sync UI so we never collide with upstream `XnotesIcons.kt`.
 */
object SyncIcons {
    val cloud: ImageVector = Icons.Rounded.Cloud
    val cloudDone: ImageVector = Icons.Rounded.CloudDone
    val cloudOff: ImageVector = Icons.Rounded.CloudOff
    val cloudSync: ImageVector = Icons.Rounded.CloudSync
    val cloudUpload: ImageVector = Icons.Rounded.CloudUpload
    val cloudDownload: ImageVector = Icons.Rounded.CloudDownload
    val devices: ImageVector = Icons.Rounded.Devices
    val tune: ImageVector = Icons.Rounded.Tune
    val sync: ImageVector = Icons.Rounded.Sync
    val refresh: ImageVector = Icons.Rounded.Refresh
    val folder: ImageVector = Icons.Rounded.Folder
    val folderUp: ImageVector = Icons.Rounded.ArrowUpward
    val newFolder: ImageVector = Icons.Rounded.CreateNewFolder
    val log: ImageVector = Icons.Rounded.Description
    val back: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack
    val close: ImageVector = Icons.Rounded.Close
    val check: ImageVector = Icons.Rounded.Check
    val expandMore: ImageVector = Icons.Rounded.ExpandMore
    val expandLess: ImageVector = Icons.Rounded.ExpandLess
    val warning: ImageVector = Icons.Rounded.Warning
    val error: ImageVector = Icons.Rounded.ErrorOutline
    val info: ImageVector = Icons.Rounded.Info
    val lock: ImageVector = Icons.Rounded.Lock
    val signOut: ImageVector = Icons.AutoMirrored.Rounded.Logout
    val openExternal: ImageVector = Icons.AutoMirrored.Rounded.OpenInNew
    val delete: ImageVector = Icons.Rounded.DeleteOutline
    val showPassword: ImageVector = Icons.Rounded.Visibility
    val hidePassword: ImageVector = Icons.Rounded.VisibilityOff
}
