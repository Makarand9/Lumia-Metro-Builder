package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DevicePortalService
import com.example.model.AppSettings
import com.example.model.BuiltPackage
import com.example.model.DeployStage
import com.example.model.DeployUiState
import com.example.ui.components.MetroOutlineButton
import com.example.ui.components.MetroPivotHeader
import com.example.ui.components.MetroPrimaryButton
import com.example.ui.components.MetroSectionHeader
import com.example.ui.components.MetroTerminalLog
import com.example.ui.components.MetroTileSurface
import com.example.ui.theme.MetroAmber
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroCyan
import com.example.ui.theme.MetroGreenBright
import com.example.ui.theme.MetroRed
import com.example.ui.theme.MetroRedDark
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroSurfaceElevated
import com.example.ui.theme.MetroTextMuted
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite

@Composable
fun DeployScreen(
    deployState: DeployUiState,
    settings: AppSettings,
    onTestConnection: () -> Unit,
    onRefreshApps: () -> Unit,
    onSelectPackage: (String) -> Unit,
    onDeletePackage: (BuiltPackage) -> Unit,
    onImportLocalPackage: (Uri) -> Unit,
    onInstallSelected: () -> Unit,
    onLaunchApp: (name: String, packageRelativeId: String) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Zero-permission Storage Access Framework picker for local .appx / .appxbundle files
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLocalPackage(uri)
        }
    }

    val headerBadgeColor = when {
        deployState.stage == DeployStage.SUCCEEDED -> MetroGreenBright
        deployState.stage == DeployStage.FAILED -> MetroRed
        deployState.isBusy -> MetroAmber
        deployState.isConnected -> MetroGreenBright
        else -> MetroBlue
    }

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

        // Lumia Device Portal Target Tile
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

        // .APPX Package Queue
        MetroSectionHeader(
            title = stringResource(R.string.deploy_packages_header),
            trailing = {
                Text(
                    text = "${deployState.packages.size} READY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroTextMuted
                )
            }
        )

        MetroOutlineButton(
            text = stringResource(R.string.deploy_import_local),
            icon = Icons.Filled.FolderOpen,
            enabled = !deployState.isBusy,
            onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth(),
            testTag = "import_appx_button"
        )

        if (deployState.packages.isEmpty()) {
            MetroTileSurface(
                borderColor = MetroBorder,
                contentPadding = PaddingValues(18.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Filled.InstallMobile,
                        contentDescription = null,
                        tint = MetroTextMuted,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.deploy_no_packages_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MetroTextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.deploy_no_packages_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MetroTextMuted
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                deployState.packages.forEach { pkg ->
                    val isSelected = pkg.id == deployState.selectedPackage?.id
                    PackageSelectionTile(
                        pkg = pkg,
                        selected = isSelected,
                        enabled = !deployState.isBusy,
                        onSelect = { onSelectPackage(pkg.id) },
                        onDelete = { onDeletePackage(pkg) }
                    )
                }
            }
        }

        // Primary Install Action + Streaming Progress
        MetroPrimaryButton(
            text = if (deployState.isBusy && (deployState.stage == DeployStage.UPLOADING || deployState.stage == DeployStage.INSTALLING)) {
                stringResource(R.string.deploy_installing)
            } else {
                stringResource(R.string.deploy_install_button)
            },
            icon = Icons.Filled.InstallMobile,
            enabled = !deployState.isBusy && deployState.selectedPackage != null,
            onClick = onInstallSelected,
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
                        "UPLOADING .APPX OVER WI-FI ($pct%)"
                    } else {
                        "REGISTERING PACKAGE ON LUMIA…"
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
private fun PackageSelectionTile(
    pkg: BuiltPackage,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect),
        shape = RoundedCornerShape(0.dp),
        color = if (selected) MetroSurfaceElevated else MetroSurface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MetroBlue else MetroBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (selected) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                contentDescription = null,
                tint = if (selected) MetroBlue else MetroTextMuted,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pkg.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MetroWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val origin = if (pkg.isImported) "LOCAL IMPORT" else "RUN #${pkg.runId ?: "-"}"
                val extras = buildList {
                    add(DevicePortalService.formatBytes(pkg.sizeBytes))
                    add(origin)
                    if (pkg.dependencyPaths.isNotEmpty()) add("${pkg.dependencyPaths.size} DEPS")
                    if (pkg.certificatePath != null) add("CER")
                }.joinToString(" • ")
                Text(
                    text = extras,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) MetroCyan else MetroTextSecondary
                )
                if (pkg.promptExcerpt.isNotBlank()) {
                    Text(
                        text = pkg.promptExcerpt,
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onDelete,
                enabled = enabled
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
