package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DevicePortalService
import com.example.data.GeminiUwpService
import com.example.data.GitHubCompilerService
import com.example.data.SettingsRepository
import com.example.model.AppSettings
import com.example.model.BuildUiState
import com.example.model.BuiltPackage
import com.example.model.DeployStage
import com.example.model.DeployUiState
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PipelineStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class MetroBuilderViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val geminiService = GeminiUwpService()
    private val gitHubService = GitHubCompilerService(application)
    private val portalService = DevicePortalService(application)

    private val logIdCounter = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _settings = MutableStateFlow(settingsRepo.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _settingsSavedBanner = MutableStateFlow(false)
    val settingsSavedBanner: StateFlow<Boolean> = _settingsSavedBanner.asStateFlow()

    private val _buildState = MutableStateFlow(BuildUiState())
    val buildState: StateFlow<BuildUiState> = _buildState.asStateFlow()

    private val _deployState = MutableStateFlow(
        DeployUiState(
            packages = settingsRepo.loadBuiltPackages(),
            selectedPackageId = settingsRepo.loadBuiltPackages().firstOrNull()?.id
        )
    )
    val deployState: StateFlow<DeployUiState> = _deployState.asStateFlow()

    private var activeBuildJob: Job? = null
    private var activeDeployJob: Job? = null

    fun saveSettings(updated: AppSettings) {
        settingsRepo.saveSettings(updated)
        _settings.value = settingsRepo.loadSettings()
        _settingsSavedBanner.value = true
    }

    fun clearSavedBanner() {
        _settingsSavedBanner.value = false
    }

    fun resetSettingsToDefaults() {
        val current = _settings.value
        val reset = AppSettings(
            geminiApiKey = current.geminiApiKey,
            geminiModel = AppSettings.DEFAULT_GEMINI_MODEL,
            githubToken = current.githubToken,
            githubOwner = AppSettings.DEFAULT_GITHUB_OWNER,
            githubRepo = AppSettings.DEFAULT_GITHUB_REPO,
            devicePortalUrl = AppSettings.DEFAULT_PORTAL_URL,
            devicePortalUsername = "",
            devicePortalPassword = "",
            hereMapsApiKey = current.hereMapsApiKey
        )
        saveSettings(reset)
    }

    fun updatePrompt(newPrompt: String) {
        _buildState.update { it.copy(prompt = newPrompt, errorMessage = null) }
    }

    fun applyHereMapsOsmPreset() {
        updatePrompt(PRESET_HERE_OSM_POWER_SAVING)
    }

    fun applyTelemetryPreset() {
        updatePrompt(PRESET_LUMIA_TELEMETRY)
    }

    fun applyMarkdownNotesPreset() {
        updatePrompt(PRESET_METRO_NOTES)
    }

    fun clearBuildLogs() {
        _buildState.update { it.copy(logs = emptyList()) }
    }

    fun clearDeployLogs() {
        _deployState.update { it.copy(logs = emptyList()) }
    }

    fun cancelBuildPipeline() {
        activeBuildJob?.cancel()
        activeBuildJob = null
        appendBuildLog("ABORT", "Build pipeline cancelled by user.", LogLevel.WARNING)
        _buildState.update {
            it.copy(
                isRunning = false,
                stage = PipelineStage.IDLE,
                statusHeadline = "ABORTED"
            )
        }
    }

    fun startBuildPipeline() {
        if (_buildState.value.isRunning) return

        val currentSettings = _settings.value
        val userPrompt = _buildState.value.prompt.trim()

        if (userPrompt.isBlank()) {
            _buildState.update {
                it.copy(errorMessage = "Describe the Windows Phone app you want to build first.")
            }
            return
        }
        if (currentSettings.geminiApiKey.isBlank()) {
            _buildState.update {
                it.copy(errorMessage = "Gemini API Key is not set. Add it in the Settings tab.")
            }
            return
        }
        if (currentSettings.githubToken.isBlank()) {
            _buildState.update {
                it.copy(errorMessage = "GitHub Token (github_pat_…) is not set. Add it in the Settings tab.")
            }
            return
        }

        activeBuildJob?.cancel()
        activeBuildJob = viewModelScope.launch {
            _buildState.update {
                it.copy(
                    isRunning = true,
                    stage = PipelineStage.INSPECTING_REPO,
                    statusHeadline = "INITIALIZING PIPELINE",
                    pollAttempt = 0,
                    activeRunId = null,
                    activeRunHtmlUrl = null,
                    errorMessage = null,
                    logs = emptyList()
                )
            }

            try {
                val repoSlug = "${currentSettings.githubOwner}/${currentSettings.githubRepo}"
                appendBuildLog("INIT", "Target repository: $repoSlug", LogLevel.STEP)

                // Step 0: Detect UWP x:Class namespace from existing repo template
                appendBuildLog("REPO", "Checking ${GitHubCompilerService.XAML_PATH} for UWP namespace…", LogLevel.INFO)
                val targetNamespace = gitHubService.detectTemplateNamespace(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo
                )
                appendBuildLog("REPO", "Matched UWP namespace: $targetNamespace", LogLevel.SUCCESS)

                // Step 1: Gemini UWP Code Generation
                val activeModel = currentSettings.geminiModel.trim()
                    .ifBlank { AppSettings.DEFAULT_GEMINI_MODEL }
                _buildState.update {
                    it.copy(
                        stage = PipelineStage.GENERATING_CODE,
                        statusHeadline = "CALLING ${activeModel.uppercase()}"
                    )
                }
                val hasHereKey = currentSettings.hereMapsApiKey.isNotBlank()
                appendBuildLog(
                    "STEP 1/4",
                    "Requesting MainPage.xaml & MainPage.xaml.cs from $activeModel" +
                        if (hasHereKey) " (HERE Maps key attached)…" else "…",
                    LogLevel.STEP
                )

                val generated = geminiService.generateUwpApp(
                    apiKey = currentSettings.geminiApiKey,
                    userPrompt = userPrompt,
                    targetNamespace = targetNamespace,
                    hereMapsApiKey = currentSettings.hereMapsApiKey,
                    modelId = activeModel,
                    onModelFallback = { failedModel, httpCode, reason, nextModel ->
                        val causeLabel = if (httpCode == 503) "high demand" else "rate limit"
                        appendBuildLog(
                            "FALLBACK",
                            "$failedModel returned HTTP $httpCode ($causeLabel: ${reason.take(90)}). Retrying with $nextModel…",
                            LogLevel.WARNING
                        )
                        _buildState.update {
                            it.copy(statusHeadline = "RETRYING ${nextModel.uppercase()}")
                        }
                    }
                )

                _buildState.update { it.copy(generatedCode = generated) }
                appendBuildLog(
                    "GEMINI",
                    "Generated via ${generated.modelUsed}: MainPage.xaml (${generated.mainPageXaml.length} chars) & MainPage.xaml.cs (${generated.mainPageXamlCs.length} chars).",
                    LogLevel.SUCCESS
                )

                // Step 2: Commit MainPage.xaml & MainPage.xaml.cs via GitHub REST API
                _buildState.update {
                    it.copy(
                        stage = PipelineStage.COMMITTING_GITHUB,
                        statusHeadline = "COMMITTING TO GITHUB"
                    )
                }
                appendBuildLog("STEP 2/4", "Committing ${GitHubCompilerService.XAML_PATH} via GitHub REST API…", LogLevel.STEP)
                val xamlCommit = gitHubService.commitFile(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    repoPath = GitHubCompilerService.XAML_PATH,
                    content = generated.mainPageXaml,
                    commitMessage = "Lumia Metro Builder: update MainPage.xaml"
                )
                appendBuildLog(
                    "GITHUB",
                    "Committed MainPage.xaml (sha ${xamlCommit.commitSha.take(7)})",
                    LogLevel.SUCCESS
                )

                appendBuildLog("GITHUB", "Committing ${GitHubCompilerService.CS_PATH} via GitHub REST API…", LogLevel.INFO)
                val csCommit = gitHubService.commitFile(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    repoPath = GitHubCompilerService.CS_PATH,
                    content = generated.mainPageXamlCs,
                    commitMessage = "Lumia Metro Builder: update MainPage.xaml.cs"
                )
                appendBuildLog(
                    "GITHUB",
                    "Committed MainPage.xaml.cs (sha ${csCommit.commitSha.take(7)}). Triggering cloud build…",
                    LogLevel.SUCCESS
                )

                // Step 3: Poll GitHub Actions every 10 seconds until status == "completed"
                _buildState.update {
                    it.copy(
                        stage = PipelineStage.BUILDING_ACTIONS,
                        statusHeadline = "COMPILING UWP IN CLOUD"
                    )
                }
                appendBuildLog(
                    "STEP 3/4",
                    "Polling GitHub Actions runs?per_page=1 every 10s until completed…",
                    LogLevel.STEP
                )

                val completedRun = gitHubService.pollLatestWorkflowUntilCompleted(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    expectedHeadSha = csCommit.commitSha
                ) { attempt, run ->
                    _buildState.update {
                        it.copy(
                            pollAttempt = attempt,
                            activeRunId = run?.id,
                            activeRunHtmlUrl = run?.htmlUrl
                        )
                    }
                    if (run == null) {
                        appendBuildLog("POLL #$attempt", "Waiting for GitHub Actions workflow run to register…", LogLevel.INFO)
                    } else {
                        val shaShort = run.headSha.take(7)
                        appendBuildLog(
                            "POLL #$attempt",
                            "Run #${run.id} [${run.name}] • status=${run.status} • sha=$shaShort",
                            if (run.status == "completed") LogLevel.SUCCESS else LogLevel.INFO
                        )
                    }
                }

                if (!completedRun.conclusion.equals("success", ignoreCase = true)) {
                    throw IllegalStateException(
                        "GitHub Actions build #${completedRun.id} ended with conclusion=\"${completedRun.conclusion ?: "unknown"}\". Inspect the workflow log on GitHub."
                    )
                }

                appendBuildLog(
                    "COMPILE",
                    "Cloud MSBuild succeeded on Run #${completedRun.id}!",
                    LogLevel.SUCCESS
                )

                // Step 4: Download & Extract .appx artifact
                _buildState.update {
                    it.copy(
                        stage = PipelineStage.DOWNLOADING_ARTIFACT,
                        statusHeadline = "DOWNLOADING .APPX"
                    )
                }
                appendBuildLog("STEP 4/4", "Fetching build artifacts for Run #${completedRun.id}…", LogLevel.STEP)

                val builtPkg = gitHubService.downloadAndExtractAppxArtifact(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    runId = completedRun.id,
                    promptExcerpt = userPrompt
                ) { statusText ->
                    appendBuildLog("APPX", statusText, LogLevel.INFO)
                }

                registerBuiltPackage(builtPkg)

                val depNote = if (builtPkg.dependencyPaths.isNotEmpty()) {
                    " + ${builtPkg.dependencyPaths.size} dependency package(s)"
                } else {
                    ""
                }
                appendBuildLog(
                    "READY",
                    "Downloaded ${builtPkg.fileName} (${DevicePortalService.formatBytes(builtPkg.sizeBytes)})$depNote. Ready in Deploy tab!",
                    LogLevel.SUCCESS
                )

                _buildState.update {
                    it.copy(
                        isRunning = false,
                        stage = PipelineStage.COMPLETED,
                        statusHeadline = "BUILD READY (.APPX)",
                        lastBuiltPackage = builtPkg
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "Unexpected error during build pipeline."
                appendBuildLog("ERROR", message, LogLevel.ERROR)
                _buildState.update {
                    it.copy(
                        isRunning = false,
                        stage = PipelineStage.FAILED,
                        statusHeadline = "BUILD FAILED",
                        errorMessage = message
                    )
                }
            }
        }
    }

    fun selectPackage(packageId: String) {
        _deployState.update { it.copy(selectedPackageId = packageId, errorMessage = null) }
    }

    fun deletePackage(pkg: BuiltPackage) {
        runCatching {
            val file = File(pkg.filePath)
            if (file.exists()) file.delete()
        }
        val remaining = _deployState.value.packages.filterNot { it.id == pkg.id }
        settingsRepo.saveBuiltPackages(remaining)
        _deployState.update {
            it.copy(
                packages = remaining,
                selectedPackageId = if (it.selectedPackageId == pkg.id) {
                    remaining.firstOrNull()?.id
                } else {
                    it.selectedPackageId
                }
            )
        }
        appendDeployLog("LOCAL", "Removed local package ${pkg.fileName}.", LogLevel.INFO)
    }

    fun importLocalAppx(uri: Uri) {
        viewModelScope.launch {
            try {
                appendDeployLog("IMPORT", "Importing local .appx package via Storage Access Framework…", LogLevel.STEP)
                val imported = portalService.importLocalPackage(uri)
                registerBuiltPackage(imported)
                appendDeployLog(
                    "IMPORT",
                    "Imported ${imported.fileName} (${DevicePortalService.formatBytes(imported.sizeBytes)}).",
                    LogLevel.SUCCESS
                )
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to import .appx file."
                appendDeployLog("ERROR", msg, LogLevel.ERROR)
                _deployState.update { it.copy(errorMessage = msg) }
            }
        }
    }

    fun testLumiaConnection() {
        if (_deployState.value.isBusy) return
        val currentSettings = _settings.value

        activeDeployJob?.cancel()
        activeDeployJob = viewModelScope.launch {
            _deployState.update {
                it.copy(
                    isBusy = true,
                    stage = DeployStage.TESTING_CONNECTION,
                    connectionStatus = "CONNECTING…",
                    errorMessage = null
                )
            }
            appendDeployLog("PORTAL", "Probing ${currentSettings.devicePortalUrl}/api/os/info…", LogLevel.STEP)

            try {
                val info = portalService.testConnection(
                    portalUrl = currentSettings.devicePortalUrl,
                    username = currentSettings.devicePortalUsername,
                    password = currentSettings.devicePortalPassword
                )
                appendDeployLog(
                    "CONNECTED",
                    "${info.computerName} • ${info.osEdition} (${info.osVersion}) [${info.platform}]",
                    LogLevel.SUCCESS
                )
                _deployState.update {
                    it.copy(
                        isBusy = false,
                        stage = DeployStage.IDLE,
                        isConnected = true,
                        connectionStatus = "ONLINE • ${info.computerName.uppercase()}",
                        deviceInfo = info
                    )
                }
                refreshInstalledApps()
            } catch (e: Exception) {
                val msg = e.message ?: "Unable to reach Lumia Device Portal."
                appendDeployLog("OFFLINE", msg, LogLevel.ERROR)
                _deployState.update {
                    it.copy(
                        isBusy = false,
                        stage = DeployStage.FAILED,
                        isConnected = false,
                        connectionStatus = "UNREACHABLE",
                        deviceInfo = null,
                        errorMessage = msg
                    )
                }
            }
        }
    }

    fun refreshInstalledApps() {
        val currentSettings = _settings.value
        viewModelScope.launch {
            _deployState.update { it.copy(isLoadingApps = true) }
            try {
                val apps = portalService.listInstalledApps(
                    portalUrl = currentSettings.devicePortalUrl,
                    username = currentSettings.devicePortalUsername,
                    password = currentSettings.devicePortalPassword
                )
                _deployState.update { it.copy(installedApps = apps, isLoadingApps = false) }
                appendDeployLog("APPS", "Loaded ${apps.size} installed UWP packages from Lumia.", LogLevel.INFO)
            } catch (e: Exception) {
                _deployState.update { it.copy(isLoadingApps = false) }
                appendDeployLog("APPS", e.message ?: "Could not load installed packages.", LogLevel.WARNING)
            }
        }
    }

    fun installSelectedPackage() {
        if (_deployState.value.isBusy) return
        val pkg = _deployState.value.selectedPackage
        if (pkg == null) {
            _deployState.update { it.copy(errorMessage = "Select or import an .appx package first.") }
            return
        }

        val currentSettings = _settings.value
        activeDeployJob?.cancel()
        activeDeployJob = viewModelScope.launch {
            _deployState.update {
                it.copy(
                    isBusy = true,
                    stage = DeployStage.UPLOADING,
                    uploadProgress = 0f,
                    errorMessage = null
                )
            }
            appendDeployLog("DEPLOY", "Starting Wi-Fi sideload of ${pkg.fileName}…", LogLevel.STEP)

            try {
                portalService.installPackage(
                    portalUrl = currentSettings.devicePortalUrl,
                    username = currentSettings.devicePortalUsername,
                    password = currentSettings.devicePortalPassword,
                    pkg = pkg,
                    onUploadProgress = { progress ->
                        _deployState.update {
                            it.copy(
                                stage = if (progress >= 1f) DeployStage.INSTALLING else DeployStage.UPLOADING,
                                uploadProgress = progress
                            )
                        }
                    },
                    onStatusLog = { status ->
                        appendDeployLog("PORTAL", status, LogLevel.INFO)
                    }
                )
                appendDeployLog("INSTALLED", "${pkg.fileName} deployed to Lumia!", LogLevel.SUCCESS)
                _deployState.update {
                    it.copy(
                        isBusy = false,
                        stage = DeployStage.SUCCEEDED,
                        isConnected = true,
                        uploadProgress = 1f
                    )
                }
                refreshInstalledApps()
            } catch (e: Exception) {
                val msg = e.message ?: "Deployment to Lumia failed."
                appendDeployLog("FAILED", msg, LogLevel.ERROR)
                _deployState.update {
                    it.copy(
                        isBusy = false,
                        stage = DeployStage.FAILED,
                        errorMessage = msg
                    )
                }
            }
        }
    }

    fun launchInstalledApp(appName: String, packageRelativeId: String) {
        if (packageRelativeId.isBlank()) return
        val currentSettings = _settings.value
        viewModelScope.launch {
            try {
                appendDeployLog("LAUNCH", "Launching $appName on Lumia…", LogLevel.STEP)
                portalService.launchApp(
                    portalUrl = currentSettings.devicePortalUrl,
                    username = currentSettings.devicePortalUsername,
                    password = currentSettings.devicePortalPassword,
                    packageRelativeId = packageRelativeId
                )
                appendDeployLog("LAUNCH", "Sent launch command for $appName.", LogLevel.SUCCESS)
            } catch (e: Exception) {
                appendDeployLog("ERROR", e.message ?: "Launch failed.", LogLevel.ERROR)
            }
        }
    }

    private fun registerBuiltPackage(pkg: BuiltPackage) {
        val current = _deployState.value.packages.filterNot { it.id == pkg.id }
        val updated = listOf(pkg) + current
        settingsRepo.saveBuiltPackages(updated)
        _deployState.update {
            it.copy(
                packages = updated,
                selectedPackageId = pkg.id
            )
        }
    }

    private fun appendBuildLog(stageTag: String, message: String, level: LogLevel) {
        val entry = LogEntry(
            id = logIdCounter.getAndIncrement(),
            timestamp = timeFormat.format(Date()),
            stageTag = stageTag,
            message = message,
            level = level
        )
        _buildState.update { it.copy(logs = (it.logs + entry).takeLast(120)) }
    }

    private fun appendDeployLog(stageTag: String, message: String, level: LogLevel) {
        val entry = LogEntry(
            id = logIdCounter.getAndIncrement(),
            timestamp = timeFormat.format(Date()),
            stageTag = stageTag,
            message = message,
            level = level
        )
        _deployState.update { it.copy(logs = (it.logs + entry).takeLast(120)) }
    }

    companion object {
        val PRESET_HERE_OSM_POWER_SAVING = """
Build a Windows 10 Mobile dark Metro navigation app combining HERE Maps and OpenStreetMap (OSM) offline tile caching with extreme OLED power-saving modes for Lumia phones:
- Pure #000000 OLED dark Metro UI with #1A1A1A tiles, #0078D7 accent, and sharp 0px corners.
- Map Provider switch: HERE Maps Dark/Raster tiles (using configured HERE API key when present) vs OpenStreetMap tiles, rendered inside a responsive WebView with touch pan/zoom and dark OLED CSS filter.
- Offline Tile Cache mode: cache fetched map tiles locally in ApplicationData.Current.LocalFolder so areas remain viewable without cellular/Wi-Fi, plus a Cache Current View button and cached tile counter.
- GPS Location via Windows.Devices.Geolocation.Geolocator showing live latitude, longitude, speed (km/h), and accuracy with safe permission error handling.
- Power Saving Panel: Eco Mode toggle (reduces GPS polling interval to 15s and dims overlay chrome), Pure Black Compass/HUD Mode (hides map tiles to save OLED battery while keeping live GPS heading/coordinates), and Keep Screen Awake toggle.
        """.trimIndent()

        val PRESET_LUMIA_TELEMETRY = """
Build a Windows 10 Mobile dark Metro System & Battery Telemetry Hub for Lumia:
- Live battery charge percentage, status, and power supply report using Windows.Devices.Power.Battery.AggregateBattery.
- Network connectivity status and profile name via Windows.Networking.Connectivity.NetworkInformation.
- Real-time clock, uptime counter, and manual refresh tile with OLED pure black #000000 layout and #0078D7 Metro accents.
        """.trimIndent()

        val PRESET_METRO_NOTES = """
Build a fast Windows 10 Mobile dark Metro Notes & Scratchpad app:
- Create, edit, and delete local notes stored in ApplicationData.Current.LocalFolder as JSON.
- Two-pane Pivot layout ("notes" list and "editor"), instant search filter, word/character counter, and sharp 0px Metro dark #000000 / #0078D7 styling.
        """.trimIndent()
    }
}
