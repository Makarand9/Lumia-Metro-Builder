package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DevicePortalService
import com.example.model.AppSettings
import com.example.model.BuildUiState
import com.example.model.ChatMessage
import com.example.model.ChatRole
import com.example.model.PipelineStage
import com.example.ui.components.MetroOutlineButton
import com.example.ui.components.MetroPipelineStepper
import com.example.ui.components.MetroPivotHeader
import com.example.ui.components.MetroPrimaryButton
import com.example.ui.components.MetroTerminalLog
import com.example.ui.components.MetroTextField
import com.example.ui.components.MetroTileSurface
import com.example.ui.theme.MetroAmber
import com.example.ui.theme.MetroBlack
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroBorderStrong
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

@Composable
fun ChatScreen(
    buildState: BuildUiState,
    settings: AppSettings,
    onAppNameChange: (String) -> Unit,
    onComposerChange: (String) -> Unit,
    onSendChat: () -> Unit,
    onNewChat: () -> Unit,
    onApplyHereMapsPreset: () -> Unit,
    onApplyTelemetryPreset: () -> Unit,
    onApplyNotesPreset: () -> Unit,
    onBuildAppxOnGitHub: () -> Unit,
    onCancelPipeline: () -> Unit,
    onClearLogs: () -> Unit,
    onNavigateToPreview: () -> Unit,
    onNavigateToArtifacts: () -> Unit,
    onNavigateToDeploy: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var showLogConsole by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(buildState.messages.size) {
        if (buildState.messages.isNotEmpty()) {
            listState.animateScrollToItem(buildState.messages.lastIndex)
        }
    }

    LaunchedEffect(buildState.isCompilingGitHub, buildState.errorMessage) {
        if (buildState.isCompilingGitHub || !buildState.errorMessage.isNullOrBlank()) {
            showLogConsole = true
        }
    }

    val badgeColor = when {
        buildState.stage == PipelineStage.COMPLETED -> MetroGreenBright
        buildState.stage == PipelineStage.FAILED -> MetroRed
        buildState.isAnyWorkRunning -> MetroAmber
        buildState.artifacts != null -> MetroTeal
        settings.isGeminiReady -> MetroBlue
        else -> MetroAmber
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MetroBlack)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                MetroPivotHeader(
                    title = stringResource(R.string.chat_title),
                    subtitle = stringResource(R.string.chat_subtitle),
                    statusBadgeText = buildState.statusHeadline,
                    statusBadgeColor = badgeColor
                )
            }

            if (!settings.isGeminiReady) {
                item(key = "setup_banner") {
                    MetroTileSurface(
                        accentBarColor = MetroAmber,
                        borderColor = MetroAmber.copy(alpha = 0.6f),
                        contentPadding = PaddingValues(12.dp)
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
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Add Gemini API Key & GitHub PAT in Settings.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MetroTextSecondary
                                )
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
            }

            // Custom App Name + Live Package Identity Preview
            item(key = "app_name_tile") {
                MetroTileSurface(
                    accentBarColor = MetroTeal,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    MetroTextField(
                        label = stringResource(R.string.chat_app_name_label),
                        value = buildState.appName,
                        onValueChange = onAppNameChange,
                        placeholder = stringResource(R.string.chat_app_name_hint),
                        singleLine = true,
                        testTag = "app_name_input"
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ID: ${buildState.packageIdentity}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MetroMonoFamily),
                            color = MetroTeal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${buildState.safeAppName}_ARM.appx",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MetroMonoFamily),
                            color = MetroTextMuted
                        )
                    }
                }
            }

            // Quick-fill Presets (prominent on fresh chat, compact once chatting)
            item(key = "presets") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preset_here_osm_button")
                            .clickable(enabled = !buildState.isGeneratingHtml, onClick = onApplyHereMapsPreset),
                        shape = RoundedCornerShape(0.dp),
                        color = MetroSurface,
                        border = BorderStroke(1.dp, MetroTeal)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(MetroTeal),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Map,
                                    contentDescription = null,
                                    tint = MetroBlack,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.chat_preset_here_osm),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MetroWhite
                                )
                                Text(
                                    text = if (settings.hereMapsApiKey.isNotBlank()) {
                                        "Quick-fill • HERE Maps API Key linked"
                                    } else {
                                        "Quick-fill • Live Canvas Map + GPS + OLED Eco"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MetroTextSecondary
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = MetroTeal,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (buildState.messages.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CompactPresetTile(
                                icon = Icons.Filled.Memory,
                                label = stringResource(R.string.chat_preset_telemetry),
                                enabled = !buildState.isGeneratingHtml,
                                onClick = onApplyTelemetryPreset,
                                modifier = Modifier.weight(1f),
                                testTag = "preset_telemetry_button"
                            )
                            CompactPresetTile(
                                icon = Icons.Filled.Description,
                                label = stringResource(R.string.chat_preset_notes),
                                enabled = !buildState.isGeneratingHtml,
                                onClick = onApplyNotesPreset,
                                modifier = Modifier.weight(1f),
                                testTag = "preset_notes_button"
                            )
                        }
                    }
                }
            }

            // Empty Welcome State OR Multi-Turn Chat Messages
            if (buildState.messages.isEmpty()) {
                item(key = "empty_chat") {
                    MetroTileSurface(
                        accentBarColor = MetroBlue,
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.chat_empty_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MetroWhite
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.chat_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MetroTextSecondary
                        )
                    }
                }
            } else {
                items(buildState.messages, key = { it.id }) { msg ->
                    ChatMessageTile(
                        message = msg,
                        hasArtifacts = buildState.artifacts != null,
                        onOpenPreview = onNavigateToPreview,
                        onOpenArtifacts = onNavigateToArtifacts
                    )
                }
            }

            // Active Build Action Bar when an app has been generated
            if (buildState.artifacts != null) {
                item(key = "build_actions_tile") {
                    MetroTileSurface(
                        accentBarColor = MetroBlue,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetroOutlineButton(
                                text = stringResource(R.string.chat_action_preview),
                                icon = Icons.Filled.PlayArrow,
                                onClick = onNavigateToPreview,
                                borderColor = MetroTeal,
                                contentColor = MetroTeal,
                                modifier = Modifier.weight(1f),
                                testTag = "chat_open_preview_button"
                            )
                            MetroOutlineButton(
                                text = stringResource(R.string.chat_action_artifacts),
                                icon = Icons.Filled.Code,
                                onClick = onNavigateToArtifacts,
                                modifier = Modifier.weight(1f),
                                testTag = "chat_open_artifacts_button"
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        if (!buildState.isCompilingGitHub) {
                            MetroPrimaryButton(
                                text = stringResource(R.string.chat_action_build_appx),
                                icon = Icons.Filled.Build,
                                enabled = !buildState.isGeneratingHtml,
                                onClick = onBuildAppxOnGitHub,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "generate_build_button"
                            )
                        } else {
                            MetroPrimaryButton(
                                text = stringResource(R.string.chat_action_cancel),
                                icon = Icons.Filled.Stop,
                                containerColor = MetroRed,
                                onClick = onCancelPipeline,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "cancel_build_button"
                            )
                        }
                    }
                }
            }

            // Active Progress Indicator + 4-Step Pipeline Stepper
            if (buildState.isAnyWorkRunning || buildState.stage != PipelineStage.IDLE) {
                item(key = "pipeline_status") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (buildState.isAnyWorkRunning) {
                            LinearProgressIndicator(
                                color = if (buildState.isGeneratingHtml) MetroTeal else MetroBlue,
                                trackColor = MetroBorder,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                            )
                        }
                        if (buildState.stage == PipelineStage.BUILDING_ACTIONS && buildState.pollAttempt > 0) {
                            Text(
                                text = "Polling GitHub Actions every 10s • Check #${buildState.pollAttempt}" +
                                    (buildState.activeRunId?.let { " • Run #$it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MetroAmber
                            )
                        }
                        MetroPipelineStepper(stage = buildState.stage)
                    }
                }
            }

            // Error Tile
            if (!buildState.errorMessage.isNullOrBlank()) {
                item(key = "error_tile") {
                    MetroTileSurface(
                        accentBarColor = MetroRed,
                        borderColor = MetroRed,
                        backgroundColor = MetroRedDark,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Text(
                            text = "PIPELINE ERROR",
                            style = MaterialTheme.typography.labelMedium,
                            color = MetroRed
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = buildState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MetroWhite
                        )
                    }
                }
            }

            // Built .APPX Ready Tile
            val builtPkg = buildState.lastBuiltPackage
            if (builtPkg != null && buildState.stage == PipelineStage.COMPLETED) {
                item(key = "built_ready_tile") {
                    MetroTileSurface(
                        accentBarColor = MetroGreenBright,
                        borderColor = MetroGreenBright,
                        contentPadding = PaddingValues(12.dp)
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
                                    text = builtPkg.fileName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MetroWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${DevicePortalService.formatBytes(builtPkg.sizeBytes)} • ${builtPkg.dependencyPaths.size} dep(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MetroTextSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetroPrimaryButton(
                                text = stringResource(R.string.chat_action_open_deploy),
                                icon = Icons.Filled.InstallMobile,
                                onClick = onNavigateToDeploy,
                                modifier = Modifier.weight(1f),
                                testTag = "build_goto_deploy_button"
                            )
                            val runUrl = buildState.activeRunHtmlUrl
                            if (!runUrl.isNullOrBlank() && runUrl.startsWith("https://")) {
                                MetroOutlineButton(
                                    text = stringResource(R.string.chat_action_open_github),
                                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(runUrl)))
                                        }
                                    },
                                    testTag = "open_github_run_button"
                                )
                            }
                        }
                    }
                }
            }

            // Collapsible Live Pipeline Log
            item(key = "live_log_toggle") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MetroSurface)
                            .border(1.dp, MetroBorder)
                            .clickable { showLogConsole = !showLogConsole }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Terminal,
                                contentDescription = null,
                                tint = MetroBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${stringResource(R.string.build_terminal_title)} (${buildState.logs.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MetroWhite
                            )
                        }
                        Text(
                            text = if (showLogConsole) "HIDE" else "SHOW",
                            style = MaterialTheme.typography.labelSmall,
                            color = MetroBlue
                        )
                    }
                    AnimatedVisibility(visible = showLogConsole) {
                        MetroTerminalLog(
                            title = stringResource(R.string.build_terminal_title),
                            emptyMessage = stringResource(R.string.build_terminal_empty),
                            logs = buildState.logs,
                            onClear = onClearLogs
                        )
                    }
                }
            }
        }

        // Sticky Metro Chat Composer Bar
        HorizontalDivider(thickness = 1.dp, color = MetroBorder)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MetroSurface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (buildState.messages.isNotEmpty()) {
                IconButton(
                    onClick = onNewChat,
                    enabled = !buildState.isGeneratingHtml,
                    modifier = Modifier
                        .size(48.dp)
                        .background(MetroSurfaceElevated)
                        .border(1.dp, MetroBorderStrong)
                        .testTag("chat_new_session_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.cd_new_chat),
                        tint = MetroTextSecondary
                    )
                }
            }

            OutlinedTextField(
                value = buildState.composerInput,
                onValueChange = onComposerChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.chat_prompt_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MetroTextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(0.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MetroWhite),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MetroSurfaceSubtle,
                    unfocusedContainerColor = MetroSurfaceSubtle,
                    focusedBorderColor = MetroBlue,
                    unfocusedBorderColor = MetroBorderStrong,
                    cursorColor = MetroBlue,
                    focusedTextColor = MetroWhite,
                    unfocusedTextColor = MetroWhite
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("build_prompt_input")
            )

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        if (!buildState.isGeneratingHtml && buildState.composerInput.isNotBlank()) {
                            MetroBlue
                        } else {
                            MetroBorder
                        }
                    )
                    .testTag("chat_send_button")
                    .clickable(
                        enabled = !buildState.isGeneratingHtml && buildState.composerInput.isNotBlank(),
                        onClick = onSendChat
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.chat_send_button),
                    tint = MetroWhite,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatMessageTile(
    message: ChatMessage,
    hasArtifacts: Boolean,
    onOpenPreview: () -> Unit,
    onOpenArtifacts: () -> Unit
) {
    val isUser = message.role == ChatRole.USER
    val accentColor = when {
        message.isError -> MetroRed
        isUser -> MetroBlue
        else -> MetroTeal
    }

    MetroTileSurface(
        accentBarColor = accentColor,
        borderColor = if (message.isError) MetroRed else MetroBorder,
        backgroundColor = when {
            message.isError -> MetroRedDark
            isUser -> MetroSurfaceElevated
            else -> MetroSurface
        },
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isUser) "YOU" else "GEMINI • ${message.modelUsed ?: "METRO AI"}",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor
            )
            Text(
                text = message.timestamp,
                style = MaterialTheme.typography.labelSmall,
                color = MetroTextMuted
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MetroWhite
        )
        if (!isUser && !message.isError && hasArtifacts && message.htmlSizeChars != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "index.html • ${message.htmlSizeChars} chars",
                    style = MaterialTheme.typography.bodySmall,
                    color = MetroTextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "PREVIEW",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetroTeal,
                        modifier = Modifier
                            .border(1.dp, MetroTeal)
                            .clickable(onClick = onOpenPreview)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Text(
                        text = "CODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MetroBlue,
                        modifier = Modifier
                            .border(1.dp, MetroBlue)
                            .clickable(onClick = onOpenArtifacts)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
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
