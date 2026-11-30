package com.example.data

import android.content.Context
import android.util.Base64
import com.example.model.BuiltPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class GitHubCommitResult(
    val path: String,
    val commitSha: String
)

data class WorkflowRunSummary(
    val id: Long,
    val status: String,
    val conclusion: String?,
    val headSha: String,
    val htmlUrl: String,
    val name: String
)

class GitHubCompilerService(private val context: Context) {

    private val apiClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    // Dedicated client with followRedirects(false) so GitHub's 302 to Azure Blob never leaks Authorization header
    private val noRedirectClient: OkHttpClient = apiClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    suspend fun detectTemplateNamespace(
        token: String,
        owner: String,
        repo: String
    ): String = withContext(Dispatchers.IO) {
        val url = "$GITHUB_API/repos/${encodePathSegment(owner)}/${encodePathSegment(repo)}/contents/$XAML_PATH"
        val request = baseRequest(url, token).get().build()
        try {
            apiClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext DEFAULT_UWP_NAMESPACE
                val json = JSONObject(response.body?.string().orEmpty())
                val contentB64 = json.optString("content", "").replace("\n", "").replace("\r", "")
                if (contentB64.isBlank()) return@withContext DEFAULT_UWP_NAMESPACE
                val decoded = String(Base64.decode(contentB64, Base64.DEFAULT), StandardCharsets.UTF_8)
                val regex = Regex("""x:Class\s*=\s*"([A-Za-z_][A-Za-z0-9_.]*)\.MainPage"""")
                val match = regex.find(decoded)
                match?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: DEFAULT_UWP_NAMESPACE
            }
        } catch (_: Exception) {
            DEFAULT_UWP_NAMESPACE
        }
    }

    suspend fun commitFile(
        token: String,
        owner: String,
        repo: String,
        repoPath: String,
        content: String,
        commitMessage: String
    ): GitHubCommitResult = withContext(Dispatchers.IO) {
        val cleanOwner = encodePathSegment(owner.trim())
        val cleanRepo = encodePathSegment(repo.trim())
        val encodedPath = repoPath.split("/").joinToString("/") { encodePathSegment(it) }
        val url = "$GITHUB_API/repos/$cleanOwner/$cleanRepo/contents/$encodedPath"

        // Step 1: GET current SHA (null if file does not exist yet)
        val currentSha = fetchExistingFileSha(url, token)

        // Step 2: PUT Base64 content
        val base64Content = Base64.encodeToString(
            content.toByteArray(StandardCharsets.UTF_8),
            Base64.NO_WRAP
        )

        val payload = JSONObject().apply {
            put("message", commitMessage)
            put("content", base64Content)
            if (currentSha != null) {
                put("sha", currentSha)
            }
        }

        val putRequest = baseRequest(url, token)
            .put(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        apiClient.newCall(putRequest).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(
                    "GitHub PUT $repoPath failed (HTTP ${response.code}): ${extractGitHubMessage(bodyString)}"
                )
            }
            val json = JSONObject(bodyString)
            val commitSha = json.optJSONObject("commit")?.optString("sha", "").orEmpty()
            GitHubCommitResult(path = repoPath, commitSha = commitSha)
        }
    }

    suspend fun pollLatestWorkflowUntilCompleted(
        token: String,
        owner: String,
        repo: String,
        expectedHeadSha: String,
        onPollUpdate: (attempt: Int, run: WorkflowRunSummary?) -> Unit
    ): WorkflowRunSummary = withContext(Dispatchers.IO) {
        val cleanOwner = encodePathSegment(owner.trim())
        val cleanRepo = encodePathSegment(repo.trim())
        val url = "$GITHUB_API/repos/$cleanOwner/$cleanRepo/actions/runs?per_page=1"

        // Brief initial grace period so GitHub Actions registers the push event
        delay(3_500L)

        var attempt = 0
        var matchedRunSeen = false

        while (isActive && attempt < MAX_POLL_ATTEMPTS) {
            attempt++
            val run = fetchLatestRun(url, token)

            if (run != null) {
                val matchesCommit = expectedHeadSha.isBlank() ||
                    run.headSha.equals(expectedHeadSha, ignoreCase = true)

                if (matchesCommit) {
                    matchedRunSeen = true
                }

                onPollUpdate(attempt, run)

                // Wait for the newly triggered run if previous run is already completed
                if (run.status.equals("completed", ignoreCase = true) &&
                    (matchedRunSeen || attempt >= 3)
                ) {
                    return@withContext run
                }
            } else {
                onPollUpdate(attempt, null)
            }

            delay(POLL_INTERVAL_MS)
        }

        throw IOException("Timed out waiting for GitHub Actions build after ${MAX_POLL_ATTEMPTS * 10}s.")
    }

    suspend fun downloadAndExtractAppxArtifact(
        token: String,
        owner: String,
        repo: String,
        runId: Long,
        promptExcerpt: String,
        onStatus: (String) -> Unit
    ): BuiltPackage = withContext(Dispatchers.IO) {
        val cleanOwner = encodePathSegment(owner.trim())
        val cleanRepo = encodePathSegment(repo.trim())
        val artifactsUrl = "$GITHUB_API/repos/$cleanOwner/$cleanRepo/actions/runs/$runId/artifacts"

        val artifactsRequest = baseRequest(artifactsUrl, token).get().build()
        val (artifactName, downloadUrl) = apiClient.newCall(artifactsRequest).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(
                    "Failed to list build artifacts (HTTP ${response.code}): ${extractGitHubMessage(bodyString)}"
                )
            }
            val json = JSONObject(bodyString)
            val artifacts = json.optJSONArray("artifacts")
            if (artifacts == null || artifacts.length() == 0) {
                throw IOException("Workflow run #$runId produced no downloadable artifacts.")
            }

            var selected: JSONObject? = null
            for (i in 0 until artifacts.length()) {
                val candidate = artifacts.getJSONObject(i)
                if (candidate.optBoolean("expired", false)) continue
                val name = candidate.optString("name", "")
                if (name.contains("appx", ignoreCase = true) ||
                    name.contains("uwp", ignoreCase = true) ||
                    name.contains("lumia", ignoreCase = true) ||
                    name.contains("package", ignoreCase = true) ||
                    name.contains("arm", ignoreCase = true)
                ) {
                    selected = candidate
                    break
                }
                if (selected == null) selected = candidate
            }

            val chosen = selected ?: throw IOException("All artifacts for run #$runId are expired.")
            val name = chosen.optString("name", "uwp-artifact")
            val archiveUrl = chosen.optString("archive_download_url", "")
            if (archiveUrl.isBlank()) {
                throw IOException("Artifact \"$name\" has no archive_download_url.")
            }
            name to archiveUrl
        }

        onStatus("Downloading artifact \"$artifactName\"…")

        val buildsRoot = File(context.filesDir, "builds").apply { mkdirs() }
        val runDir = File(buildsRoot, "run_${runId}_${System.currentTimeMillis()}").apply { mkdirs() }
        val zipFile = File(runDir, "artifact.zip")

        downloadArtifactZip(token = token, archiveDownloadUrl = downloadUrl, destination = zipFile)

        onStatus("Extracting .appx package archive…")
        val extractedFiles = extractZipSafely(zipFile, runDir)
        zipFile.delete()

        val appxCandidates = extractedFiles.filter { file ->
            val lower = file.name.lowercase()
            lower.endsWith(".appx") || lower.endsWith(".appxbundle") || lower.endsWith(".msix") || lower.endsWith(".msixbundle")
        }

        if (appxCandidates.isEmpty()) {
            throw IOException(
                "Artifact \"$artifactName\" was downloaded, but contained no .appx or .appxbundle file."
            )
        }

        // Prefer main bundle/appx outside Dependencies/ folder
        val mainPackage = appxCandidates
            .filterNot { it.path.contains("dependencies", ignoreCase = true) }
            .sortedWith(
                compareByDescending<File> { it.name.endsWith(".appxbundle", ignoreCase = true) }
                    .thenByDescending { it.length() }
            )
            .firstOrNull()
            ?: appxCandidates.maxByOrNull { it.length() }!!

        val dependencies = appxCandidates.filter { file ->
            file.canonicalPath != mainPackage.canonicalPath &&
                (file.path.contains("dependencies", ignoreCase = true) ||
                    file.path.contains("arm", ignoreCase = true))
        }.map { it.absolutePath }

        val certFile = extractedFiles.firstOrNull { it.name.endsWith(".cer", ignoreCase = true) }

        BuiltPackage(
            id = "run_${runId}_${mainPackage.name}",
            fileName = mainPackage.name,
            filePath = mainPackage.absolutePath,
            sizeBytes = mainPackage.length(),
            createdAtMillis = System.currentTimeMillis(),
            runId = runId,
            promptExcerpt = promptExcerpt.trim().take(100),
            dependencyPaths = dependencies,
            certificatePath = certFile?.absolutePath,
            isImported = false
        )
    }

    private fun fetchExistingFileSha(url: String, token: String): String? {
        val getRequest = baseRequest(url, token).get().build()
        apiClient.newCall(getRequest).execute().use { response ->
            if (response.code == 404) return null
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(
                    "GitHub GET file SHA failed (HTTP ${response.code}): ${extractGitHubMessage(bodyString)}"
                )
            }
            val json = JSONObject(bodyString)
            return json.optString("sha", "").takeIf { it.isNotBlank() }
        }
    }

    private fun fetchLatestRun(url: String, token: String): WorkflowRunSummary? {
        val request = baseRequest(url, token).get().build()
        apiClient.newCall(request).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(
                    "GitHub Actions poll failed (HTTP ${response.code}): ${extractGitHubMessage(bodyString)}"
                )
            }
            val json = JSONObject(bodyString)
            val runs = json.optJSONArray("workflow_runs") ?: return null
            if (runs.length() == 0) return null
            val first = runs.getJSONObject(0)
            return WorkflowRunSummary(
                id = first.optLong("id", 0L),
                status = first.optString("status", "unknown"),
                conclusion = if (first.isNull("conclusion")) null else first.optString("conclusion"),
                headSha = first.optString("head_sha", ""),
                htmlUrl = first.optString("html_url", ""),
                name = first.optString("name", "UWP Build")
            )
        }
    }

    private fun downloadArtifactZip(token: String, archiveDownloadUrl: String, destination: File) {
        val initialRequest = baseRequest(archiveDownloadUrl, token).get().build()
        noRedirectClient.newCall(initialRequest).execute().use { response ->
            when (response.code) {
                in 300..399 -> {
                    val redirectLocation = response.header("Location")
                        ?: throw IOException("GitHub artifact redirect missing Location header.")
                    if (!redirectLocation.startsWith("https://", ignoreCase = true)) {
                        throw IOException("Blocked non-HTTPS artifact redirect URL.")
                    }
                    // Download from signed Azure Blob URL WITHOUT GitHub Authorization header
                    val blobRequest = Request.Builder()
                        .url(redirectLocation)
                        .addHeader("User-Agent", USER_AGENT)
                        .get()
                        .build()
                    downloadClient.newCall(blobRequest).execute().use { blobResponse ->
                        if (!blobResponse.isSuccessful) {
                            throw IOException("Artifact download failed (HTTP ${blobResponse.code}).")
                        }
                        val body = blobResponse.body ?: throw IOException("Artifact response body was empty.")
                        body.byteStream().use { input ->
                            FileOutputStream(destination).use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                }
                in 200..299 -> {
                    val body = response.body ?: throw IOException("Artifact response body was empty.")
                    body.byteStream().use { input ->
                        FileOutputStream(destination).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
                else -> {
                    val err = extractGitHubMessage(response.body?.string().orEmpty())
                    throw IOException("Artifact download rejected (HTTP ${response.code}): $err")
                }
            }
        }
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
                                throw IOException("Artifact exceeds maximum safe extraction size.")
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

    private fun baseRequest(url: String, token: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${token.trim()}")
            .addHeader("Accept", "application/vnd.github+json")
            .addHeader("X-GitHub-Api-Version", "2022-11-28")
            .addHeader("User-Agent", USER_AGENT)
    }

    private fun encodePathSegment(segment: String): String {
        return URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }

    private fun extractGitHubMessage(body: String): String {
        return try {
            JSONObject(body).optString("message", "").ifBlank { body.take(200) }
        } catch (_: Exception) {
            body.take(200).ifBlank { "Unknown GitHub API error" }
        }
    }

    companion object {
        private const val GITHUB_API = "https://api.github.com"
        private const val USER_AGENT = "Lumia-Metro-Builder-Android"
        const val XAML_PATH = "uwp-template/MainPage.xaml"
        const val CS_PATH = "uwp-template/MainPage.xaml.cs"
        private const val DEFAULT_UWP_NAMESPACE = "LumiaApp"
        private const val POLL_INTERVAL_MS = 10_000L
        private const val MAX_POLL_ATTEMPTS = 60 // Up to 10 minutes
        private const val MAX_EXTRACT_BYTES = 250L * 1024L * 1024L // 250 MB safety cap
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
