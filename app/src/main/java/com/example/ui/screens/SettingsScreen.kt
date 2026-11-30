package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppSettings
import com.example.ui.components.MetroOutlineButton
import com.example.ui.components.MetroPivotHeader
import com.example.ui.components.MetroPrimaryButton
import com.example.ui.components.MetroSectionHeader
import com.example.ui.components.MetroTextField
import com.example.ui.components.MetroTileSurface
import com.example.ui.theme.MetroAmber
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroGreenBright
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroTextMuted
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(
    settings: AppSettings,
    showSavedBanner: Boolean,
    onSaveSettings: (AppSettings) -> Unit,
    onResetDefaults: () -> Unit,
    onDismissSavedBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    var geminiApiKey by rememberSaveable(settings) { mutableStateOf(settings.geminiApiKey) }
    var geminiModel by rememberSaveable(settings) { mutableStateOf(settings.geminiModel) }
    var githubToken by rememberSaveable(settings) { mutableStateOf(settings.githubToken) }
    var githubOwner by rememberSaveable(settings) { mutableStateOf(settings.githubOwner) }
    var githubRepo by rememberSaveable(settings) { mutableStateOf(settings.githubRepo) }
    var devicePortalUrl by rememberSaveable(settings) { mutableStateOf(settings.devicePortalUrl) }
    var devicePortalUsername by rememberSaveable(settings) { mutableStateOf(settings.devicePortalUsername) }
    var devicePortalPassword by rememberSaveable(settings) { mutableStateOf(settings.devicePortalPassword) }
    var hereMapsApiKey by rememberSaveable(settings) { mutableStateOf(settings.hereMapsApiKey) }

    LaunchedEffect(showSavedBanner) {
        if (showSavedBanner) {
            delay(3_000L)
            onDismissSavedBanner()
        }
    }

    val statusText = if (settings.isBuildReady) "PIPELINE READY" else "SETUP NEEDED"
    val statusColor = if (settings.isBuildReady) MetroGreenBright else MetroAmber

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        MetroPivotHeader(
            title = stringResource(R.string.settings_title),
            subtitle = stringResource(R.string.settings_subtitle),
            statusBadgeText = statusText,
            statusBadgeColor = statusColor
        )

        // Readiness Live Tiles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ReadinessTile(
                label = "GEMINI KEY",
                ready = geminiApiKey.isNotBlank(),
                modifier = Modifier.weight(1f)
            )
            ReadinessTile(
                label = "GITHUB PAT",
                ready = githubToken.isNotBlank(),
                modifier = Modifier.weight(1f)
            )
            ReadinessTile(
                label = "HERE MAPS",
                ready = hereMapsApiKey.isNotBlank(),
                optional = true,
                modifier = Modifier.weight(1f)
            )
        }

        AnimatedVisibility(visible = showSavedBanner) {
            MetroTileSurface(
                accentBarColor = MetroGreenBright,
                borderColor = MetroGreenBright,
                contentPadding = PaddingValues(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MetroGreenBright,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_saved_banner),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MetroWhite
                    )
                }
            }
        }

        // Section 1: AI & Maps Keys
        MetroSectionHeader(title = stringResource(R.string.settings_section_ai))
        MetroTileSurface(
            accentBarColor = MetroBlue,
            contentPadding = PaddingValues(14.dp)
        ) {
            MetroTextField(
                label = stringResource(R.string.settings_gemini_key_label),
                value = geminiApiKey,
                onValueChange = { geminiApiKey = it },
                placeholder = stringResource(R.string.settings_gemini_key_hint),
                isPassword = true,
                monospace = true,
                testTag = "gemini_api_key_input"
            )
            Spacer(modifier = Modifier.height(14.dp))
            MetroTextField(
                label = stringResource(R.string.settings_gemini_model_label),
                value = geminiModel,
                onValueChange = { geminiModel = it },
                placeholder = stringResource(R.string.settings_gemini_model_hint),
                monospace = true,
                testTag = "gemini_model_input"
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AppSettings.AVAILABLE_GEMINI_MODELS.forEach { presetModel ->
                    val isSelected = geminiModel.trim().equals(presetModel, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                if (isSelected) MetroBlue else MetroSurface,
                                RoundedCornerShape(0.dp)
                            )
                            .border(
                                1.dp,
                                if (isSelected) MetroBlue else MetroBorder,
                                RoundedCornerShape(0.dp)
                            )
                            .testTag("model_preset_$presetModel")
                            .clickable { geminiModel = presetModel }
                            .padding(horizontal = 6.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = presetModel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) MetroWhite else MetroTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            MetroTextField(
                label = stringResource(R.string.settings_here_key_label),
                value = hereMapsApiKey,
                onValueChange = { hereMapsApiKey = it },
                placeholder = stringResource(R.string.settings_here_key_hint),
                isPassword = true,
                monospace = true,
                testTag = "here_maps_key_input"
            )
        }

        // Section 2: GitHub Cloud Compiler
        MetroSectionHeader(title = stringResource(R.string.settings_section_github))
        MetroTileSurface(
            accentBarColor = MetroBlue,
            contentPadding = PaddingValues(14.dp)
        ) {
            MetroTextField(
                label = stringResource(R.string.settings_github_token_label),
                value = githubToken,
                onValueChange = { githubToken = it },
                placeholder = stringResource(R.string.settings_github_token_hint),
                isPassword = true,
                monospace = true,
                testTag = "github_token_input"
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetroTextField(
                    label = stringResource(R.string.settings_github_owner_label),
                    value = githubOwner,
                    onValueChange = { githubOwner = it },
                    placeholder = AppSettings.DEFAULT_GITHUB_OWNER,
                    monospace = true,
                    modifier = Modifier.weight(1f),
                    testTag = "github_owner_input"
                )
                MetroTextField(
                    label = stringResource(R.string.settings_github_repo_label),
                    value = githubRepo,
                    onValueChange = { githubRepo = it },
                    placeholder = AppSettings.DEFAULT_GITHUB_REPO,
                    monospace = true,
                    modifier = Modifier.weight(1f),
                    testTag = "github_repo_input"
                )
            }
        }

        // Section 3: Lumia Device Portal
        MetroSectionHeader(title = stringResource(R.string.settings_section_portal))
        MetroTileSurface(
            accentBarColor = MetroBlue,
            contentPadding = PaddingValues(14.dp)
        ) {
            MetroTextField(
                label = stringResource(R.string.settings_portal_url_label),
                value = devicePortalUrl,
                onValueChange = { devicePortalUrl = it },
                placeholder = AppSettings.DEFAULT_PORTAL_URL,
                monospace = true,
                keyboardType = KeyboardType.Uri,
                testTag = "portal_url_input"
            )
            Spacer(modifier = Modifier.height(14.dp))
            MetroTextField(
                label = stringResource(R.string.settings_portal_user_label),
                value = devicePortalUsername,
                onValueChange = { devicePortalUsername = it },
                placeholder = "Optional Basic Auth username",
                testTag = "portal_username_input"
            )
            Spacer(modifier = Modifier.height(14.dp))
            MetroTextField(
                label = stringResource(R.string.settings_portal_pass_label),
                value = devicePortalPassword,
                onValueChange = { devicePortalPassword = it },
                placeholder = "Optional Basic Auth password",
                isPassword = true,
                testTag = "portal_password_input"
            )
        }

        // Save / Reset Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetroPrimaryButton(
                text = stringResource(R.string.settings_save_button),
                icon = Icons.Filled.Save,
                onClick = {
                    onSaveSettings(
                        AppSettings(
                            geminiApiKey = geminiApiKey,
                            geminiModel = geminiModel,
                            githubToken = githubToken,
                            githubOwner = githubOwner,
                            githubRepo = githubRepo,
                            devicePortalUrl = devicePortalUrl,
                            devicePortalUsername = devicePortalUsername,
                            devicePortalPassword = devicePortalPassword,
                            hereMapsApiKey = hereMapsApiKey
                        )
                    )
                },
                modifier = Modifier.weight(1.4f),
                testTag = "save_settings_button"
            )
            MetroOutlineButton(
                text = stringResource(R.string.settings_reset_button),
                icon = Icons.Filled.RestartAlt,
                onClick = onResetDefaults,
                modifier = Modifier.weight(1f),
                testTag = "reset_settings_button"
            )
        }

        // Local Privacy Footer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MetroSurface, RoundedCornerShape(0.dp))
                .border(1.dp, MetroBorder, RoundedCornerShape(0.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MetroTextMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.settings_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MetroTextSecondary
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun ReadinessTile(
    label: String,
    ready: Boolean,
    modifier: Modifier = Modifier,
    optional: Boolean = false
) {
    val indicatorColor = when {
        ready -> MetroGreenBright
        optional -> MetroTextMuted
        else -> MetroAmber
    }
    Column(
        modifier = modifier
            .background(MetroSurface, RoundedCornerShape(0.dp))
            .border(1.dp, if (ready) MetroGreenBright.copy(alpha = 0.6f) else MetroBorder, RoundedCornerShape(0.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MetroTextSecondary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = when {
                ready -> "SET"
                optional -> "OPTIONAL"
                else -> "MISSING"
            },
            style = MaterialTheme.typography.labelMedium,
            color = indicatorColor
        )
    }
}
