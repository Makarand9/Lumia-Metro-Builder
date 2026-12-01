package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.model.DeployFileRef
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
import java.util.zip.ZipInputStream

data class ImportedDeployBundle(
    val mainPackage: DeployFileRef?,
    val certificate: DeployFileRef?,
    val dependencies: List<DeployFileRef>,
    val sourceLabel: String
)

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

    /**
     * Uploads Main .appx, optional .cer, and all selected Dependency .appx files together in one
     * multipart/form-data POST to /api/app/packagemanager/package?package=<mainAppxFilename>.
     */
    suspend fun installPackageBundle(
        portalUrl: String,
        username: String,
        password: String,
        mainPackage: DeployFileRef,
        certificate: DeployFileRef?,
        dependencies: List<DeployFileRef>,
        onUploadProgress: (Float) -> Unit,
        onStatusLog: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val baseUrl = normalizeAndValidateUrl(portalUrl)
        val appxFile = File(mainPackage.filePath)
        if (!appxFile.exists() || !appxFile.isFile) {
            throw IOException("Main package file not found on device: ${mainPackage.fileName}")
        }

        // Prime CSRF token if not yet fetched
        if (cachedCsrfToken == null) {
            runCatching { testConnection(baseUrl, username, password) }
        }

        val validDeps = dependencies.mapNotNull { dep ->
            val f = File(dep.filePath)
            if (f.exists() && f.isFile) dep.fileName to f else null
        }
        val validCert = certificate?.let { cert ->
            val f = File(cert.filePath)
            if (f.exists() && f.isFile) cert.fileName to f else null
        }

        val totalUploadBytes = appxFile.length() +
            validDeps.sumOf { it.second.length() } +
            (validCert?.second?.length() ?: 0L)
        val safeTotalBytes = totalUploadBytes.coerceAtLeast(1L)
        var cumulativeBytesSent = 0L

        val encodedMainName = URLEncoder.encode(mainPackage.fileName, "UTF-8").replace("+", "%20")
        val uploadUrl = "$baseUrl/api/app/packagemanager/package?package=$encodedMainName"

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                mainPackage.fileName,
                mainPackage.fileName,
                ProgressFileRequestBody(
                    file = appxFile,
                    contentType = OCTET_STREAM
                ) { chunkBytes ->
                    cumulativeBytesSent += chunkBytes
                    onUploadProgress((cumulativeBytesSent.toFloat() / safeTotalBytes.toFloat()).coerceIn(0f, 1f))
                }
            )

        validDeps.forEach { (depName, depFile) ->
            multipartBuilder.addFormDataPart(
                depName,
                depName,
                ProgressFileRequestBody(depFile, OCTET_STREAM) { chunkBytes ->
                    cumulativeBytesSent += chunkBytes
                    onUploadProgress((cumulativeBytesSent.toFloat() / safeTotalBytes.toFloat()).coerceIn(0f, 1f))
                }
            )
        }

        validCert?.let { (certName, certFile) ->
            multipartBuilder.addFormDataPart(
                certName,
                certName,
                ProgressFileRequestBody(certFile, OCTET_STREAM) { chunkBytes ->
                    cumulativeBytesSent += chunkBytes
                    onUploadProgress((cumulativeBytesSent.toFloat() / safeTotalBytes.toFloat()).coerceIn(0f, 1f))
                }
            )
        }

        val partsSummary = buildList {
            add(mainPackage.fileName)
            if (validCert != null) add("1 cert")
            if (validDeps.isNotEmpty()) add("${validDeps.size} dep(s)")
        }.joinToString(" + ")

        onStatusLog("Uploading $partsSummary (${formatBytes(totalUploadBytes)}) to $baseUrl…")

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

    /**
     * Imports a single file (.appx, .appxbundle, .cer) into cacheDir for an individual Deploy slot.
     */
    suspend fun importSingleSlotFile(uri: Uri, fallbackExt: String): DeployFileRef = withContext(Dispatchers.IO) {
        val rawName = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}$fallbackExt"
        val safeName = sanitizeFileName(rawName, fallbackExt)
        val destDir = File(context.cacheDir, "deploy_slots").apply { mkdirs() }
        val canonicalDir = destDir.canonicalFile
        val destFile = File(canonicalDir, "${System.currentTimeMillis()}_$safeName").canonicalFile
        if (!destFile.path.startsWith(canonicalDir.path + File.separator)) {
            throw IOException("Invalid destination path.")
        }

        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to read selected file.")
        inputStream.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        }

        DeployFileRef(
            fileName = safeName,
            filePath = destFile.absolutePath,
            sizeBytes = destFile.length()
        )
    }

    /**
     * Imports either a GitHub Actions artifact .zip (auto-extracting into cacheDir and auto-filling
     * Main .appx, .cer, and every .appx inside Dependencies/arm/ or Dependencies/) OR a single .appx/.cer file.
     */
    suspend fun importLocalZipOrAppx(uri: Uri): ImportedDeployBundle = withContext(Dispatchers.IO) {
        val rawName = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.appx"
        val lowerName = rawName.lowercase()

        if (lowerName.endsWith(".zip")) {
            val extractRoot = File(context.cacheDir, "imported_zips/zip_${System.currentTimeMillis()}").apply { mkdirs() }
            val tempZip = File(extractRoot, "bundle.zip")
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected .zip file.")
            inputStream.use { input ->
                FileOutputStream(tempZip).use { output ->
                    input.copyTo(output)
                }
            }

            val extracted = extractZipSafely(tempZip, extractRoot)
            tempZip.delete()

            val appxFiles = extracted.filter { f ->
                val n = f.name.lowercase()
                n.endsWith(".appx") || n.endsWith(".appxbundle") || n.endsWith(".msix") || n.endsWith(".msixbundle")
            }

            val mainFile = appxFiles
                .filterNot { it.path.contains("dependencies", ignoreCase = true) }
                .sortedWith(
                    compareByDescending<File> { it.name.endsWith(".appxbundle", ignoreCase = true) }
                        .thenByDescending { it.length() }
                )
                .firstOrNull()
                ?: appxFiles.maxByOrNull { it.length() }

            val armDeps = appxFiles.filter { f ->
                f.canonicalPath != mainFile?.canonicalPath &&
                    (f.path.contains("dependencies/arm/", ignoreCase = true) ||
                        f.path.contains("dependencies\\arm\\", ignoreCase = true))
            }
            val depFiles = if (armDeps.isNotEmpty()) {
                armDeps
            } else {
                appxFiles.filter { f ->
                    f.canonicalPath != mainFile?.canonicalPath &&
                        f.path.contains("dependencies", ignoreCase = true)
                }
            }

            val certFile = extracted.firstOrNull { it.name.endsWith(".cer", ignoreCase = true) }

            return@withContext ImportedDeployBundle(
                mainPackage = mainFile?.toDeployRef(),
                certificate = certFile?.toDeployRef(),
                dependencies = depFiles.map { it.toDeployRef() },
                sourceLabel = rawName
            )
        }

        if (lowerName.endsWith(".cer")) {
            val certRef = importSingleSlotFile(uri, ".cer")
            return@withContext ImportedDeployBundle(
                mainPackage = null,
                certificate = certRef,
                dependencies = emptyList(),
                sourceLabel = rawName
            )
        }

        val mainRef = importSingleSlotFile(uri, ".appx")
        ImportedDeployBundle(
            mainPackage = mainRef,
            certificate = null,
            dependencies = emptyList(),
            sourceLabel = rawName
        )
    }

    private fun File.toDeployRef(): DeployFileRef {
        return DeployFileRef(
            fileName = name,
            filePath = absolutePath,
            sizeBytes = length()
        )
    }

    private fun extractZipSafely(zipFile: File, targetDir: File): List<File> {
        val extracted = mutableListOf<File>()
        val canonicalTargetDir = targetDir.canonicalFile
        val canonicalPrefix = canonicalTargetDir.path + File.separator

        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            var totalBytes = 0L
            while (entry != null) {
                val outFile = File(canonicalTargetDir, entry.name).canonicalFile
                if (!outFile.path.startsWith(canonicalPrefix)) {
                    throw IOException("Blocked unsafe ZIP entry path: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        val buffer = ByteArray(8192)
                        var len: Int
                        while (zis.read(buffer).also { len = it } != -1) {
                            totalBytes += len
                            if (totalBytes > MAX_EXTRACT_BYTES) {
                                throw IOException("ZIP archive exceeds safe extraction limit.")
                            }
                            fos.write(buffer, 0, len)
                        }
                    }
                    extracted.add(outFile)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return extracted
    }

    private fun sanitizeFileName(raw: String, fallbackExt: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val hasKnownExt = cleaned.endsWith(".appx", true) ||
            cleaned.endsWith(".appxbundle", true) ||
            cleaned.endsWith(".msix", true) ||
            cleaned.endsWith(".cer", true)
        return if (hasKnownExt) cleaned else "$cleaned$fallbackExt"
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
        private val onBytesWritten: (Long) -> Unit
    ) : RequestBody() {
        override fun contentType(): MediaType = contentType
        override fun contentLength(): Long = file.length()

        override fun writeTo(sink: BufferedSink) {
            file.source().use { source ->
                val buffer = okio.Buffer()
                var read: Long
                while (source.read(buffer, 8192L).also { read = it } != -1L) {
                    sink.write(buffer, read)
                    onBytesWritten(read)
                }
            }
        }
    }

    companion object {
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
        private const val MAX_EXTRACT_BYTES = 250L * 1024L * 1024L

        fun formatBytes(bytes: Long): String {
            return when {
                bytes >= 1_048_576L -> String.format("%.2f MB", bytes / 1_048_576.0)
                bytes >= 1_024L -> String.format("%.1f KB", bytes / 1_024.0)
                else -> "$bytes B"
            }
        }
    }
}
