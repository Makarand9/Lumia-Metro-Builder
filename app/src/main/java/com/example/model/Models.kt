package com.example.model

enum class MetroTab(val route: String) {
    BUILD("build"),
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

data class GeneratedUwpCode(
    val mainPageXaml: String,
    val mainPageXamlCs: String,
    val namespaceUsed: String,
    val promptSummary: String,
    val modelUsed: String = AppSettings.DEFAULT_GEMINI_MODEL,
    val generatedAtMillis: Long = System.currentTimeMillis()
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
    val prompt: String = "",
    val stage: PipelineStage = PipelineStage.IDLE,
    val isRunning: Boolean = false,
    val statusHeadline: String = "STANDBY",
    val pollAttempt: Int = 0,
    val activeRunId: Long? = null,
    val activeRunHtmlUrl: String? = null,
    val generatedCode: GeneratedUwpCode? = null,
    val lastBuiltPackage: BuiltPackage? = null,
    val logs: List<LogEntry> = emptyList(),
    val errorMessage: String? = null
)

data class DeployUiState(
    val stage: DeployStage = DeployStage.IDLE,
    val isBusy: Boolean = false,
    val connectionStatus: String = "NOT TESTED",
    val isConnected: Boolean = false,
    val deviceInfo: DevicePortalInfo? = null,
    val packages: List<BuiltPackage> = emptyList(),
    val selectedPackageId: String? = null,
    val uploadProgress: Float = 0f,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val logs: List<LogEntry> = emptyList(),
    val errorMessage: String? = null
) {
    val selectedPackage: BuiltPackage?
        get() = packages.firstOrNull { it.id == selectedPackageId } ?: packages.firstOrNull()
}
