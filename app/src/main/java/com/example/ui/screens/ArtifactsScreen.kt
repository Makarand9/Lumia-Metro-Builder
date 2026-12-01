package com.example.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BuildUiState
import com.example.ui.components.MetroOutlineButton
import com.example.ui.components.MetroPivotHeader
import com.example.ui.components.MetroPrimaryButton
import com.example.ui.components.MetroTileSurface
import com.example.ui.theme.MetroBlack
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroGreenBright
import com.example.ui.theme.MetroMonoFamily
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroSurfaceElevated
import com.example.ui.theme.MetroSurfaceSubtle
import com.example.ui.theme.MetroTeal
import com.example.ui.theme.MetroTextMuted
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite
import kotlinx.coroutines.delay

private data class ArtifactTabItem(
    val shortLabel: String,
    val filePath: String,
    val content: String
)

@Composable
fun ArtifactsScreen(
    buildState: BuildUiState,
    onNavigateToChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var justCopied by remember { mutableStateOf(false) }

    LaunchedEffect(justCopied) {
        if (justCopied) {
            delay(1_800L)
            justCopied = false
        }
    }

    val artifacts = buildState.artifacts

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MetroBlack)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MetroPivotHeader(
            title = stringResource(R.string.artifacts_title),
            subtitle = stringResource(R.string.artifacts_subtitle),
            statusBadgeText = artifacts?.packageIdentity ?: "NO ARTIFACTS",
            statusBadgeColor = if (artifacts != null) MetroTeal else MetroTextMuted
        )

        if (artifacts == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                MetroTileSurface(
                    accentBarColor = MetroBlue,
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Code,
                            contentDescription = null,
                            tint = MetroTeal,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = stringResource(R.string.artifacts_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MetroWhite
                        )
                        Text(
                            text = stringResource(R.string.artifacts_empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MetroTextSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        MetroPrimaryButton(
                            text = stringResource(R.string.preview_go_chat),
                            icon = Icons.Filled.Chat,
                            onClick = onNavigateToChat,
                            testTag = "artifacts_goto_chat_button"
                        )
                    }
                }
            }
        } else {
            val files = listOf(
                ArtifactTabItem(
                    shortLabel = "index.html",
                    filePath = "index.html",
                    content = artifacts.indexHtml
                ),
                ArtifactTabItem(
                    shortLabel = "MainPage.xaml",
                    filePath = "uwp-template/MainPage.xaml",
                    content = artifacts.mainPageXaml
                ),
                ArtifactTabItem(
                    shortLabel = "MainPage.cs",
                    filePath = "uwp-template/MainPage.xaml.cs",
                    content = artifacts.mainPageXamlCs
                ),
                ArtifactTabItem(
                    shortLabel = "Manifest",
                    filePath = "uwp-template/Package.appxmanifest",
                    content = artifacts.packageAppxManifest
                )
            )
            val activeFile = files[selectedTab.coerceIn(0, files.lastIndex)]

            // 4-File Sharp Metro Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                files.forEachIndexed { idx, item ->
                    val isSelected = idx == selectedTab
                    Box(
                        modifier = Modifier
                            .background(if (isSelected) MetroBlue else MetroSurface)
                            .border(1.dp, if (isSelected) MetroBlue else MetroBorder)
                            .testTag("artifact_tab_${item.shortLabel}")
                            .clickable {
                                selectedTab = idx
                                justCopied = false
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) MetroWhite else MetroTextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Active File Metadata + One-Tap Copy Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MetroSurface)
                    .border(1.dp, MetroBorder)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeFile.filePath,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MetroMonoFamily),
                        color = MetroTeal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val lineCount = activeFile.content.count { it == '\n' } + 1
                    Text(
                        text = "$lineCount lines • ${activeFile.content.length} chars • ${artifacts.appName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                MetroOutlineButton(
                    text = if (justCopied) stringResource(R.string.artifacts_copied) else stringResource(R.string.artifacts_copy),
                    icon = if (justCopied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                    borderColor = if (justCopied) MetroGreenBright else MetroBlue,
                    contentColor = if (justCopied) MetroGreenBright else MetroWhite,
                    onClick = {
                        clipboard.setText(AnnotatedString(activeFile.content))
                        justCopied = true
                    },
                    testTag = "artifact_copy_button"
                )
            }

            // Scrollable Monospace Code Viewer
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MetroSurfaceSubtle)
                    .border(1.dp, MetroBorder)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = activeFile.content,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MetroMonoFamily),
                    color = MetroWhite
                )
            }
        }
    }
}
