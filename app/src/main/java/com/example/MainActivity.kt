package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.MetroTab
import com.example.ui.screens.BuildScreen
import com.example.ui.screens.DeployScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.LumiaMetroTheme
import com.example.ui.theme.MetroBlack
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite
import com.example.viewmodel.MetroBuilderViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK)
        )
        setContent {
            LumiaMetroTheme {
                LumiaMetroBuilderApp()
            }
        }
    }
}

private data class MetroNavItem(
    val tab: MetroTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun LumiaMetroBuilderApp(
    viewModel: MetroBuilderViewModel = viewModel()
) {
    var currentTab by rememberSaveable { mutableStateOf(MetroTab.BUILD) }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val savedBanner by viewModel.settingsSavedBanner.collectAsStateWithLifecycle()
    val buildState by viewModel.buildState.collectAsStateWithLifecycle()
    val deployState by viewModel.deployState.collectAsStateWithLifecycle()

    BackHandler(enabled = currentTab != MetroTab.BUILD) {
        currentTab = MetroTab.BUILD
    }

    val navItems = listOf(
        MetroNavItem(
            tab = MetroTab.BUILD,
            labelRes = R.string.nav_build,
            selectedIcon = Icons.Filled.Build,
            unselectedIcon = Icons.Outlined.Build,
            testTag = "nav_tab_build"
        ),
        MetroNavItem(
            tab = MetroTab.DEPLOY,
            labelRes = R.string.nav_deploy,
            selectedIcon = Icons.Filled.InstallMobile,
            unselectedIcon = Icons.Outlined.InstallMobile,
            testTag = "nav_tab_deploy"
        ),
        MetroNavItem(
            tab = MetroTab.SETTINGS,
            labelRes = R.string.nav_settings,
            selectedIcon = Icons.Filled.Tune,
            unselectedIcon = Icons.Outlined.Tune,
            testTag = "nav_tab_settings"
        )
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MetroBlack)
    ) {
        val isExpanded = maxWidth >= 700.dp

        if (isExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MetroBlack)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                MetroNavigationRail(
                    items = navItems,
                    currentTab = currentTab,
                    onSelectTab = { currentTab = it }
                )
                VerticalDivider(thickness = 1.dp, color = MetroBorder)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    TabContentHost(
                        currentTab = currentTab,
                        settings = settings,
                        savedBanner = savedBanner,
                        buildState = buildState,
                        deployState = deployState,
                        viewModel = viewModel,
                        onNavigateTab = { currentTab = it },
                        modifier = Modifier.widthIn(max = 820.dp)
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = MetroBlack,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    MetroBottomNavigationBar(
                        items = navItems,
                        currentTab = currentTab,
                        onSelectTab = { currentTab = it }
                    )
                }
            ) { innerPadding ->
                TabContentHost(
                    currentTab = currentTab,
                    settings = settings,
                    savedBanner = savedBanner,
                    buildState = buildState,
                    deployState = deployState,
                    viewModel = viewModel,
                    onNavigateTab = { currentTab = it },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            }
        }
    }
}

@Composable
private fun TabContentHost(
    currentTab: MetroTab,
    settings: com.example.model.AppSettings,
    savedBanner: Boolean,
    buildState: com.example.model.BuildUiState,
    deployState: com.example.model.DeployUiState,
    viewModel: MetroBuilderViewModel,
    onNavigateTab: (MetroTab) -> Unit,
    modifier: Modifier = Modifier
) {
    when (currentTab) {
        MetroTab.BUILD -> BuildScreen(
            buildState = buildState,
            settings = settings,
            onPromptChange = viewModel::updatePrompt,
            onApplyHereMapsPreset = viewModel::applyHereMapsOsmPreset,
            onApplyTelemetryPreset = viewModel::applyTelemetryPreset,
            onApplyNotesPreset = viewModel::applyMarkdownNotesPreset,
            onStartBuild = viewModel::startBuildPipeline,
            onCancelBuild = viewModel::cancelBuildPipeline,
            onClearLogs = viewModel::clearBuildLogs,
            onNavigateToDeploy = { onNavigateTab(MetroTab.DEPLOY) },
            onNavigateToSettings = { onNavigateTab(MetroTab.SETTINGS) },
            modifier = modifier
        )

        MetroTab.DEPLOY -> DeployScreen(
            deployState = deployState,
            settings = settings,
            onTestConnection = viewModel::testLumiaConnection,
            onRefreshApps = viewModel::refreshInstalledApps,
            onSelectPackage = viewModel::selectPackage,
            onDeletePackage = viewModel::deletePackage,
            onImportLocalPackage = viewModel::importLocalAppx,
            onInstallSelected = viewModel::installSelectedPackage,
            onLaunchApp = viewModel::launchInstalledApp,
            onClearLogs = viewModel::clearDeployLogs,
            modifier = modifier
        )

        MetroTab.SETTINGS -> SettingsScreen(
            settings = settings,
            showSavedBanner = savedBanner,
            onSaveSettings = viewModel::saveSettings,
            onResetDefaults = viewModel::resetSettingsToDefaults,
            onDismissSavedBanner = viewModel::clearSavedBanner,
            modifier = modifier
        )
    }
}

@Composable
private fun MetroBottomNavigationBar(
    items: List<MetroNavItem>,
    currentTab: MetroTab,
    onSelectTab: (MetroTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MetroSurface)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 1.dp, color = MetroBorder)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            items.forEach { item ->
                val selected = item.tab == currentTab
                val label = stringResource(item.labelRes)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag(item.testTag)
                        .clickable { onSelectTab(item.tab) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(if (selected) MetroBlue else MetroSurface)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = label,
                            tint = if (selected) MetroBlue else MetroTextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = label.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MetroWhite else MetroTextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetroNavigationRail(
    items: List<MetroNavItem>,
    currentTab: MetroTab,
    onSelectTab: (MetroTab) -> Unit
) {
    Column(
        modifier = Modifier
            .width(96.dp)
            .fillMaxHeight()
            .background(MetroSurface)
            .padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { item ->
            val selected = item.tab == currentTab
            val label = stringResource(item.labelRes)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .testTag(item.testTag)
                    .clickable { onSelectTab(item.tab) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(if (selected) MetroBlue else MetroSurface)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = label,
                        tint = if (selected) MetroBlue else MetroTextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MetroWhite else MetroTextSecondary
                    )
                }
            }
        }
    }
}
