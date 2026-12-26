package com.example.model

enum class MetroTab(val route: String) {
    CHAT("chat"),
    PREVIEW("preview"),
    ARTIFACTS("artifacts"),
    DEPLOY("deploy"),
    SETTINGS("settings")
}

data class AppSettings(
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val githubToken: String = "",
    val githubOwner: String = DEFAULT_GITHUB_OWNER,
    val githubRepo: String = DEFAULT_GITHUB_REPO,
    val devicePortalUrl: String = DEFAULT_PORTAL_URL,
    val devicePortalUsername: String = "",
    val devicePortalPassword: String = "",
    val hereMapsApiKey: String = ""
) {
    val isGeminiReady: Boolean
        get() = geminiApiKey.isNotBlank() && geminiModel.isNotBlank()

    val isBuildReady: Boolean
        get() = geminiApiKey.isNotBlank() &&
            geminiModel.isNotBlank() &&
            githubToken.isNotBlank() &&
            githubOwner.isNotBlank() &&
            githubRepo.isNotBlank()

    val isPortalConfigured: Boolean
        get() = devicePortalUrl.isNotBlank()

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-4-hydrogen"
        val AVAILABLE_GEMINI_MODELS = listOf(
            "gemini-4-hydrogen",
            "gemini-3.8-flash",
            "gemini-3.6-flash",
            "gemini-3.5-flash-lite"
        )
        const val DEFAULT_GITHUB_OWNER = "Makarand9"
        const val DEFAULT_GITHUB_REPO = "Lumia-UWP-Builder"
        const val DEFAULT_PORTAL_URL = "http://192.168.43.15"
    }
}

enum class ChatRole {
    USER,
    ASSISTANT
}

data class ChatMessage(
    val id: Long,
    val role: ChatRole,
    val text: String,
    val timestamp: String,
    val modelUsed: String? = null,
    val htmlSizeChars: Int? = null,
    val isError: Boolean = false
)

enum class PipelineStage(val stepIndex: Int, val label: String) {
    IDLE(0, "IDLE"),
    INSPECTING_REPO(1, "REPO"),
    GENERATING_CODE(1, "GEMINI"),
    COMMITTING_GITHUB(2, "GITHUB"),
    BUILDING_ACTIONS(3, "COMPILE"),
    DOWNLOADING_ARTIFACT(4, "APPX"),
    COMPLETED(4, "DONE"),
    FAILED(0, "FAILED")
}

enum class LogLevel {
    INFO,
    STEP,
    SUCCESS,
    WARNING,
    ERROR
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val stageTag: String,
    val message: String,
    val level: LogLevel
)

data class AppArtifacts(
    val appName: String,
    val safePackageName: String,
    val packageIdentity: String,
    val indexHtml: String,
    val mainPageXaml: String,
    val mainPageXamlCs: String,
    val packageAppxManifest: String,
    val modelUsed: String = AppSettings.DEFAULT_GEMINI_MODEL,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class BuiltPackage(
    val id: String,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val createdAtMillis: Long,
    val runId: Long?,
    val promptExcerpt: String,
    val dependencyPaths: List<String> = emptyList(),
    val certificatePath: String? = null,
    val isImported: Boolean = false
)

data class DeployFileRef(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long
)

data class DependencySlot(
    val id: Long,
    val file: DeployFileRef? = null
)

data class DevicePortalInfo(
    val computerName: String,
    val osEdition: String,
    val osVersion: String,
    val platform: String
)

data class InstalledAppInfo(
    val name: String,
    val packageFullName: String,
    val packageRelativeId: String,
    val publisher: String
)

enum class DeployStage {
    IDLE,
    TESTING_CONNECTION,
    UPLOADING,
    INSTALLING,
    SUCCEEDED,
    FAILED
}

data class BuildUiState(
    val appName: String = DEFAULT_APP_NAME,
    val userEditedAppName: Boolean = false,
    val composerInput: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val isGeneratingHtml: Boolean = false,
    val stage: PipelineStage = PipelineStage.IDLE,
    val isCompilingGitHub: Boolean = false,
    val statusHeadline: String = "STANDBY",
    val pollAttempt: Int = 0,
    val activeRunId: Long? = null,
    val activeRunHtmlUrl: String? = null,
    val artifacts: AppArtifacts? = null,
    val lastBuiltPackage: BuiltPackage? = null,
    val logs: List<LogEntry> = emptyList(),
    val errorMessage: String? = null,
    val previewRevision: Int = 0
) {
    val isAnyWorkRunning: Boolean
        get() = isGeneratingHtml || isCompilingGitHub

    val effectiveAppName: String
        get() = appName.trim().ifBlank { DEFAULT_APP_NAME }

    val safeAppName: String
        get() = AppIdentityHelper.toSafePackageSuffix(effectiveAppName)

    val packageIdentity: String
        get() = "LumiaBuilder.$safeAppName"

    companion object {
        const val DEFAULT_APP_NAME = "Lumia App"
    }
}

data class BluetoothDeviceItem(
    val name: String,
    val address: String,
    val isLikelyLumia: Boolean = false
)

data class RemoteVolumeUiState(
    val isSupported: Boolean = true,
    val hasPermission: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val pairedDevices: List<BluetoothDeviceItem> = emptyList(),
    val selectedDeviceAddress: String? = null,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val connectedDeviceName: String? = null,
    val statusText: String = "DISCONNECTED",
    val mediaVolumeLevel: Int = 15,
    val isMuted: Boolean = false,
    val isSending: Boolean = false
)

data class DeployUiState(
    val stage: DeployStage = DeployStage.IDLE,
    val isBusy: Boolean = false,
    val connectionStatus: String = "NOT TESTED",
    val isConnected: Boolean = false,
    val deviceInfo: DevicePortalInfo? = null,
    val mainPackage: DeployFileRef? = null,
    val certificate: DeployFileRef? = null,
    val dependencySlots: List<DependencySlot> = listOf(DependencySlot(id = 1L)),
    val recentBuilds: List<BuiltPackage> = emptyList(),
    val uploadProgress: Float = 0f,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val logs: List<LogEntry> = emptyList(),
    val errorMessage: String? = null
)

object AppIdentityHelper {
    fun toSafePackageSuffix(rawAppName: String): String {
        val cleaned = rawAppName.replace(Regex("[^A-Za-z0-9]"), "")
        val trimmed = cleaned.take(36)
        if (trimmed.isEmpty()) return "LumiaApp"
        return if (trimmed.first().isDigit()) "App$trimmed" else trimmed
    }

    fun toShortTileName(rawAppName: String): String {
        return rawAppName.trim().ifBlank { BuildUiState.DEFAULT_APP_NAME }.take(24)
    }

    fun inferShortAppName(prompt: String): String {
        val lower = prompt.lowercase()
        return when {
            lower.contains("here maps") || (lower.contains("here") && lower.contains("osm")) -> "HERE Maps"
            lower.contains("osm") || lower.contains("openstreetmap") -> "OSM Maps"
            lower.contains("map") || lower.contains("gps") || lower.contains("navigation") -> "Lumia Maps"
            lower.contains("weather") -> "Metro Weather"
            lower.contains("telemetry") || lower.contains("battery") -> "Lumia Hub"
            lower.contains("note") || lower.contains("markdown") || lower.contains("scratchpad") -> "Metro Notes"
            lower.contains("music") || lower.contains("audio") || lower.contains("radio") -> "Metro Audio"
            lower.contains("calculator") || lower.contains("calc") -> "Metro Calc"
            lower.contains("clock") || lower.contains("timer") || lower.contains("stopwatch") -> "Metro Clock"
            lower.contains("news") || lower.contains("rss") -> "Metro News"
            lower.contains("compass") -> "Lumia Compass"
            else -> {
                val words = prompt
                    .replace(Regex("[^A-Za-z0-9\\s]"), " ")
                    .trim()
                    .split(Regex("\\s+"))
                    .filter { it.length > 2 && it.lowercase() !in STOP_WORDS }
                    .take(2)
                if (words.isEmpty()) {
                    BuildUiState.DEFAULT_APP_NAME
                } else {
                    words.joinToString(" ") { w ->
                        w.replaceFirstChar { ch -> ch.uppercaseChar() }
                    }.take(24)
                }
            }
        }
    }

    private val STOP_WORDS = setOf(
        "build", "create", "make", "app", "for", "the", "and", "with", "windows",
        "phone", "mobile", "lumia", "metro", "uwp", "dark", "theme", "that", "this"
    )
}
