package com.example.data

import android.content.Context
import android.util.Base64
import com.example.model.AppIdentityHelper
import com.example.model.BuiltPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class GitHubCommitResult(
    val commitSha: String,
    val branch: String,
    val filesCommitted: List<String>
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

    suspend fun fetchTextFileIfExists(
        token: String,
        owner: String,
        repo: String,
        repoPath: String
    ): String? = withContext(Dispatchers.IO) {
        val cleanOwner = encodePathSegment(owner.trim())
        val cleanRepo = encodePathSegment(repo.trim())
        val encodedPath = repoPath.split("/").joinToString("/") { encodePathSegment(it) }
        val url = "$GITHUB_API/repos/$cleanOwner/$cleanRepo/contents/$encodedPath"
        val request = baseRequest(url, token).get().build()
        try {
            apiClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val json = JSONObject(response.body?.string().orEmpty())
                val contentB64 = json.optString("content", "").replace("\n", "").replace("\r", "")
                if (contentB64.isBlank()) return@withContext null
                String(Base64.decode(contentB64, Base64.DEFAULT), StandardCharsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Atomically commits MainPage.xaml, MainPage.xaml.cs, and Package.appxmanifest in ONE GitHub commit
     * via the Git Data API so GitHub Actions triggers a single clean build with all 3 files in sync.
     */
    suspend fun commitFilesAtomically(
        token: String,
        owner: String,
        repo: String,
        files: Map<String, String>,
        commitMessage: String
    ): GitHubCommitResult = withContext(Dispatchers.IO) {
        val cleanOwner = encodePathSegment(owner.trim())
        val cleanRepo = encodePathSegment(repo.trim())
        val repoBase = "$GITHUB_API/repos/$cleanOwner/$cleanRepo"

        // 1. Discover default branch
        val defaultBranch = apiClient.newCall(baseRequest(repoBase, token).get().build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("GitHub repo lookup failed (HTTP ${resp.code}): ${extractGitHubMessage(body)}")
            }
            JSONObject(body).optString("default_branch", "main").ifBlank { "main" }
        }

        // 2. Get current HEAD commit SHA on default branch
        val refUrl = "$repoBase/git/ref/heads/${encodePathSegment(defaultBranch)}"
        val headCommitSha = apiClient.newCall(baseRequest(refUrl, token).get().build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("GitHub ref lookup failed (HTTP ${resp.code}): ${extractGitHubMessage(body)}")
            }
            JSONObject(body).getJSONObject("object").getString("sha")
        }

        // 3. Get base tree SHA from HEAD commit
        val commitUrl = "$repoBase/git/commits/$headCommitSha"
        val baseTreeSha = apiClient.newCall(baseRequest(commitUrl, token).get().build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("GitHub commit lookup failed (HTTP ${resp.code}): ${extractGitHubMessage(body)}")
            }
            JSONObject(body).getJSONObject("tree").getString("sha")
        }

        // 4. Create new tree containing all updated files
        val treeEntries = JSONArray()
        files.forEach { (path, content) ->
            treeEntries.put(
                JSONObject().apply {
                    put("path", path)
                    put("mode", "100644")
                    put("type", "blob")
                    put("content", content)
                }
            )
        }
        val treePayload = JSONObject().apply {
            put("base_tree", baseTreeSha)
            put("tree", treeEntries)
        }
        val newTreeSha = apiClient.newCall(
            baseRequest("$repoBase/git/trees", token)
                .post(treePayload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        ).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("GitHub tree creation failed (HTTP ${resp.code}): ${extractGitHubMessage(body)}")
            }
            JSONObject(body).getString("sha")
        }

        // 5. Create single commit referencing the new tree
        val newCommitPayload = JSONObject().apply {
            put("message", commitMessage)
            put("tree", newTreeSha)
            put("parents", JSONArray().put(headCommitSha))
        }
        val newCommitSha = apiClient.newCall(
            baseRequest("$repoBase/git/commits", token)
                .post(newCommitPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        ).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("GitHub commit creation failed (HTTP ${resp.code}): ${extractGitHubMessage(body)}")
            }
            JSONObject(body).getString("sha")
        }

        // 6. Fast-forward branch ref to the new commit
        val patchRefPayload = JSONObject().apply {
            put("sha", newCommitSha)
            put("force", false)
        }
        val patchRefUrl = "$repoBase/git/refs/heads/${encodePathSegment(defaultBranch)}"
        apiClient.newCall(
            baseRequest(patchRefUrl, token)
                .patch(patchRefPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        ).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("GitHub branch update failed (HTTP ${resp.code}): ${extractGitHubMessage(body)}")
            }
        }

        GitHubCommitResult(
            commitSha = newCommitSha,
            branch = defaultBranch,
            filesCommitted = files.keys.toList()
        )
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
        appName: String,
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
            // First priority: exact lumia-appx-arm artifact
            for (i in 0 until artifacts.length()) {
                val candidate = artifacts.getJSONObject(i)
                if (candidate.optBoolean("expired", false)) continue
                val name = candidate.optString("name", "")
                if (name.equals("lumia-appx-arm", ignoreCase = true)) {
                    selected = candidate
                    break
                }
            }
            // Fallback priority: any appx / uwp / lumia / arm artifact
            if (selected == null) {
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
            }

            val chosen = selected ?: throw IOException("All artifacts for run #$runId are expired.")
            val name = chosen.optString("name", "lumia-appx-arm")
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
            lower.endsWith(".appx") || lower.endsWith(".appxbundle") ||
                lower.endsWith(".msix") || lower.endsWith(".msixbundle")
        }

        if (appxCandidates.isEmpty()) {
            throw IOException(
                "Artifact \"$artifactName\" was downloaded, but contained no .appx or .appxbundle file."
            )
        }

        val rawMainPackage = appxCandidates
            .filterNot { it.path.contains("dependencies", ignoreCase = true) }
            .sortedWith(
                compareByDescending<File> { it.name.endsWith(".appxbundle", ignoreCase = true) }
                    .thenByDescending { it.length() }
            )
            .firstOrNull()
            ?: appxCandidates.maxByOrNull { it.length() }!!

        // Rename extracted main package locally to <SafeName>_ARM.appx (or .appxbundle)
        val safeName = AppIdentityHelper.toSafePackageSuffix(appName)
        val ext = if (rawMainPackage.name.endsWith(".appxbundle", ignoreCase = true)) {
            ".appxbundle"
        } else {
            ".appx"
        }
        val renamedFileName = "${safeName}_ARM$ext"
        val renamedTarget = File(runDir, renamedFileName)
        val finalMainPackage = if (rawMainPackage.canonicalPath != renamedTarget.canonicalPath) {
            if (renamedTarget.exists()) renamedTarget.delete()
            if (rawMainPackage.renameTo(renamedTarget)) {
                renamedTarget
            } else {
                rawMainPackage.copyTo(renamedTarget, overwrite = true)
                rawMainPackage.delete()
                renamedTarget
            }
        } else {
            rawMainPackage
        }

        // Prefer Dependencies/arm/ first, else all .appx inside Dependencies/
        val armDeps = appxCandidates.filter { file ->
            file.canonicalPath != rawMainPackage.canonicalPath &&
                file.canonicalPath != finalMainPackage.canonicalPath &&
                (file.path.contains("dependencies/arm/", ignoreCase = true) ||
                    file.path.contains("dependencies\\arm\\", ignoreCase = true))
        }
        val allDeps = if (armDeps.isNotEmpty()) {
            armDeps
        } else {
            appxCandidates.filter { file ->
                file.canonicalPath != rawMainPackage.canonicalPath &&
                    file.canonicalPath != finalMainPackage.canonicalPath &&
                    file.path.contains("dependencies", ignoreCase = true)
            }
        }.map { it.absolutePath }

        val certFile = extractedFiles.firstOrNull { it.name.endsWith(".cer", ignoreCase = true) }

        onStatus("Renamed package to ${finalMainPackage.name} (${allDeps.size} dependencies).")

        BuiltPackage(
            id = "run_${runId}_${finalMainPackage.name}",
            fileName = finalMainPackage.name,
            filePath = finalMainPackage.absolutePath,
            sizeBytes = finalMainPackage.length(),
            createdAtMillis = System.currentTimeMillis(),
            runId = runId,
            promptExcerpt = "$appName — ${promptExcerpt.trim().take(80)}",
            dependencyPaths = allDeps,
            certificatePath = certFile?.absolutePath,
            isImported = false
        )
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
        const val MANIFEST_PATH = "uwp-template/Package.appxmanifest"
        private const val POLL_INTERVAL_MS = 10_000L
        private const val MAX_POLL_ATTEMPTS = 60
        private const val MAX_EXTRACT_BYTES = 250L * 1024L * 1024L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
