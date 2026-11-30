package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.DevicePortalService
import com.example.model.AppSettings
import com.example.model.BuildUiState
import com.example.model.GeneratedUwpCode
import com.example.model.PipelineStage
import com.example.ui.components.MetroOutlineButton
import com.example.ui.components.MetroPipelineStepper
import com.example.ui.components.MetroPivotHeader
import com.example.ui.components.MetroPrimaryButton
import com.example.ui.components.MetroSectionHeader
import com.example.ui.components.MetroTerminalLog
import com.example.ui.components.MetroTextField
import com.example.ui.components.MetroTileSurface
import com.example.ui.theme.MetroAmber
import com.example.ui.theme.MetroBlack
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroGreenBright
import com.example.ui.theme.MetroMonoFamily
import com.example.ui.theme.MetroRed
import com.example.ui.theme.MetroRedDark
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroSurfaceElevated
import com.example.ui.theme.MetroSurfaceSubtle
import com.example.ui.theme.MetroTextMuted
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite

@Composable
fun BuildScreen(
    buildState: BuildUiState,
    settings: AppSettings,
    onPromptChange: (String) -> Unit,
    onApplyHereMapsPreset: () -> Unit,
    onApplyTelemetryPreset: () -> Unit,
    onApplyNotesPreset: () -> Unit,
    onStartBuild: () -> Unit,
    onCancelBuild: () -> Unit,
    onClearLogs: () -> Unit,
    onNavigateToDeploy: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showCodeDialog by rememberSaveable { mutableStateOf(false) }

    val badgeColor = when (buildState.stage) {
        PipelineStage.COMPLETED -> MetroGreenBright
        PipelineStage.FAILED -> MetroRed
        PipelineStage.IDLE -> if (settings.isBuildReady) MetroBlue else MetroAmber
        else -> MetroAmber
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        MetroPivotHeader(
            title = stringResource(R.string.build_title),
            subtitle = stringResource(R.string.build_subtitle),
            statusBadgeText = buildState.statusHeadline,
            statusBadgeColor = badgeColor
        )

        // Setup readiness warning tile when keys are missing
        AnimatedVisibility(visible = !settings.isBuildReady) {
            MetroTileSurface(
                accentBarColor = MetroAmber,
                borderColor = MetroAmber.copy(alpha = 0.6f),
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MetroAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "API KEYS REQUIRED",
                                style = MaterialTheme.typography.labelMedium,
                                color = MetroAmber
                            )
                            Text(
                                text = "Configure Gemini API Key & GitHub Token in Settings.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MetroTextSecondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    MetroOutlineButton(
                        text = "SETTINGS",
                        onClick = onNavigateToSettings,
                        borderColor = MetroAmber,
                        contentColor = MetroAmber,
                        testTag = "goto_settings_banner_button"
                    )
                }
            }
        }

        // Quick-Fill Preset Strip (with featured HERE Maps + OSM Offline + Power Saving)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroSectionHeader(
                title = stringResource(R.string.build_quick_fill_label),
                trailing = {
                    Text(
                        text = "${settings.githubOwner}/${settings.githubRepo}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetroTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )

            // Featured primary quick-fill tile requested by user
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preset_here_osm_button")
                    .clickable(enabled = !buildState.isRunning, onClick = onApplyHereMapsPreset),
                shape = RoundedCornerShape(0.dp),
                color = MetroSurface,
                border = BorderStroke(1.dp, MetroBlue)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(MetroBlue),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Map,
                            contentDescription = null,
                            tint = MetroWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.build_preset_here_osm),
                            style = MaterialTheme.typography.titleMedium,
                            color = MetroWhite
                        )
                        Text(
                            text = if (settings.hereMapsApiKey.isNotBlank()) {
                                "Quick-fill prompt • HERE Maps API Key linked"
                            } else {
                                "Quick-fill prompt • Add optional HERE key in Settings"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MetroTextSecondary
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = MetroBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Secondary compact presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactPresetTile(
                    icon = Icons.Filled.Memory,
                    label = stringResource(R.string.build_preset_telemetry),
                    enabled = !buildState.isRunning,
                    onClick = onApplyTelemetryPreset,
                    modifier = Modifier.weight(1f),
                    testTag = "preset_telemetry_button"
                )
                CompactPresetTile(
                    icon = Icons.Filled.Description,
                    label = stringResource(R.string.build_preset_notes),
                    enabled = !buildState.isRunning,
                    onClick = onApplyNotesPreset,
                    modifier = Modifier.weight(1f),
                    testTag = "preset_notes_button"
                )
            }
        }

        // Prompt Input Tile
        MetroTileSurface(
            accentBarColor = MetroBlue,
            contentPadding = PaddingValues(14.dp)
        ) {
            MetroTextField(
                label = stringResource(R.string.build_prompt_label),
                value = buildState.prompt,
                onValueChange = onPromptChange,
                placeholder = stringResource(R.string.build_prompt_placeholder),
                singleLine = false,
                minLines = 4,
                maxLines = 8,
                testTag = "build_prompt_input"
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (!buildState.isRunning) {
                MetroPrimaryButton(
                    text = stringResource(R.string.build_action_generate),
                    icon = Icons.Filled.Build,
                    onClick = onStartBuild,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "generate_build_button"
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetroPrimaryButton(
                        text = stringResource(R.string.build_action_cancel),
                        icon = Icons.Filled.Stop,
                        containerColor = MetroRed,
                        onClick = onCancelBuild,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "cancel_build_button"
                    )
                }
            }

            AnimatedVisibility(visible = buildState.isRunning) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    LinearProgressIndicator(
                        color = MetroBlue,
                        trackColor = MetroBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                    if (buildState.stage == PipelineStage.BUILDING_ACTIONS && buildState.pollAttempt > 0) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Polling GitHub Actions every 10s • Check #${buildState.pollAttempt}" +
                                (buildState.activeRunId?.let { " • Run #$it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MetroAmber
                        )
                    }
                }
            }
        }

        // 4-Stage Metro Stepper
        MetroPipelineStepper(stage = buildState.stage)

        // Error Tile
        AnimatedVisibility(visible = !buildState.errorMessage.isNullOrBlank()) {
            MetroTileSurface(
                accentBarColor = MetroRed,
                borderColor = MetroRed,
                backgroundColor = MetroRedDark,
                contentPadding = PaddingValues(14.dp)
            ) {
                Text(
                    text = "PIPELINE ERROR",
                    style = MaterialTheme.typography.labelMedium,
                    color = MetroRed
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = buildState.errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MetroWhite
                )
            }
        }

        // Completed Artifact Live Tile
        val builtPackage = buildState.lastBuiltPackage
        AnimatedVisibility(visible = builtPackage != null && buildState.stage == PipelineStage.COMPLETED) {
            if (builtPackage != null) {
                MetroTileSurface(
                    accentBarColor = MetroGreenBright,
                    borderColor = MetroGreenBright,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MetroGreenBright,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "APPX PACKAGE READY",
                                style = MaterialTheme.typography.labelMedium,
                                color = MetroGreenBright
                            )
                            Text(
                                text = builtPackage.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MetroWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${DevicePortalService.formatBytes(builtPackage.sizeBytes)} • Run #${builtPackage.runId ?: "local"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MetroTextSecondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    MetroPrimaryButton(
                        text = stringResource(R.string.build_action_open_deploy),
                        icon = Icons.Filled.InstallMobile,
                        onClick = onNavigateToDeploy,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "build_goto_deploy_button"
                    )
                }
            }
        }

        // Secondary action strip: Inspect XAML/C# + Open GitHub Actions Run
        if (buildState.generatedCode != null || !buildState.activeRunHtmlUrl.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (buildState.generatedCode != null) {
                    MetroOutlineButton(
                        text = stringResource(R.string.build_action_view_code),
                        icon = Icons.Filled.Code,
                        onClick = { showCodeDialog = true },
                        modifier = Modifier.weight(1f),
                        testTag = "inspect_code_button"
                    )
                }
                val runUrl = buildState.activeRunHtmlUrl
                if (!runUrl.isNullOrBlank() && runUrl.startsWith("https://")) {
                    MetroOutlineButton(
                        text = stringResource(R.string.build_action_open_github),
                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(runUrl)))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "open_github_run_button"
                    )
                }
            }
        }

        // Live Step-by-Step Pipeline Terminal
        MetroTerminalLog(
            title = stringResource(R.string.build_terminal_title),
            emptyMessage = stringResource(R.string.build_terminal_empty),
            logs = buildState.logs,
            onClear = onClearLogs
        )

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showCodeDialog && buildState.generatedCode != null) {
        GeneratedCodeInspectorDialog(
            code = buildState.generatedCode,
            onDismiss = { showCodeDialog = false }
        )
    }
}

@Composable
private fun CompactPresetTile(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    Surface(
        modifier = modifier
            .testTag(testTag)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(0.dp),
        color = MetroSurface,
        border = BorderStroke(1.dp, MetroBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MetroBlue,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MetroWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GeneratedCodeInspectorDialog(
    code: GeneratedUwpCode,
    onDismiss: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current
    val activeContent = if (selectedTab == 0) code.mainPageXaml else code.mainPageXamlCs

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .background(MetroBlack, RoundedCornerShape(0.dp))
                .border(1.dp, MetroBlue, RoundedCornerShape(0.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MetroSurface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "GENERATED UWP SOURCE",
                        style = MaterialTheme.typography.labelMedium,
                        color = MetroBlue
                    )
                    Text(
                        text = "Namespace: ${code.namespaceUsed}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroTextSecondary
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetroOutlineButton(
                        text = stringResource(R.string.build_copy_code),
                        icon = Icons.Filled.ContentCopy,
                        onClick = { clipboard.setText(AnnotatedString(activeContent)) },
                        testTag = "copy_code_button"
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_dialog),
                            tint = MetroWhite
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                CodeTabButton(
                    title = "MainPage.xaml",
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    modifier = Modifier.weight(1f)
                )
                CodeTabButton(
                    title = "MainPage.xaml.cs",
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    modifier = Modifier.weight(1f)
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MetroSurfaceSubtle)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Text(
                    text = activeContent,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MetroMonoFamily),
                    color = MetroWhite
                )
            }
        }
    }
}

@Composable
private fun CodeTabButton(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(if (selected) MetroBlue else MetroSurfaceElevated)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MetroWhite else MetroTextSecondary
        )
    }
}
