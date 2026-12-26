package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DevicePortalService
import com.example.model.AppSettings
import com.example.model.BuiltPackage
import com.example.model.DeployFileRef
import com.example.model.DeployStage
import com.example.model.DeployUiState
import com.example.model.RemoteVolumeUiState
import com.example.ui.components.MetroOutlineButton
import com.example.ui.components.MetroPivotHeader
import com.example.ui.components.MetroPrimaryButton
import com.example.ui.components.MetroSectionHeader
import com.example.ui.components.MetroTerminalLog
import com.example.ui.components.MetroTileSurface
import com.example.ui.theme.MetroAmber
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroBorderStrong
import com.example.ui.theme.MetroCyan
import com.example.ui.theme.MetroGreenBright
import com.example.ui.theme.MetroMonoFamily
import com.example.ui.theme.MetroRed
import com.example.ui.theme.MetroRedDark
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroSurfaceElevated
import com.example.ui.theme.MetroSurfaceSubtle
import com.example.ui.theme.MetroTeal
import com.example.ui.theme.MetroTextMuted
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite

private sealed class ActiveSlotPickerTarget {
    data object ZipOrAppxImport : ActiveSlotPickerTarget()
    data object MainPackage : ActiveSlotPickerTarget()
    data object Certificate : ActiveSlotPickerTarget()
    data class Dependency(val slotId: Long) : ActiveSlotPickerTarget()
}

@Composable
fun DeployScreen(
    deployState: DeployUiState,
    remoteVolumeState: RemoteVolumeUiState,
    settings: AppSettings,
    onTestConnection: () -> Unit,
    onRefreshApps: () -> Unit,
    onImportLocalZipOrAppx: (Uri) -> Unit,
    onPickMainPackage: (Uri) -> Unit,
    onClearMainPackage: () -> Unit,
    onPickCertificate: (Uri) -> Unit,
    onClearCertificate: () -> Unit,
    onPickDependency: (slotId: Long, Uri) -> Unit,
    onAddDependencySlot: () -> Unit,
    onRemoveDependencySlot: (slotId: Long) -> Unit,
    onLoadRecentBuild: (BuiltPackage) -> Unit,
    onDeleteRecentBuild: (BuiltPackage) -> Unit,
    onInstallActiveSlots: () -> Unit,
    onLaunchApp: (name: String, packageRelativeId: String) -> Unit,
    onClearLogs: () -> Unit,
    onRefreshBluetoothDevices: () -> Unit,
    onSelectBluetoothDevice: (String) -> Unit,
    onConnectBluetoothHid: () -> Unit,
    onDisconnectBluetoothHid: () -> Unit,
    onSetRemoteVolume: (Int) -> Unit,
    onStepRemoteVolume: (Int) -> Unit,
    onToggleRemoteMute: () -> Unit,
    onToggleRemotePlayPause: () -> Unit,
    onCalibrateRemoteVolumeZero: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activePickerTarget by remember { mutableStateOf<ActiveSlotPickerTarget?>(null) }

    val context = LocalContext.current
    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            onRefreshBluetoothDevices()
        }
    }

    // Zero-permission Storage Access Framework picker for .zip, .appx, .appxbundle, and .cer files
    val safPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val target = activePickerTarget
        activePickerTarget = null
        if (uri != null && target != null) {
            when (target) {
                ActiveSlotPickerTarget.ZipOrAppxImport -> onImportLocalZipOrAppx(uri)
                ActiveSlotPickerTarget.MainPackage -> onPickMainPackage(uri)
                ActiveSlotPickerTarget.Certificate -> onPickCertificate(uri)
                is ActiveSlotPickerTarget.Dependency -> onPickDependency(target.slotId, uri)
            }
        }
    }

    fun launchPicker(target: ActiveSlotPickerTarget) {
        activePickerTarget = target
        safPickerLauncher.launch(arrayOf("*/*"))
    }

    val headerBadgeColor = when {
        deployState.stage == DeployStage.SUCCEEDED -> MetroGreenBright
        deployState.stage == DeployStage.FAILED -> MetroRed
        deployState.isBusy -> MetroAmber
        deployState.isConnected -> MetroGreenBright
        else -> MetroBlue
    }

    val populatedDepCount = deployState.dependencySlots.count { it.file != null }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        MetroPivotHeader(
            title = stringResource(R.string.deploy_title),
            subtitle = stringResource(R.string.deploy_subtitle),
            statusBadgeText = deployState.connectionStatus,
            statusBadgeColor = headerBadgeColor
        )

        // Target Lumia Device Portal Tile
        MetroSectionHeader(title = stringResource(R.string.deploy_portal_header))

        MetroTileSurface(
            accentBarColor = if (deployState.isConnected) MetroGreenBright else MetroBlue,
            contentPadding = PaddingValues(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(if (deployState.isConnected) MetroGreenBright else MetroBlue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Smartphone,
                        contentDescription = null,
                        tint = MetroWhite,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = deployState.deviceInfo?.computerName ?: "Lumia Windows 10 Mobile",
                        style = MaterialTheme.typography.titleMedium,
                        color = MetroWhite
                    )
                    Text(
                        text = settings.devicePortalUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val authMode = if (settings.devicePortalUsername.isNotBlank() || settings.devicePortalPassword.isNotBlank()) {
                        "Basic Auth Enabled"
                    } else {
                        "No Auth (Local Wi-Fi)"
                    }
                    val osLine = deployState.deviceInfo?.let {
                        "${it.osEdition} • ${it.osVersion} • ${it.platform}"
                    } ?: authMode
                    Text(
                        text = osLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetroOutlineButton(
                    text = stringResource(R.string.deploy_test_connection),
                    icon = Icons.Filled.Wifi,
                    enabled = !deployState.isBusy,
                    onClick = onTestConnection,
                    borderColor = MetroBlue,
                    contentColor = MetroWhite,
                    modifier = Modifier.weight(1f),
                    testTag = "test_portal_button"
                )
                if (deployState.isConnected) {
                    MetroOutlineButton(
                        text = stringResource(R.string.deploy_refresh_apps),
                        icon = Icons.Filled.Refresh,
                        enabled = !deployState.isLoadingApps && !deployState.isBusy,
                        onClick = onRefreshApps,
                        modifier = Modifier.weight(1f),
                        testTag = "refresh_apps_button"
                    )
                }
            }
        }

        // Lumia Remote Volume (Bluetooth HID) Tile
        LumiaRemoteVolumeCard(
            state = remoteVolumeState,
            onRequestPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    btPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.BLUETOOTH_ADVERTISE,
                            Manifest.permission.POST_NOTIFICATIONS
                        )
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    btPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.BLUETOOTH_ADVERTISE
                        )
                    )
                } else {
                    onRefreshBluetoothDevices()
                }
            },
            onPairAsHid = {
                onRefreshBluetoothDevices()
                runCatching {
                    val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                        putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                    }
                    context.startActivity(intent)
                }
            },
            onRefreshDevices = onRefreshBluetoothDevices,
            onSelectDevice = onSelectBluetoothDevice,
            onConnect = onConnectBluetoothHid,
            onDisconnect = onDisconnectBluetoothHid,
            onSetVolume = onSetRemoteVolume,
            onStepVolume = onStepRemoteVolume,
            onToggleMute = onToggleRemoteMute,
            onTogglePlayPause = onToggleRemotePlayPause,
            onCalibrateZero = onCalibrateRemoteVolumeZero
        )

        // Auto-extract Local .ZIP / .APPX Import Button
        MetroOutlineButton(
            text = stringResource(R.string.deploy_import_zip_appx),
            icon = Icons.Filled.FolderZip,
            enabled = !deployState.isBusy,
            borderColor = MetroTeal,
            contentColor = MetroTeal,
            onClick = { launchPicker(ActiveSlotPickerTarget.ZipOrAppxImport) },
            modifier = Modifier.fillMaxWidth(),
            testTag = "import_zip_appx_button"
        )

        // Explicit Deployment Package Slots
        MetroSectionHeader(
            title = stringResource(R.string.deploy_slots_header),
            trailing = {
                Text(
                    text = "${if (deployState.mainPackage != null) 1 else 0} APP • $populatedDepCount DEP",
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroTeal
                )
            }
        )

        // Slot 1: Main App Package (.appx / .appxbundle)
        DeploySlotRow(
            label = stringResource(R.string.deploy_main_slot_label),
            file = deployState.mainPackage,
            icon = Icons.Filled.InstallMobile,
            accentColor = MetroBlue,
            enabled = !deployState.isBusy,
            showRemoveButton = deployState.mainPackage != null,
            onPick = { launchPicker(ActiveSlotPickerTarget.MainPackage) },
            onRemove = onClearMainPackage,
            pickTestTag = "pick_main_appx_button",
            removeTestTag = "clear_main_appx_button"
        )

        // Slot 2: Certificate (Optional .cer)
        DeploySlotRow(
            label = stringResource(R.string.deploy_cert_slot_label),
            file = deployState.certificate,
            icon = Icons.Filled.VerifiedUser,
            accentColor = MetroTeal,
            enabled = !deployState.isBusy,
            showRemoveButton = deployState.certificate != null,
            onPick = { launchPicker(ActiveSlotPickerTarget.Certificate) },
            onRemove = onClearCertificate,
            pickTestTag = "pick_cert_button",
            removeTestTag = "clear_cert_button"
        )

        // Slot 3+: Dynamic Dependencies (.appx)
        MetroSectionHeader(
            title = "${stringResource(R.string.deploy_deps_header)} (${deployState.dependencySlots.size})",
            trailing = {
                Text(
                    text = stringResource(R.string.deploy_add_dependency),
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroBlue,
                    modifier = Modifier
                        .border(1.dp, MetroBlue)
                        .testTag("add_dependency_slot_button")
                        .clickable(enabled = !deployState.isBusy, onClick = onAddDependencySlot)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            deployState.dependencySlots.forEachIndexed { index, slot ->
                DeploySlotRow(
                    label = "DEPENDENCY #${index + 1} (.APPX)",
                    file = slot.file,
                    icon = Icons.Filled.UploadFile,
                    accentColor = MetroBorderStrong,
                    enabled = !deployState.isBusy,
                    showRemoveButton = true,
                    onPick = { launchPicker(ActiveSlotPickerTarget.Dependency(slot.id)) },
                    onRemove = { onRemoveDependencySlot(slot.id) },
                    pickTestTag = "pick_dep_button_$index",
                    removeTestTag = "remove_dep_button_$index"
                )
            }

            MetroOutlineButton(
                text = stringResource(R.string.deploy_add_dependency),
                icon = Icons.Filled.Add,
                enabled = !deployState.isBusy,
                onClick = onAddDependencySlot,
                modifier = Modifier.fillMaxWidth(),
                testTag = "add_dependency_full_button"
            )
        }

        // Primary Install Action + Streaming Progress
        val uploadCount = 1 + populatedDepCount + (if (deployState.certificate != null) 1 else 0)
        MetroPrimaryButton(
            text = if (deployState.isBusy && (deployState.stage == DeployStage.UPLOADING || deployState.stage == DeployStage.INSTALLING)) {
                stringResource(R.string.deploy_installing)
            } else if (deployState.mainPackage != null && uploadCount > 1) {
                "${stringResource(R.string.deploy_install_button)} ($uploadCount FILES)"
            } else {
                stringResource(R.string.deploy_install_button)
            },
            icon = Icons.Filled.InstallMobile,
            enabled = !deployState.isBusy && deployState.mainPackage != null,
            onClick = onInstallActiveSlots,
            modifier = Modifier.fillMaxWidth(),
            testTag = "install_lumia_button"
        )

        AnimatedVisibility(
            visible = deployState.stage == DeployStage.UPLOADING ||
                deployState.stage == DeployStage.INSTALLING
        ) {
            MetroTileSurface(
                accentBarColor = MetroBlue,
                contentPadding = PaddingValues(12.dp)
            ) {
                val pct = (deployState.uploadProgress * 100).toInt()
                Text(
                    text = if (deployState.stage == DeployStage.UPLOADING) {
                        "UPLOADING MULTIPART BUNDLE OVER WI-FI ($pct%)"
                    } else {
                        "STILL INSTALLING — MONITORING LUMIA PACKAGE MANAGER…"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroBlue
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (deployState.stage == DeployStage.UPLOADING) {
                    LinearProgressIndicator(
                        progress = { deployState.uploadProgress },
                        color = MetroBlue,
                        trackColor = MetroBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                    )
                } else {
                    LinearProgressIndicator(
                        color = MetroGreenBright,
                        trackColor = MetroBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                    )
                }
            }
        }

        // Error Tile
        AnimatedVisibility(visible = !deployState.errorMessage.isNullOrBlank()) {
            MetroTileSurface(
                accentBarColor = MetroRed,
                borderColor = MetroRed,
                backgroundColor = MetroRedDark,
                contentPadding = PaddingValues(14.dp)
            ) {
                Text(
                    text = "DEPLOYMENT ERROR",
                    style = MaterialTheme.typography.labelMedium,
                    color = MetroRed
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = deployState.errorMessage.orEmpty(),
                                       style = MaterialTheme.typography.bodyMedium,
                    color = MetroWhite
                )
            }
        }

        // Recent GitHub Builds Quick-Loader
        if (deployState.recentBuilds.isNotEmpty()) {
            MetroSectionHeader(
                title = stringResource(R.string.deploy_recent_builds_header),
                trailing = {
                    Text(
                        text = "${deployState.recentBuilds.size} SAVED",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetroTextMuted
                    )
                }
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                deployState.recentBuilds.take(8).forEach { pkg ->
                    val isActive = deployState.mainPackage?.filePath == pkg.filePath
                    Surface(
                        shape = RoundedCornerShape(0.dp),
                        color = if (isActive) MetroSurfaceElevated else MetroSurface,
                        border = BorderStroke(if (isActive) 2.dp else 1.dp, if (isActive) MetroTeal else MetroBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !deployState.isBusy) { onLoadRecentBuild(pkg) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pkg.fileName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MetroWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${DevicePortalService.formatBytes(pkg.sizeBytes)} • Run #${pkg.runId ?: "-"} • ${pkg.dependencyPaths.size} dep(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isActive) MetroTeal else MetroTextSecondary
                                )
                            }
                            IconButton(
                                onClick = { onDeleteRecentBuild(pkg) },
                                enabled = !deployState.isBusy
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.cd_delete_package),
                                    tint = MetroTextMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Device Portal Terminal
        MetroTerminalLog(
            title = stringResource(R.string.deploy_terminal_title),
            emptyMessage = stringResource(R.string.deploy_terminal_empty),
            logs = deployState.logs,
            onClear = onClearLogs
        )

        // Installed Lumia UWP Apps (when connected)
        if (deployState.installedApps.isNotEmpty()) {
            MetroSectionHeader(
                title = stringResource(R.string.deploy_installed_apps_header),
                trailing = {
                    Text(
                        text = "${deployState.installedApps.size} PACKAGES",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetroTextMuted
                    )
                }
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                deployState.installedApps.take(25).forEach { app ->
                    Surface(
                        shape = RoundedCornerShape(0.dp),
                        color = MetroSurface,
                        border = BorderStroke(1.dp, MetroBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Apps,
                                contentDescription = null,
                                tint = MetroBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MetroWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageFullName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MetroTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (app.packageRelativeId.isNotBlank()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                MetroOutlineButton(
                                    text = stringResource(R.string.deploy_launch_app),
                                    icon = Icons.Filled.PlayArrow,
                                    onClick = { onLaunchApp(app.name, app.packageRelativeId) },
                                    borderColor = MetroBlue,
                                    contentColor = MetroWhite
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun DeploySlotRow(
    label: String,
    file: DeployFileRef?,
    icon: ImageVector,
    accentColor: Color,
    enabled: Boolean,
    showRemoveButton: Boolean,
    onPick: () -> Unit,
    onRemove: () -> Unit,
    pickTestTag: String,
    removeTestTag: String
) {
    Surface(
        shape = RoundedCornerShape(0.dp),
        color = if (file != null) MetroSurfaceElevated else MetroSurface,
        border = BorderStroke(1.dp, if (file != null) accentColor else MetroBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (file != null) accentColor else MetroTextMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroTextSecondary
                )
                Spacer(modifier = Modifier.height(2.dp))
                if (file != null) {
                    Text(
                        text = file.fileName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MetroMonoFamily),
                        color = MetroWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = DevicePortalService.formatBytes(file.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroCyan
                    )
                } else {
                    Text(
                        text = stringResource(R.string.deploy_no_file_selected),
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroTextMuted
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .background(MetroSurfaceSubtle)
                    .border(1.dp, MetroBlue)
                    .testTag(pickTestTag)
                    .clickable(enabled = enabled, onClick = onPick)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.deploy_pick_file),
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroWhite
                )
            }
            if (showRemoveButton) {
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onRemove,
                    enabled = enabled,
                    modifier = Modifier
                        .size(40.dp)
                        .background(MetroSurfaceSubtle)
                        .border(1.dp, MetroBorderStrong)
                        .testTag(removeTestTag)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_remove_slot),
                        tint = MetroRed,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}


@Composable
private fun LumiaRemoteVolumeCard(
    state: RemoteVolumeUiState,
    onRequestPermission: () -> Unit,
    onPairAsHid: () -> Unit,
    onRefreshDevices: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSetVolume: (Int) -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onCalibrateZero: () -> Unit
) {
    var sliderDraft by remember(state.mediaVolumeLevel) {
        mutableStateOf(state.mediaVolumeLevel.toFloat())
    }

    MetroSectionHeader(title = "LUMIA REMOTE VOLUME (BLUETOOTH HID)")

    MetroTileSurface(
        accentBarColor = when {
            state.isConnected -> MetroGreenBright
            state.isConnecting -> MetroAmber
            else -> MetroCyan
        },
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(if (state.isConnected) MetroGreenBright else MetroBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isConnected) {
                        Icons.Filled.BluetoothConnected
                    } else {
                        Icons.Filled.Bluetooth
                    },
                    contentDescription = null,
                    tint = MetroWhite,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.connectedDeviceName ?: "Lumia 930 Volume Remote",
                    style = MaterialTheme.typography.titleMedium,
                    color = MetroWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = state.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.isConnected) MetroGreenBright else MetroCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Bluetooth HID triggers the native Lumia volume bar live (W10M Device Portal has no Wi-Fi volume API).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MetroTextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!state.hasPermission) {
            MetroPrimaryButton(
                text = "GRANT BLUETOOTH PERMISSION",
                icon = Icons.Filled.Bluetooth,
                onClick = onRequestPermission,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            if (state.pairedDevices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.pairedDevices.take(4).forEach { device ->
                        val selected = device.address == state.selectedDeviceAddress
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) MetroSurfaceElevated else MetroSurfaceSubtle)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MetroCyan else MetroBorder
                                )
                                .clickable(enabled = !state.isConnecting) {
                                    onSelectDevice(device.address)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = device.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selected) MetroWhite else MetroTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (device.isLikelyLumia) {
                                Text(
                                    text = "LUMIA",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MetroCyan
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            } else {
                Text(
                    text = "Pair your Lumia 930 in Android Bluetooth settings, then tap Refresh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MetroAmber
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.isConnected) {
                    MetroOutlineButton(
                        text = "DISCONNECT",
                        icon = Icons.Filled.Close,
                        onClick = onDisconnect,
                        borderColor = MetroRed,
                        contentColor = MetroWhite,
                        modifier = Modifier.weight(1f)
                    )
                } else if (state.isConnecting) {
                    MetroOutlineButton(
                        text = "CANCEL CONNECT",
                        icon = Icons.Filled.Close,
                        onClick = onDisconnect,
                        borderColor = MetroAmber,
                        contentColor = MetroWhite,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    MetroPrimaryButton(
                        text = "CONNECT BT REMOTE",
                        icon = Icons.Filled.Bluetooth,
                        enabled = state.selectedDeviceAddress != null,
                        onClick = onConnect,
                        modifier = Modifier.weight(1f)
                    )
                }
                MetroOutlineButton(
                    text = "REFRESH",
                    icon = Icons.Filled.Refresh,
                    enabled = !state.isConnecting,
                    onClick = onRefreshDevices,
                    modifier = Modifier.width(118.dp)
                )
            }

            if (!state.isConnected) {
                Spacer(modifier = Modifier.height(8.dp))
                MetroOutlineButton(
                    text = "PAIR AS HID REMOTE (120s)",
                    icon = Icons.Filled.Bluetooth,
                    enabled = !state.isConnecting,
                    onClick = onPairAsHid,
                    borderColor = MetroCyan,
                    contentColor = MetroWhite,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MEDIA & SYSTEM VOLUME",
                    style = MaterialTheme.typography.labelMedium,
                    color = MetroTextSecondary
                )
                Text(
                    text = if (state.isMuted) "MUTED (0 / 30)" else "${sliderDraft.toInt()} / 30",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (state.isConnected) MetroCyan else MetroTextMuted,
                    fontFamily = MetroMonoFamily
                )
            }

            Slider(
                value = sliderDraft,
                onValueChange = { sliderDraft = it },
                onValueChangeFinished = { onSetVolume(sliderDraft.toInt()) },
                valueRange = 0f..30f,
                steps = 29,
                enabled = state.isConnected && !state.isSending,
                colors = SliderDefaults.colors(
                    thumbColor = MetroCyan,
                    activeTrackColor = MetroBlue,
                    inactiveTrackColor = MetroBorderStrong,
                    disabledThumbColor = MetroTextMuted,
                    disabledActiveTrackColor = MetroBorder
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetroOutlineButton(
                    text = "-1",
                    icon = Icons.Filled.VolumeDown,
                    enabled = state.isConnected && !state.isSending,
                    onClick = { onStepVolume(-1) },
                    modifier = Modifier.weight(1f)
                )
                MetroOutlineButton(
                    text = "+1",
                    icon = Icons.Filled.VolumeUp,
                    enabled = state.isConnected && !state.isSending,
                    onClick = { onStepVolume(1) },
                    modifier = Modifier.weight(1f)
                )
                MetroOutlineButton(
                    text = "MUTE",
                    icon = Icons.Filled.VolumeOff,
                    enabled = state.isConnected && !state.isSending,
                    onClick = onToggleMute,
                    borderColor = if (state.isMuted) MetroRed else MetroBorderStrong,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetroOutlineButton(
                    text = "SYNC TO 0",
                    icon = Icons.Filled.Remove,
                    enabled = state.isConnected && !state.isSending,
                    onClick = onCalibrateZero,
                    modifier = Modifier.weight(1f)
                )
                MetroOutlineButton(
                    text = "PLAY / PAUSE",
                    icon = Icons.Filled.Pause,
                    enabled = state.isConnected && !state.isSending,
                    onClick = onTogglePlayPause,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
