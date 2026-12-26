package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BluetoothHidVolumeService
import com.example.data.LumiaHidForegroundService
import com.example.data.DevicePortalService
import com.example.data.GeminiUwpService
import com.example.data.GitHubCompilerService
import com.example.data.SettingsRepository
import com.example.data.UwpShellTemplates
import com.example.model.AppIdentityHelper
import com.example.model.AppSettings
import com.example.model.BuildUiState
import com.example.model.BuiltPackage
import com.example.model.ChatMessage
import com.example.model.ChatRole
import com.example.model.DependencySlot
import com.example.model.DeployFileRef
import com.example.model.DeployStage
import com.example.model.DeployUiState
import com.example.model.RemoteVolumeUiState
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
    private val btVolumeService = LumiaHidForegroundService.getSharedHidService(application)

    private val idCounter = AtomicLong(10L)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _settings = MutableStateFlow(settingsRepo.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _settingsSavedBanner = MutableStateFlow(false)
    val settingsSavedBanner: StateFlow<Boolean> = _settingsSavedBanner.asStateFlow()

    private val _buildState = MutableStateFlow(BuildUiState())
    val buildState: StateFlow<BuildUiState> = _buildState.asStateFlow()

    private val _deployState = MutableStateFlow(createInitialDeployState())
    val deployState: StateFlow<DeployUiState> = _deployState.asStateFlow()
    private val _remoteVolumeState = MutableStateFlow(
        RemoteVolumeUiState(
            isSupported = btVolumeService.isSupported(),
            hasPermission = btVolumeService.hasConnectPermission(),
            isBluetoothEnabled = btVolumeService.isBluetoothEnabled()
        )
    )
    val remoteVolumeState: StateFlow<RemoteVolumeUiState> = _remoteVolumeState.asStateFlow()

    init {
        btVolumeService.setListener(object : BluetoothHidVolumeService.Listener {
            override fun onConnectionStateChanged(
                isConnected: Boolean,
                isConnecting: Boolean,
                connectedDeviceName: String?,
                connectedDeviceAddress: String?,
                statusText: String
            ) {
                _remoteVolumeState.update { state ->
                    state.copy(
                        isConnected = isConnected,
                        isConnecting = isConnecting,
                        connectedDeviceName = connectedDeviceName,
                        selectedDeviceAddress = connectedDeviceAddress ?: state.selectedDeviceAddress,
                        statusText = statusText
                    )
                }
                val snap = _remoteVolumeState.value
                if (isConnected) {
                    LumiaHidForegroundService.startOrUpdate(
                        context = getApplication(),
                        isStart = true,
                        deviceName = connectedDeviceName ?: "Lumia 930",
                        volumeLevel = snap.mediaVolumeLevel,
                        isMuted = snap.isMuted,
                        statusText = statusText
                    )
                } else if (!isConnecting) {
                    LumiaHidForegroundService.stop(getApplication())
                }
            }

            override fun onLog(tag: String, message: String, isError: Boolean) {
                appendDeployLog(tag, message, if (isError) LogLevel.ERROR else LogLevel.INFO)
            }
        })
        LumiaHidForegroundService.activeBridge = object : LumiaHidForegroundService.ServiceBridge {
            override fun currentDeviceName(): String? = _remoteVolumeState.value.connectedDeviceName
            override fun currentVolume(): Int = _remoteVolumeState.value.mediaVolumeLevel
            override fun isMuted(): Boolean = _remoteVolumeState.value.isMuted
            override fun currentStatusText(): String = _remoteVolumeState.value.statusText
            override fun onStepVolume(delta: Int) = stepRemoteVolume(delta)
            override fun onDisconnectRequested() = disconnectBluetoothHid()
            override fun onServiceLog(tag: String, message: String, isError: Boolean) {
                appendDeployLog(tag, message, if (isError) LogLevel.ERROR else LogLevel.INFO)
            }
        }
        if (btVolumeService.hasConnectPermission()) {
            refreshBluetoothDevices()
        }
    }


    private var cachedRepoManifestXml: String? = null
    private var activeChatJob: Job? = null
    private var activeGitHubJob: Job? = null
    private var activeDeployJob: Job? = null

    private fun createInitialDeployState(): DeployUiState {
        val recent = settingsRepo.loadBuiltPackages()
        val latest = recent.firstOrNull()
        val initialMain = latest?.let { pkg ->
            val f = File(pkg.filePath)
            if (f.exists()) DeployFileRef(pkg.fileName, pkg.filePath, f.length()) else null
        }
        val initialCert = latest?.certificatePath?.let { path ->
            val f = File(path)
            if (f.exists()) DeployFileRef(f.name, f.absolutePath, f.length()) else null
        }
        val initialDeps = latest?.dependencyPaths
            ?.mapNotNull { path ->
                val f = File(path)
                if (f.exists()) DependencySlot(idCounter.getAndIncrement(), DeployFileRef(f.name, f.absolutePath, f.length())) else null
            }
            .orEmpty()
            .ifEmpty { listOf(DependencySlot(id = idCounter.getAndIncrement(), file = null)) }

        return DeployUiState(
            mainPackage = initialMain,
            certificate = initialCert,
            dependencySlots = initialDeps,
            recentBuilds = recent
        )
    }

    // === SETTINGS ===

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

    // === CHAT & APP NAME ===

    fun updateAppName(newName: String) {
        _buildState.update { state ->
            val updatedArtifacts = state.artifacts?.let { existing ->
                UwpShellTemplates.buildArtifacts(
                    indexHtml = existing.indexHtml,
                    appName = newName.trim().ifBlank { BuildUiState.DEFAULT_APP_NAME },
                    existingManifestXml = cachedRepoManifestXml,
                    modelUsed = existing.modelUsed
                )
            }
            state.copy(
                appName = newName,
                userEditedAppName = newName.isNotBlank(),
                artifacts = updatedArtifacts
            )
        }
    }

    fun updateComposerInput(newText: String) {
        _buildState.update { state ->
            val inferredName = if (!state.userEditedAppName && newText.trim().length >= 6) {
                AppIdentityHelper.inferShortAppName(newText)
            } else {
                state.appName
            }
            state.copy(
                composerInput = newText,
                appName = inferredName,
                errorMessage = null
            )
        }
    }

    fun applyHereMapsOsmPreset() {
        _buildState.update { state ->
            state.copy(
                composerInput = PRESET_HERE_OSM_POWER_SAVING,
                appName = if (!state.userEditedAppName) "HERE Maps" else state.appName,
                errorMessage = null
            )
        }
    }

    fun applyTelemetryPreset() {
        _buildState.update { state ->
            state.copy(
                composerInput = PRESET_LUMIA_TELEMETRY,
                appName = if (!state.userEditedAppName) "Lumia Hub" else state.appName,
                errorMessage = null
            )
        }
    }

    fun applyMarkdownNotesPreset() {
        _buildState.update { state ->
            state.copy(
                composerInput = PRESET_METRO_NOTES,
                appName = if (!state.userEditedAppName) "Metro Notes" else state.appName,
                errorMessage = null
            )
        }
    }

    fun startNewChat() {
        activeChatJob?.cancel()
        _buildState.update {
            it.copy(
                appName = BuildUiState.DEFAULT_APP_NAME,
                userEditedAppName = false,
                composerInput = "",
                messages = emptyList(),
                isGeneratingHtml = false,
                artifacts = null,
                errorMessage = null,
                stage = if (it.isCompilingGitHub) it.stage else PipelineStage.IDLE,
                statusHeadline = if (it.isCompilingGitHub) it.statusHeadline else "STANDBY",
                previewRevision = it.previewRevision + 1
            )
        }
    }

    fun clearBuildLogs() {
        _buildState.update { it.copy(logs = emptyList()) }
    }

    fun clearDeployLogs() {
        _deployState.update { it.copy(logs = emptyList()) }
    }

    fun sendChatMessage() {
        val state = _buildState.value
        if (state.isGeneratingHtml) return

        val prompt = state.composerInput.trim()
        if (prompt.isBlank()) {
            _buildState.update { it.copy(errorMessage = "Describe your Windows Phone app or requested changes first.") }
            return
        }

        val currentSettings = _settings.value
        if (currentSettings.geminiApiKey.isBlank()) {
            _buildState.update { it.copy(errorMessage = "Gemini API Key is not set. Add it in the Settings tab.") }
            return
        }

        val inferredAppName = if (!state.userEditedAppName) {
            AppIdentityHelper.inferShortAppName(prompt)
        } else {
            state.effectiveAppName
        }

        val userMsg = ChatMessage(
            id = idCounter.getAndIncrement(),
            role = ChatRole.USER,
            text = prompt,
            timestamp = timeFormat.format(Date())
        )

        val historyBefore = state.messages
        val currentHtml = state.artifacts?.indexHtml

        _buildState.update {
            it.copy(
                appName = inferredAppName,
                composerInput = "",
                messages = it.messages + userMsg,
                isGeneratingHtml = true,
                stage = PipelineStage.GENERATING_CODE,
                statusHeadline = "GENERATING HTML5 APP",
                errorMessage = null
            )
        }

        activeChatJob?.cancel()
        activeChatJob = viewModelScope.launch {
            val activeModel = currentSettings.geminiModel.trim()
                .ifBlank { AppSettings.DEFAULT_GEMINI_MODEL }
            appendBuildLog(
                "CHAT",
                "Generating Metro HTML5/ES5 app via $activeModel" +
                    if (currentSettings.hereMapsApiKey.isNotBlank()) " (HERE Maps key linked)…" else "…",
                LogLevel.STEP
            )

            try {
                val result = geminiService.generateMetroHtmlApp(
                    apiKey = currentSettings.geminiApiKey,
                    history = historyBefore,
                    latestUserMessage = prompt,
                    currentIndexHtml = currentHtml,
                    appName = inferredAppName,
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

                val finalAppName = if (!_buildState.value.userEditedAppName && !result.suggestedAppName.isNullOrBlank()) {
                    result.suggestedAppName.take(24)
                } else {
                    _buildState.value.effectiveAppName
                }

                val artifacts = UwpShellTemplates.buildArtifacts(
                    indexHtml = result.indexHtml,
                    appName = finalAppName,
                    existingManifestXml = cachedRepoManifestXml,
                    modelUsed = result.modelUsed
                )

                val assistantMsg = ChatMessage(
                    id = idCounter.getAndIncrement(),
                    role = ChatRole.ASSISTANT,
                    text = result.summary,
                    timestamp = timeFormat.format(Date()),
                    modelUsed = result.modelUsed,
                    htmlSizeChars = result.indexHtml.length
                )

                appendBuildLog(
                    "GEMINI",
                    "Generated index.html (${result.indexHtml.length} chars) via ${result.modelUsed}. Ready in Preview & Artifacts!",
                    LogLevel.SUCCESS
                )

                _buildState.update {
                    it.copy(
                        appName = finalAppName,
                        messages = it.messages + assistantMsg,
                        isGeneratingHtml = false,
                        stage = PipelineStage.IDLE,
                        statusHeadline = "PREVIEW READY",
                        artifacts = artifacts,
                        previewRevision = it.previewRevision + 1
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Gemini generation failed."
                appendBuildLog("ERROR", msg, LogLevel.ERROR)
                val errReply = ChatMessage(
                    id = idCounter.getAndIncrement(),
                    role = ChatRole.ASSISTANT,
                    text = "Error: $msg",
                    timestamp = timeFormat.format(Date()),
                    isError = true
                )
                _buildState.update {
                    it.copy(
                        messages = it.messages + errReply,
                        isGeneratingHtml = false,
                        stage = PipelineStage.FAILED,
                        statusHeadline = "GENERATION FAILED",
                        errorMessage = msg
                    )
                }
            }
        }
    }

    // === GITHUB CLOUD COMPILER PIPELINE ===

    fun cancelActivePipeline() {
        activeChatJob?.cancel()
        activeGitHubJob?.cancel()
        activeChatJob = null
        activeGitHubJob = null
        appendBuildLog("ABORT", "Operation cancelled by user.", LogLevel.WARNING)
        _buildState.update {
            it.copy(
                isGeneratingHtml = false,
                isCompilingGitHub = false,
                stage = PipelineStage.IDLE,
                statusHeadline = "ABORTED"
            )
        }
    }

    fun buildAppxOnGitHub() {
        val state = _buildState.value
        if (state.isCompilingGitHub) return

        val artifacts = state.artifacts
        if (artifacts == null) {
            _buildState.update {
                it.copy(errorMessage = "Generate an app in Chat first before compiling on GitHub.")
            }
            return
        }

        val currentSettings = _settings.value
        if (currentSettings.githubToken.isBlank()) {
            _buildState.update {
                it.copy(errorMessage = "GitHub Token (github_pat_…) is not set. Add it in the Settings tab.")
            }
            return
        }

        activeGitHubJob?.cancel()
        activeGitHubJob = viewModelScope.launch {
            val appName = state.effectiveAppName
            val safeSuffix = AppIdentityHelper.toSafePackageSuffix(appName)
            val packageId = "LumiaBuilder.$safeSuffix"

            _buildState.update {
                it.copy(
                    isCompilingGitHub = true,
                    stage = PipelineStage.COMMITTING_GITHUB,
                    statusHeadline = "COMMITTING TO GITHUB",
                    pollAttempt = 0,
                    activeRunId = null,
                    activeRunHtmlUrl = null,
                    errorMessage = null
                )
            }

            try {
                val repoSlug = "${currentSettings.githubOwner}/${currentSettings.githubRepo}"
                appendBuildLog(
                    "BUILD",
                    "Packaging \"$appName\" ($packageId) for $repoSlug…",
                    LogLevel.STEP
                )

                // Fetch repo's current Package.appxmanifest to preserve Publisher/Assets/Capabilities
                appendBuildLog("MANIFEST", "Fetching ${GitHubCompilerService.MANIFEST_PATH}…", LogLevel.INFO)
                val repoManifest = gitHubService.fetchTextFileIfExists(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    repoPath = GitHubCompilerService.MANIFEST_PATH
                )
                if (repoManifest != null) {
                    cachedRepoManifestXml = repoManifest
                }

                val finalArtifacts = UwpShellTemplates.buildArtifacts(
                    indexHtml = artifacts.indexHtml,
                    appName = appName,
                    existingManifestXml = repoManifest ?: cachedRepoManifestXml,
                    modelUsed = artifacts.modelUsed
                )
                _buildState.update { it.copy(artifacts = finalArtifacts) }

                appendBuildLog(
                    "MANIFEST",
                    "Patched Identity=\"$packageId\", DisplayName=\"$appName\", ShortName=\"${AppIdentityHelper.toShortTileName(appName)}\".",
                    LogLevel.SUCCESS
                )

                // Atomic single-commit push of MainPage.xaml + MainPage.xaml.cs + Package.appxmanifest
                appendBuildLog(
                    "GITHUB",
                    "Committing MainPage.xaml, MainPage.xaml.cs & Package.appxmanifest in 1 commit…",
                    LogLevel.STEP
                )
                val commitResult = gitHubService.commitFilesAtomically(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    files = mapOf(
                        GitHubCompilerService.XAML_PATH to finalArtifacts.mainPageXaml,
                        GitHubCompilerService.CS_PATH to finalArtifacts.mainPageXamlCs,
                        GitHubCompilerService.MANIFEST_PATH to finalArtifacts.packageAppxManifest
                    ),
                    commitMessage = "Lumia Metro Builder: build $appName ($packageId)"
                )
                appendBuildLog(
                    "GITHUB",
                    "Pushed commit ${commitResult.commitSha.take(7)} to ${commitResult.branch}.",
                    LogLevel.SUCCESS
                )

                // Poll GitHub Actions every 10s until completed
                _buildState.update {
                    it.copy(
                        stage = PipelineStage.BUILDING_ACTIONS,
                        statusHeadline = "COMPILING .APPX IN CLOUD"
                    )
                }
                appendBuildLog(
                    "COMPILE",
                                        "Polling GitHub Actions runs?per_page=1 every 10s (keeping screen awake)…",
                    LogLevel.STEP
                )

                val completedRun = gitHubService.pollLatestWorkflowUntilCompleted(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    expectedHeadSha = commitResult.commitSha
                ) { attempt, run ->
                    _buildState.update {
                        it.copy(
                            pollAttempt = attempt,
                            activeRunId = run?.id,
                            activeRunHtmlUrl = run?.htmlUrl
                        )
                    }
                    if (run == null) {
                        appendBuildLog("POLL #$attempt", "Waiting for workflow run to start…", LogLevel.INFO)
                    } else {
                        appendBuildLog(
                            "POLL #$attempt",
                            "Run #${run.id} [${run.name}] • status=${run.status} • sha=${run.headSha.take(7)}",
                            if (run.status == "completed") LogLevel.SUCCESS else LogLevel.INFO
                        )
                    }
                }

                if (!completedRun.conclusion.equals("success", ignoreCase = true)) {
                    throw IllegalStateException(
                        "GitHub Actions build #${completedRun.id} finished with conclusion=\"${completedRun.conclusion ?: "unknown"}\"."
                    )
                }

                appendBuildLog("COMPILE", "MSBuild succeeded on Run #${completedRun.id}!", LogLevel.SUCCESS)

                // Download & extract artifact, renaming to <SafeName>_ARM.appx
                _buildState.update {
                    it.copy(
                        stage = PipelineStage.DOWNLOADING_ARTIFACT,
                        statusHeadline = "DOWNLOADING ${safeSuffix}_ARM.APPX"
                    )
                }
                appendBuildLog("APPX", "Downloading lumia-appx-arm artifact for Run #${completedRun.id}…", LogLevel.STEP)

                val promptExcerpt = state.messages.lastOrNull { it.role == ChatRole.USER }?.text ?: appName
                val builtPkg = gitHubService.downloadAndExtractAppxArtifact(
                    token = currentSettings.githubToken,
                    owner = currentSettings.githubOwner,
                    repo = currentSettings.githubRepo,
                    runId = completedRun.id,
                    appName = appName,
                    promptExcerpt = promptExcerpt
                ) { statusText ->
                    appendBuildLog("APPX", statusText, LogLevel.INFO)
                }

                registerBuiltPackageAndLoadDeploySlots(builtPkg)

                appendBuildLog(
                    "READY",
                    "Ready in Deploy tab: ${builtPkg.fileName} (${DevicePortalService.formatBytes(builtPkg.sizeBytes)}) + ${builtPkg.dependencyPaths.size} dep(s).",
                    LogLevel.SUCCESS
                )

                _buildState.update {
                    it.copy(
                        isCompilingGitHub = false,
                        stage = PipelineStage.COMPLETED,
                        statusHeadline = "${builtPkg.fileName.uppercase()} READY",
                        lastBuiltPackage = builtPkg
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "GitHub build pipeline failed."
                appendBuildLog("ERROR", message, LogLevel.ERROR)
                _buildState.update {
                    it.copy(
                        isCompilingGitHub = false,
                        stage = PipelineStage.FAILED,
                        statusHeadline = "BUILD FAILED",
                        errorMessage = message
                    )
                }
            }
        }
    }

    // === DEPLOY SLOTS & DEVICE PORTAL ===

    fun addDependencySlot() {
        _deployState.update { state ->
            state.copy(
                dependencySlots = state.dependencySlots + DependencySlot(
                    id = idCounter.getAndIncrement(),
                    file = null
                )
            )
        }
    }

    fun removeDependencySlot(slotId: Long) {
        _deployState.update { state ->
            val remaining = state.dependencySlots.filterNot { it.id == slotId }
            state.copy(dependencySlots = remaining)
        }
    }

    fun clearMainPackageSlot() {
        _deployState.update { it.copy(mainPackage = null, errorMessage = null) }
    }

    fun clearCertificateSlot() {
        _deployState.update { it.copy(certificate = null, errorMessage = null) }
    }

    fun pickMainPackageFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val ref = portalService.importSingleSlotFile(uri, ".appx")
                _deployState.update { it.copy(mainPackage = ref, errorMessage = null) }
                appendDeployLog("MAIN", "Selected ${ref.fileName} (${DevicePortalService.formatBytes(ref.sizeBytes)}).", LogLevel.SUCCESS)
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to load Main .appx file."
                appendDeployLog("ERROR", msg, LogLevel.ERROR)
                _deployState.update { it.copy(errorMessage = msg) }
            }
        }
    }

    fun pickCertificateFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val ref = portalService.importSingleSlotFile(uri, ".cer")
                _deployState.update { it.copy(certificate = ref, errorMessage = null) }
                appendDeployLog("CERT", "Selected ${ref.fileName} (${DevicePortalService.formatBytes(ref.sizeBytes)}).", LogLevel.SUCCESS)
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to load .cer certificate."
                appendDeployLog("ERROR", msg, LogLevel.ERROR)
                _deployState.update { it.copy(errorMessage = msg) }
            }
        }
    }

    fun pickDependencyFile(slotId: Long, uri: Uri) {
        viewModelScope.launch {
            try {
                val ref = portalService.importSingleSlotFile(uri, ".appx")
                _deployState.update { state ->
                    state.copy(
                        dependencySlots = state.dependencySlots.map { slot ->
                            if (slot.id == slotId) slot.copy(file = ref) else slot
                        },
                        errorMessage = null
                    )
                }
                appendDeployLog("DEP", "Selected dependency ${ref.fileName}.", LogLevel.SUCCESS)
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to load dependency .appx."
                appendDeployLog("ERROR", msg, LogLevel.ERROR)
                _deployState.update { it.copy(errorMessage = msg) }
            }
        }
    }

    fun importLocalZipOrAppx(uri: Uri) {
        viewModelScope.launch {
            try {
                appendDeployLog("IMPORT", "Inspecting selected local .zip / .appx…", LogLevel.STEP)
                val bundle = portalService.importLocalZipOrAppx(uri)

                _deployState.update { state ->
                    val newDepSlots = if (bundle.dependencies.isNotEmpty()) {
                        bundle.dependencies.map { depRef ->
                            DependencySlot(id = idCounter.getAndIncrement(), file = depRef)
                        }
                    } else if (state.dependencySlots.isEmpty()) {
                        listOf(DependencySlot(id = idCounter.getAndIncrement(), file = null))
                    } else {
                        state.dependencySlots
                    }

                    state.copy(
                        mainPackage = bundle.mainPackage ?: state.mainPackage,
                        certificate = bundle.certificate ?: state.certificate,
                        dependencySlots = newDepSlots,
                        errorMessage = null
                    )
                }

                val summary = buildList {
                    bundle.mainPackage?.let { add("Main: ${it.fileName}") }
                    bundle.certificate?.let { add("Cert: ${it.fileName}") }
                    if (bundle.dependencies.isNotEmpty()) add("${bundle.dependencies.size} dep(s) auto-filled")
                }.joinToString(" • ").ifBlank { "No .appx/.cer files found in archive" }

                appendDeployLog("IMPORT", "${bundle.sourceLabel} → $summary", LogLevel.SUCCESS)
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to import local .zip / .appx."
                appendDeployLog("ERROR", msg, LogLevel.ERROR)
                _deployState.update { it.copy(errorMessage = msg) }
            }
        }
    }

    fun loadRecentBuildIntoSlots(pkg: BuiltPackage) {
        val mainFile = File(pkg.filePath)
        if (!mainFile.exists()) {
            _deployState.update { it.copy(errorMessage = "Local file missing: ${pkg.fileName}") }
            return
        }
        val mainRef = DeployFileRef(pkg.fileName, pkg.filePath, mainFile.length())
        val certRef = pkg.certificatePath?.let { path ->
            val f = File(path)
            if (f.exists()) DeployFileRef(f.name, f.absolutePath, f.length()) else null
        }
        val depSlots = pkg.dependencyPaths.mapNotNull { path ->
            val f = File(path)
            if (f.exists()) DependencySlot(idCounter.getAndIncrement(), DeployFileRef(f.name, f.absolutePath, f.length())) else null
        }.ifEmpty {
            listOf(DependencySlot(id = idCounter.getAndIncrement(), file = null))
        }

        _deployState.update {
            it.copy(
                mainPackage = mainRef,
                certificate = certRef,
                dependencySlots = depSlots,
                errorMessage = null
            )
        }
        appendDeployLog("SLOTS", "Loaded ${pkg.fileName} (+ ${pkg.dependencyPaths.size} deps) into Deploy slots.", LogLevel.INFO)
    }

    fun deleteRecentBuild(pkg: BuiltPackage) {
        runCatching {
            val f = File(pkg.filePath)
            if (f.exists()) f.delete()
        }
        val remaining = _deployState.value.recentBuilds.filterNot { it.id == pkg.id }
        settingsRepo.saveBuiltPackages(remaining)
        _deployState.update { state ->
            state.copy(
                recentBuilds = remaining,
                mainPackage = if (state.mainPackage?.filePath == pkg.filePath) null else state.mainPackage
            )
        }
        appendDeployLog("LOCAL", "Removed cached build ${pkg.fileName}.", LogLevel.INFO)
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

    fun installActiveSlots() {
        if (_deployState.value.isBusy) return
        val state = _deployState.value
        val mainPkg = state.mainPackage
        if (mainPkg == null) {
            _deployState.update { it.copy(errorMessage = "Select or import a Main .appx package first.") }
            return
        }

        val deps = state.dependencySlots.mapNotNull { it.file }
        val cert = state.certificate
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
            appendDeployLog(
                "DEPLOY",
                "Uploading ${mainPkg.fileName}" +
                    (if (cert != null) " + ${cert.fileName}" else "") +
                    (if (deps.isNotEmpty()) " + ${deps.size} dep(s)" else "") + "…",
                LogLevel.STEP
            )

            try {
                portalService.installPackageBundle(
                    portalUrl = currentSettings.devicePortalUrl,
                    username = currentSettings.devicePortalUsername,
                    password = currentSettings.devicePortalPassword,
                    mainPackage = mainPkg,
                    certificate = cert,
                    dependencies = deps,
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
                appendDeployLog("INSTALLED", "${mainPkg.fileName} deployed to Lumia!", LogLevel.SUCCESS)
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

    // === LUMIA REMOTE VOLUME (BLUETOOTH HID) ===

    fun refreshBluetoothDevices() {
        val supported = btVolumeService.isSupported()
        val hasPerm = btVolumeService.hasConnectPermission()
        val btOn = btVolumeService.isBluetoothEnabled()
        if (hasPerm && btOn) {
            btVolumeService.ensureHidRegistered()
        }
        val paired = if (hasPerm && btOn) btVolumeService.getPairedDevices() else emptyList()
        _remoteVolumeState.update { state ->
            val preferred = state.selectedDeviceAddress
                ?.takeIf { addr -> paired.any { it.address == addr } }
                ?: paired.firstOrNull { it.isLikelyLumia }?.address
                ?: paired.firstOrNull()?.address
            state.copy(
                isSupported = supported,
                hasPermission = hasPerm,
                isBluetoothEnabled = btOn,
                pairedDevices = paired,
                selectedDeviceAddress = preferred,
                statusText = when {
                    !supported -> "REQUIRES ANDROID 9+"
                    !hasPerm -> "PERMISSION NEEDED"
                    !btOn -> "BLUETOOTH OFF"
                    state.isConnected -> state.statusText
                    paired.isEmpty() -> "PAIR LUMIA IN BT SETTINGS"
                    else -> "READY TO CONNECT"
                }
            )
        }
    }

    fun selectBluetoothDevice(address: String) {
        _remoteVolumeState.update { it.copy(selectedDeviceAddress = address) }
    }

    fun connectBluetoothHid(address: String? = null) {
        refreshBluetoothDevices()
        val target = address ?: _remoteVolumeState.value.selectedDeviceAddress
        if (target.isNullOrBlank()) {
            appendDeployLog("BT-HID", "Pair your Lumia 930 in Android Bluetooth settings first.", LogLevel.WARNING)
            return
        }
        btVolumeService.connectToDevice(target)
    }

    fun disconnectBluetoothHid() {
        btVolumeService.disconnect()
        LumiaHidForegroundService.stop(getApplication())
    }

    private fun syncHidNotification() {
        val snap = _remoteVolumeState.value
        if (snap.isConnected) {
            LumiaHidForegroundService.startOrUpdate(
                context = getApplication(),
                isStart = false,
                deviceName = snap.connectedDeviceName ?: "Lumia 930",
                volumeLevel = snap.mediaVolumeLevel,
                isMuted = snap.isMuted,
                statusText = snap.statusText
            )
        }
    }

    fun setRemoteVolumeLevel(targetLevel: Int) {
        val clamped = targetLevel.coerceIn(0, 30)
        val currentState = _remoteVolumeState.value
        if (!currentState.isConnected) {
            _remoteVolumeState.update { it.copy(mediaVolumeLevel = clamped) }
            return
        }
        val delta = clamped - currentState.mediaVolumeLevel
        if (delta == 0) return

        _remoteVolumeState.update {
            it.copy(
                mediaVolumeLevel = clamped,
                isMuted = clamped == 0,
                isSending = true
            )
        }
        viewModelScope.launch {
            val ok = btVolumeService.sendVolumeStep(up = delta > 0, count = kotlin.math.abs(delta))
            _remoteVolumeState.update { it.copy(isSending = false) }
            if (!ok) {
                appendDeployLog("BT-HID", "Volume command did not reach Lumia. Reconnect Bluetooth HID.", LogLevel.WARNING)
            } else {
                syncHidNotification()
            }
        }
    }

    fun stepRemoteVolume(delta: Int) {
        if (delta == 0) return
        val currentState = _remoteVolumeState.value
        val nextLevel = (currentState.mediaVolumeLevel + delta).coerceIn(0, 30)
        if (!currentState.isConnected) {
            appendDeployLog("BT-HID", "Connect to your Lumia 930 over Bluetooth first.", LogLevel.WARNING)
            return
        }
        _remoteVolumeState.update {
            it.copy(
                mediaVolumeLevel = nextLevel,
                isMuted = nextLevel == 0,
                isSending = true
            )
        }
        viewModelScope.launch {
            val ok = btVolumeService.sendVolumeStep(up = delta > 0, count = kotlin.math.abs(delta))
            _remoteVolumeState.update { it.copy(isSending = false) }
            if (ok) {
                appendDeployLog("BT-HID", "Lumia volume ${if (delta > 0) "+" else ""}$delta -> $nextLevel/30", LogLevel.INFO)
                syncHidNotification()
            }
        }
    }

    fun toggleRemoteMute() {
        val currentState = _remoteVolumeState.value
        if (!currentState.isConnected) {
            appendDeployLog("BT-HID", "Connect to your Lumia 930 over Bluetooth first.", LogLevel.WARNING)
            return
        }
        _remoteVolumeState.update { it.copy(isMuted = !it.isMuted, isSending = true) }
        viewModelScope.launch {
            val ok = btVolumeService.sendMuteToggle()
            _remoteVolumeState.update { it.copy(isSending = false) }
            if (ok) {
                appendDeployLog("BT-HID", "Toggled Mute on Lumia 930.", LogLevel.INFO)
                syncHidNotification()
            }
        }
    }

    fun toggleRemotePlayPause() {
        val currentState = _remoteVolumeState.value
        if (!currentState.isConnected) {
            appendDeployLog("BT-HID", "Connect to your Lumia 930 over Bluetooth first.", LogLevel.WARNING)
            return
        }
        _remoteVolumeState.update { it.copy(isSending = true) }
        viewModelScope.launch {
            val ok = btVolumeService.sendPlayPause()
            _remoteVolumeState.update { it.copy(isSending = false) }
            if (ok) {
                appendDeployLog("BT-HID", "Sent Play/Pause to Lumia 930.", LogLevel.INFO)
            }
        }
    }

    fun calibrateRemoteVolumeToZero() {
        val currentState = _remoteVolumeState.value
        if (!currentState.isConnected) {
            appendDeployLog("BT-HID", "Connect to your Lumia 930 over Bluetooth first.", LogLevel.WARNING)
            return
        }
        _remoteVolumeState.update { it.copy(mediaVolumeLevel = 0, isMuted = true, isSending = true) }
        viewModelScope.launch {
            appendDeployLog("BT-HID", "Syncing Lumia volume down to 0/30…", LogLevel.STEP)
            btVolumeService.sendVolumeStep(up = false, count = 30)
            _remoteVolumeState.update { it.copy(mediaVolumeLevel = 0, isMuted = true, isSending = false) }
            appendDeployLog("BT-HID", "Lumia volume synced to 0/30.", LogLevel.SUCCESS)
            syncHidNotification()
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Keep shared Bluetooth HID connection alive if connected in background foreground service
        if (!_remoteVolumeState.value.isConnected) {
            btVolumeService.disconnect()
            LumiaHidForegroundService.stop(getApplication())
        }
    }

    private fun registerBuiltPackageAndLoadDeploySlots(pkg: BuiltPackage) {
        val current = _deployState.value.recentBuilds.filterNot { it.id == pkg.id }
        val updated = listOf(pkg) + current
        settingsRepo.saveBuiltPackages(updated)

        val mainRef = DeployFileRef(pkg.fileName, pkg.filePath, pkg.sizeBytes)
        val certRef = pkg.certificatePath?.let { path ->
            val f = File(path)
            if (f.exists()) DeployFileRef(f.name, f.absolutePath, f.length()) else null
        }
        val depSlots = pkg.dependencyPaths.mapNotNull { path ->
            val f = File(path)
            if (f.exists()) DependencySlot(idCounter.getAndIncrement(), DeployFileRef(f.name, f.absolutePath, f.length())) else null
        }.ifEmpty {
            listOf(DependencySlot(id = idCounter.getAndIncrement(), file = null))
        }

        _deployState.update {
            it.copy(
                mainPackage = mainRef,
                certificate = certRef,
                dependencySlots = depSlots,
                recentBuilds = updated,
                errorMessage = null
            )
        }
    }

    private fun appendBuildLog(stageTag: String, message: String, level: LogLevel) {
        val entry = LogEntry(
            id = idCounter.getAndIncrement(),
            timestamp = timeFormat.format(Date()),
            stageTag = stageTag,
            message = message,
            level = level
        )
        _buildState.update { it.copy(logs = (it.logs + entry).takeLast(140)) }
    }

    private fun appendDeployLog(stageTag: String, message: String, level: LogLevel) {
        val entry = LogEntry(
            id = idCounter.getAndIncrement(),
            timestamp = timeFormat.format(Date()),
            stageTag = stageTag,
            message = message,
            level = level
        )
        _deployState.update { it.copy(logs = (it.logs + entry).takeLast(140)) }
    }

    companion object {
        val PRESET_HERE_OSM_POWER_SAVING = """
Build a complete, working Windows Phone dark Metro navigation app combining HERE Maps and OpenStreetMap (OSM) offline tile caching with extreme OLED power-saving modes for Lumia phones:
- Pure #000000 OLED dark Metro UI with #1A1A1A tiles, #00ABA9 Lumia Teal & #0078D7 Cobalt accents, Segoe WP/Segoe UI typography, and sharp 0px corners.
- Interactive HTML5 Canvas slippy-tile map with touch drag pan and +/- zoom buttons supporting OpenStreetMap tiles and HERE Maps Dark/Raster tiles (using the configured HERE API key when present).
- Offline Tile Cache mode: cache viewed tiles locally via localStorage & LumiaBridge.saveFile so areas work without internet, with a Cache Current Area button and cached tile counter.
- Live GPS via window.LumiaBridge.getLocation("onLumiaLocation") displaying latitude, longitude, accuracy, and speed (km/h), plus voice readout via window.LumiaBridge.speak(...) and tactile button feedback via window.LumiaBridge.vibrate(40).
- Power Saving Pivot tab: Eco Mode toggle (reduces GPS polling to 15s and dims chrome), Pure Black OLED HUD Mode (hides map tiles to save battery while showing live coordinates & compass heading), and Vibration Haptics toggle wired to LumiaBridge.setHaptics.
        """.trimIndent()

        val PRESET_LUMIA_TELEMETRY = """
Build a complete Windows Phone dark Metro System & Sensor Telemetry Hub for Lumia:
- Pivot tabs: "telemetry", "compass", and "settings".
- Live GPS coordinates, speed, accuracy via window.LumiaBridge.getLocation, voice telemetry readout via window.LumiaBridge.speak, haptic test pulses via window.LumiaBridge.vibrate, local session log saved via window.LumiaBridge.saveFile/loadFile, and Vibration Haptics toggle.
        """.trimIndent()

        val PRESET_METRO_NOTES = """
Build a fast Windows Phone dark Metro Notes & Voice Scratchpad app:
- Pivot tabs: "notes", "editor", and "settings".
- Create, edit, search, and delete notes persisted locally via window.LumiaBridge.saveFile("notes.json", ...) and loadFile, read active note aloud via window.LumiaBridge.speak, haptic save feedback via window.LumiaBridge.vibrate, and Vibration Haptics toggle in Settings.
        """.trimIndent()
    }
}
