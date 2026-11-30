package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.AppSettings
import com.example.model.BuiltPackage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        return AppSettings(
            geminiApiKey = prefs.getString(KEY_GEMINI_API_KEY, "") ?: "",
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, AppSettings.DEFAULT_GEMINI_MODEL)
                ?.trim()
                ?.ifBlank { AppSettings.DEFAULT_GEMINI_MODEL }
                ?: AppSettings.DEFAULT_GEMINI_MODEL,
            githubToken = prefs.getString(KEY_GITHUB_TOKEN, "") ?: "",
            githubOwner = prefs.getString(KEY_GITHUB_OWNER, AppSettings.DEFAULT_GITHUB_OWNER)
                ?.ifBlank { AppSettings.DEFAULT_GITHUB_OWNER }
                ?: AppSettings.DEFAULT_GITHUB_OWNER,
            githubRepo = prefs.getString(KEY_GITHUB_REPO, AppSettings.DEFAULT_GITHUB_REPO)
                ?.ifBlank { AppSettings.DEFAULT_GITHUB_REPO }
                ?: AppSettings.DEFAULT_GITHUB_REPO,
            devicePortalUrl = prefs.getString(KEY_PORTAL_URL, AppSettings.DEFAULT_PORTAL_URL)
                ?.ifBlank { AppSettings.DEFAULT_PORTAL_URL }
                ?: AppSettings.DEFAULT_PORTAL_URL,
            devicePortalUsername = prefs.getString(KEY_PORTAL_USERNAME, "") ?: "",
            devicePortalPassword = prefs.getString(KEY_PORTAL_PASSWORD, "") ?: "",
            hereMapsApiKey = prefs.getString(KEY_HERE_MAPS_API_KEY, "") ?: ""
        )
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_GEMINI_API_KEY, settings.geminiApiKey.trim())
            .putString(
                KEY_GEMINI_MODEL,
                settings.geminiModel.trim().ifBlank { AppSettings.DEFAULT_GEMINI_MODEL }
            )
            .putString(KEY_GITHUB_TOKEN, settings.githubToken.trim())
            .putString(
                KEY_GITHUB_OWNER,
                settings.githubOwner.trim().ifBlank { AppSettings.DEFAULT_GITHUB_OWNER }
            )
            .putString(
                KEY_GITHUB_REPO,
                settings.githubRepo.trim().ifBlank { AppSettings.DEFAULT_GITHUB_REPO }
            )
            .putString(
                KEY_PORTAL_URL,
                settings.devicePortalUrl.trim().ifBlank { AppSettings.DEFAULT_PORTAL_URL }
            )
            .putString(KEY_PORTAL_USERNAME, settings.devicePortalUsername.trim())
            .putString(KEY_PORTAL_PASSWORD, settings.devicePortalPassword)
            .putString(KEY_HERE_MAPS_API_KEY, settings.hereMapsApiKey.trim())
            .apply()
    }

    fun loadBuiltPackages(): List<BuiltPackage> {
        val raw = prefs.getString(KEY_BUILT_PACKAGES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val path = obj.optString("filePath", "")
                    val file = File(path)
                    if (path.isNotBlank() && file.exists() && file.isFile) {
                        val depsArray = obj.optJSONArray("dependencyPaths") ?: JSONArray()
                        val deps = buildList {
                            for (d in 0 until depsArray.length()) {
                                val depPath = depsArray.optString(d, "")
                                if (depPath.isNotBlank() && File(depPath).exists()) {
                                    add(depPath)
                                }
                            }
                        }
                        val certPath = obj.optString("certificatePath", "")
                            .takeIf { it.isNotBlank() && File(it).exists() }
                        add(
                            BuiltPackage(
                                id = obj.optString("id", file.name),
                                fileName = obj.optString("fileName", file.name),
                                filePath = path,
                                sizeBytes = file.length(),
                                createdAtMillis = obj.optLong("createdAtMillis", file.lastModified()),
                                runId = if (obj.has("runId") && !obj.isNull("runId")) obj.optLong("runId") else null,
                                promptExcerpt = obj.optString("promptExcerpt", ""),
                                dependencyPaths = deps,
                                certificatePath = certPath,
                                isImported = obj.optBoolean("isImported", false)
                            )
                        )
                    }
                }
            }.sortedByDescending { it.createdAtMillis }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveBuiltPackages(packages: List<BuiltPackage>) {
        val array = JSONArray()
        packages.forEach { pkg ->
            val obj = JSONObject().apply {
                put("id", pkg.id)
                put("fileName", pkg.fileName)
                put("filePath", pkg.filePath)
                put("sizeBytes", pkg.sizeBytes)
                put("createdAtMillis", pkg.createdAtMillis)
                if (pkg.runId != null) put("runId", pkg.runId)
                put("promptExcerpt", pkg.promptExcerpt)
                put("dependencyPaths", JSONArray(pkg.dependencyPaths))
                if (pkg.certificatePath != null) put("certificatePath", pkg.certificatePath)
                put("isImported", pkg.isImported)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_BUILT_PACKAGES, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "lumia_metro_builder_prefs"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_GITHUB_TOKEN = "github_token"
        private const val KEY_GITHUB_OWNER = "github_owner"
        private const val KEY_GITHUB_REPO = "github_repo"
        private const val KEY_PORTAL_URL = "device_portal_url"
        private const val KEY_PORTAL_USERNAME = "device_portal_username"
        private const val KEY_PORTAL_PASSWORD = "device_portal_password"
        private const val KEY_HERE_MAPS_API_KEY = "here_maps_api_key"
        private const val KEY_BUILT_PACKAGES = "built_packages_registry_v1"
    }
}
