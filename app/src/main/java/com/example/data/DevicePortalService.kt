package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.model.BuiltPackage
import com.example.model.DevicePortalInfo
import com.example.model.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ProtocolException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class DevicePortalService(private val context: Context) {

    @Volatile
    private var cachedCsrfToken: String? = null

    // Dedicated client with zero keep-alive pooling so Windows 10 Mobile 14393
    // Device Portal never leaks a 204 body onto the next HTTP status line
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    suspend fun testConnection(
        portalUrl: String,
        username: String,
        password: String
    ): DevicePortalInfo = withContext(Dispatchers.IO) {
        val baseUrl = normalizeAndValidateUrl(portalUrl)
        val request = buildAuthorizedRequest(
            url = "$baseUrl/api/os/info",
            username = username,
            password = password
        ).get().build()

        client.newCall(request).execute().use { response ->
            captureCsrfCookie(response.headers("Set-Cookie"))
            val bodyString = response.body?.string().orEmpty()
            if (response.code == 401) {
                throw IOException("Authentication required (HTTP 401). Set Device Portal Username & Password in Settings.")
            }
            if (!response.isSuccessful) {
                throw IOException("Device Portal returned HTTP ${response.code}: ${bodyString.take(180)}")
            }
            val json = JSONObject(bodyString)
            DevicePortalInfo(
                computerName = json.optString("ComputerName", "Lumia Device"),
                osEdition = json.optString("OsEdition", "Windows 10 Mobile"),
                osVersion = json.optString("OsVersion", "10.0"),
                platform = json.optString("Platform", "ARM")
            )
        }
    }

    suspend fun listInstalledApps(
        portalUrl: String,
        username: String,
        password: String
    ): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeAndValidateUrl(portalUrl)
        val request = buildAuthorizedRequest(
            url = "$baseUrl/api/app/packagemanager/packages",
            username = username,
            password = password
        ).get().build()

        client.newCall(request).execute().use { response ->
            captureCsrfCookie(response.headers("Set-Cookie"))
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Failed to fetch installed apps (HTTP ${response.code}).")
            }
            val root = JSONObject(bodyString)
            val list = root.optJSONArray("InstalledPackages") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i)
                    val fullName = item.optString("PackageFullName", "")
                    val relId = item.optString("PackageRelativeId", "")
                    val name = item.optString("Name", fullName)
                    val publisher = item.optString("Publisher", "")
                    if (fullName.isNotBlank()) {
                        add(
                            InstalledAppInfo(
                                name = name,
                                packageFullName = fullName,
                                packageRelativeId = relId,
                                publisher = publisher
                            )
                        )
                    }
                }
            }.sortedBy { it.name.lowercase() }
        }
    }

    suspend fun installPackage(
        portalUrl: String,
        username: String,
        password: String,
        pkg: BuiltPackage,
        onUploadProgress: (Float) -> Unit,
        onStatusLog: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val baseUrl = normalizeAndValidateUrl(portalUrl)
        val appxFile = File(pkg.filePath)
        if (!appxFile.exists() || !appxFile.isFile) {
            throw IOException("Package file not found on device: ${pkg.fileName}")
        }

        // Prime CSRF token if not yet fetched
        if (cachedCsrfToken == null) {
            runCatching { testConnection(baseUrl, username, password) }
        }

        val encodedFileName = URLEncoder.encode(appxFile.name, "UTF-8").replace("+", "%20")
        val uploadUrl = "$baseUrl/api/app/packagemanager/package?package=$encodedFileName"

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                appxFile.name,
                appxFile.name,
                ProgressFileRequestBody(
                    file = appxFile,
                    contentType = OCTET_STREAM,
                    onProgress = onUploadProgress
                )
            )

        pkg.dependencyPaths.forEach { depPath ->
            val depFile = File(depPath)
            if (depFile.exists() && depFile.isFile) {
                multipartBuilder.addFormDataPart(
                    depFile.name,
                    depFile.name,
                    ProgressFileRequestBody(depFile, OCTET_STREAM) {}
                )
            }
        }

        pkg.certificatePath?.let { certPath ->
            val certFile = File(certPath)
            if (certFile.exists() && certFile.isFile) {
                multipartBuilder.addFormDataPart(
                    certFile.name,
                    certFile.name,
                    ProgressFileRequestBody(certFile, OCTET_STREAM) {}
                )
            }
        }

        onStatusLog("Uploading ${appxFile.name} (${formatBytes(appxFile.length())}) to $baseUrl…")

        val postBuilder = buildAuthorizedRequest(uploadUrl, username, password)
            .post(multipartBuilder.build())
        cachedCsrfToken?.let { csrf ->
            postBuilder.addHeader("X-CSRF-Token", csrf)
        }

        client.newCall(postBuilder.build()).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (response.code == 401) {
                throw IOException("Device Portal rejected credentials (HTTP 401).")
            }
            if (!response.isSuccessful) {
                throw IOException("Upload failed (HTTP ${response.code}): ${bodyString.take(220)}")
            }
        }

        onUploadProgress(1f)
        onStatusLog("Upload accepted. Monitoring Lumia Package Manager installation state…")

        // Poll /api/app/packagemanager/state for ~65 seconds until installation completes
        val stateUrl = "$baseUrl/api/app/packagemanager/state"
        var lastLoggedAttempt = -4
        for (attempt in 1..44) {
            if (!isActive) throw IOException("Deployment cancelled.")
            delay(1_500L)

            val stateRequest = buildAuthorizedRequest(stateUrl, username, password).get().build()
            try {
                client.newCall(stateRequest).execute().use { response ->
                    val bodyString = response.body?.string().orEmpty()
                    val isStillRunningBody = bodyString.contains("Installation is running", ignoreCase = true)

                    when {
                        response.code == 204 || isStillRunningBody -> {
                            if (attempt == 1 || attempt - lastLoggedAttempt >= 4) {
                                lastLoggedAttempt = attempt
                                onStatusLog("Still installing — waiting… (check #$attempt)")
                            }
                        }
                        response.code == 200 -> {
                            if (bodyString.isBlank() ||
                                bodyString.contains("Installation succeeded", ignoreCase = true)
                            ) {
                                onStatusLog("Installation succeeded on Lumia!")
                                return@withContext
                            }
                            val json = runCatching { JSONObject(bodyString) }.getOrNull()
                            if (json == null) {
                                onStatusLog("Installation completed on Lumia.")
                                return@withContext
                            }
                            val success = json.optBoolean("Success", false)
                            val reason = json.optString("Reason", "")
                            val codeText = json.optString("CodeText", "")
                            val code = json.optInt("Code", 0)

                            if (reason.contains("Installation is running", ignoreCase = true)) {
                                if (attempt == 1 || attempt - lastLoggedAttempt >= 4) {
                                    lastLoggedAttempt = attempt
                                    onStatusLog("Still installing — waiting… (check #$attempt)")
                                }
                            } else if (success || reason.contains("Installation succeeded", ignoreCase = true)) {
                                onStatusLog("Installed successfully on Lumia: ${reason.ifBlank { "Installation succeeded" }}")
                                return@withContext
                            } else {
                                val codeLabel = when {
                                    codeText.isNotBlank() -> codeText
                                    code != 0 -> "0x${Integer.toHexString(code).uppercase()}"
                                    else -> ""
                                }
                                val detail = listOf(codeLabel, reason)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" — ")
                                throw IOException(
                                    "Lumia installation failed: ${detail.ifBlank { bodyString.take(200) }}"
                                )
                            }
                        }
                        else -> {
                            throw IOException("Install state check HTTP ${response.code}: ${bodyString.take(180)}")
                        }
                    }
                }
            } catch (e: ProtocolException) {
                val msg = e.message.orEmpty()
                if (msg.contains("Installation is running", ignoreCase = true) ||
                    msg.contains("Unexpected status line", ignoreCase = true)
                ) {
                    if (attempt == 1 || attempt - lastLoggedAttempt >= 4) {
                        lastLoggedAttempt = attempt
                        onStatusLog("Still installing — waiting… (check #$attempt)")
                    }
                    continue
                }
                throw e
            }
        }
        throw IOException("Timed out waiting (~65s) for Lumia Package Manager to finish.")
    }

    suspend fun launchApp(
        portalUrl: String,
        username: String,
        password: String,
        packageRelativeId: String
    ) = withContext(Dispatchers.IO) {
        val baseUrl = normalizeAndValidateUrl(portalUrl)
        val encodedAppId = Base64.encodeToString(
            packageRelativeId.toByteArray(StandardCharsets.UTF_8),
            Base64.NO_WRAP
        )
        val queryParam = URLEncoder.encode(encodedAppId, "UTF-8")
        val url = "$baseUrl/api/taskmanager/app?appid=$queryParam"
        val reqBuilder = buildAuthorizedRequest(url, username, password)
            .post(RequestBody.create(null, ByteArray(0)))
        cachedCsrfToken?.let { reqBuilder.addHeader("X-CSRF-Token", it) }

        client.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to launch app (HTTP ${response.code}).")
            }
        }
    }

    suspend fun importLocalPackage(uri: Uri): BuiltPackage = withContext(Dispatchers.IO) {
        val rawName = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.appx"
        val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .let {
                if (it.endsWith(".appx", true) ||
                    it.endsWith(".appxbundle", true) ||
                    it.endsWith(".msix", true)
                ) it else "$it.appx"
            }

        val importsDir = File(context.filesDir, "imports").apply { mkdirs() }
        val canonicalImports = importsDir.canonicalFile
        val destFile = File(canonicalImports, "${System.currentTimeMillis()}_$safeName").canonicalFile
        if (!destFile.path.startsWith(canonicalImports.path + File.separator)) {
            throw IOException("Invalid import destination path.")
        }

        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to read selected .appx file.")
        inputStream.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        }

        BuiltPackage(
            id = "import_${destFile.name}",
            fileName = safeName,
            filePath = destFile.absolutePath,
            sizeBytes = destFile.length(),
            createdAtMillis = System.currentTimeMillis(),
            runId = null,
            promptExcerpt = "Imported local package",
            isImported = true
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun normalizeAndValidateUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Lumia Device Portal URL is empty. Configure it in Settings." }
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val parsed = try {
            URI(withScheme)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid Lumia Device Portal URL.")
        }
        val scheme = parsed.scheme?.lowercase()
        require(scheme == "http" || scheme == "https") {
            "Device Portal URL must use http:// or https://."
        }
        require(!parsed.host.isNullOrBlank()) { "Device Portal URL is missing a host or IP address." }
        return withScheme
    }

    private fun buildAuthorizedRequest(
        url: String,
        username: String,
        password: String
    ): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("Connection", "close")
        if (username.isNotBlank() || password.isNotBlank()) {
            builder.addHeader("Authorization", Credentials.basic(username.trim(), password))
        }
        cachedCsrfToken?.let { csrf ->
            builder.addHeader("Cookie", "CSRF-Token=$csrf")
        }
        return builder
    }

    private fun captureCsrfCookie(cookies: List<String>) {
        cookies.forEach { header ->
            val match = Regex("""CSRF-Token=([^;]+)""").find(header)
            if (match != null) {
                cachedCsrfToken = match.groupValues[1]
            }
        }
    }

    private class ProgressFileRequestBody(
        private val file: File,
        private val contentType: MediaType,
        private val onProgress: (Float) -> Unit
    ) : RequestBody() {
        override fun contentType(): MediaType = contentType
        override fun contentLength(): Long = file.length()

        override fun writeTo(sink: BufferedSink) {
            val total = file.length().coerceAtLeast(1L)
            file.source().use { source ->
                var uploaded = 0L
                val buffer = okio.Buffer()
                var read: Long
                while (source.read(buffer, 8192L).also { read = it } != -1L) {
                    sink.write(buffer, read)
                    uploaded += read
                    onProgress((uploaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                }
            }
        }
    }

    companion object {
        private val OCTET_STREAM = "application/octet-stream".toMediaType()

        fun formatBytes(bytes: Long): String {
            return when {
                bytes >= 1_048_576L -> String.format("%.2f MB", bytes / 1_048_576.0)
                bytes >= 1_024L -> String.format("%.1f KB", bytes / 1_024.0)
                else -> "$bytes B"
            }
        }
    }
}
