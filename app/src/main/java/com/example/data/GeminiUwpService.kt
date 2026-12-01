package com.example.data

import com.example.model.AppSettings
import com.example.model.ChatMessage
import com.example.model.ChatRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class GeneratedHtmlResult(
    val indexHtml: String,
    val summary: String,
    val suggestedAppName: String?,
    val modelUsed: String
)

class GeminiUwpService {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun generateMetroHtmlApp(
        apiKey: String,
        history: List<ChatMessage>,
        latestUserMessage: String,
        currentIndexHtml: String?,
        appName: String,
        hereMapsApiKey: String,
        modelId: String = AppSettings.DEFAULT_GEMINI_MODEL,
        onModelFallback: (failedModel: String, httpCode: Int, reason: String, nextModel: String) -> Unit = { _, _, _, _ -> }
    ): GeneratedHtmlResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Gemini API Key is missing. Configure it in Settings." }
        require(latestUserMessage.isNotBlank()) { "Describe your Windows Phone app or change request first." }

        val sanitizedModel = sanitizeModelId(modelId)
        val fallbackChain = buildFallbackChain(sanitizedModel)
        val systemInstruction = buildMetroHtmlSystemInstruction()

        val contentsArray = JSONArray()
        // Include recent multi-turn chat context (excluding error messages)
        history.filterNot { it.isError }.takeLast(8).forEach { msg ->
            val role = if (msg.role == ChatRole.USER) "user" else "model"
            contentsArray.put(
                JSONObject().apply {
                    put("role", role)
                    put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                }
            )
        }

        val composedTurn = buildUserTurnPrompt(
            latestUserMessage = latestUserMessage,
            currentIndexHtml = currentIndexHtml,
            appName = appName,
            hereMapsApiKey = hereMapsApiKey
        )
        contentsArray.put(
            JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", composedTurn)))
            }
        )

        val requestPayload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                }
            )
            put("contents", contentsArray)
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.25)
                    put("responseMimeType", "application/json")
                    put(
                        "responseSchema",
                        JSONObject().apply {
                            put("type", "OBJECT")
                            put(
                                "properties",
                                JSONObject().apply {
                                    put("index.html", JSONObject().put("type", "STRING"))
                                    put("summary", JSONObject().put("type", "STRING"))
                                    put("suggestedAppName", JSONObject().put("type", "STRING"))
                                }
                            )
                            put(
                                "required",
                                JSONArray().put("index.html").put("summary")
                            )
                        }
                    )
                }
            )
        }

        val payloadString = requestPayload.toString()
        var lastRetryableError: IOException? = null

        for (index in fallbackChain.indices) {
            val currentModel = fallbackChain[index]
            val endpoint = "$GEMINI_MODELS_BASE/$currentModel:generateContent"
            val request = Request.Builder()
                .url(endpoint)
                .addHeader("x-goog-api-key", cleanKey)
                .addHeader("Content-Type", "application/json")
                .post(payloadString.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val result = client.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiError = parseApiError(bodyString)
                    if (response.code == 503 || response.code == 429) {
                        val nextModel = fallbackChain.getOrNull(index + 1)
                        lastRetryableError = IOException(
                            "Gemini API HTTP ${response.code} on $currentModel: $apiError"
                        )
                        if (nextModel != null) {
                            onModelFallback(currentModel, response.code, apiError, nextModel)
                            return@use null
                        }
                        throw IOException(
                            "All Gemini fallback models returned 503/429 (last: $currentModel HTTP ${response.code}: $apiError)"
                        )
                    }
                    throw IOException("Gemini API HTTP ${response.code} ($currentModel): $apiError")
                }

                val root = JSONObject(bodyString)
                val candidates = root.optJSONArray("candidates")
                    ?: throw IOException("Gemini ($currentModel) returned no candidates.")
                if (candidates.length() == 0) {
                    throw IOException("Gemini ($currentModel) returned an empty candidates list.")
                }

                val content = candidates.getJSONObject(0).optJSONObject("content")
                    ?: throw IOException("Gemini ($currentModel) candidate missing content block.")
                val parts = content.optJSONArray("parts")
                    ?: throw IOException("Gemini ($currentModel) candidate missing text parts.")

                val combinedText = buildString {
                    for (i in 0 until parts.length()) {
                        val partText = parts.getJSONObject(i).optString("text", "")
                        if (partText.isNotEmpty()) append(partText)
                    }
                }.trim()

                val parsedJson = extractJsonObject(combinedText)
                val html = parsedJson.optString("index.html", "").trim()
                val summary = parsedJson.optString("summary", "").trim()
                    .ifBlank { "Updated Lumia Metro HTML5 app." }
                val suggestedName = parsedJson.optString("suggestedAppName", "")
                    .trim()
                    .takeIf { it.isNotBlank() }

                if (html.isEmpty()) {
                    throw IOException("Gemini ($currentModel) JSON response missing non-empty \"index.html\".")
                }

                GeneratedHtmlResult(
                    indexHtml = html,
                    summary = summary,
                    suggestedAppName = suggestedName,
                    modelUsed = currentModel
                )
            }

            if (result != null) {
                return@withContext result
            }
            delay(750L)
        }

        throw lastRetryableError ?: IOException("Gemini code generation failed across all fallback models.")
    }

    private fun buildFallbackChain(selectedModel: String): List<String> {
        val ordered = AppSettings.AVAILABLE_GEMINI_MODELS
        val matchIdx = ordered.indexOfFirst { it.equals(selectedModel, ignoreCase = true) }
        return if (matchIdx >= 0) {
            ordered.subList(matchIdx, ordered.size)
        } else {
            listOf(selectedModel) + ordered
        }
    }

    private fun buildMetroHtmlSystemInstruction(): String {
        return """
You are a senior Windows Phone / Lumia Metro UI engineer creating complete, production-ready, NO-STUB single-file HTML5/CSS/ES5-JavaScript applications (`index.html`) that run identically inside Android WebView Preview AND Windows 10 Mobile (SDK 10.0.10586.0 EdgeHTML WebView).

STRICT OUTPUT FORMAT:
- Return ONLY a single valid JSON object with keys:
  - "index.html": Complete self-contained HTML5 document (`<!DOCTYPE html>...</html>`) with all CSS in `<style>` and all JS in `<script>`.
  - "summary": A concise 1–3 sentence summary of what you built or changed.
  - "suggestedAppName": Short 1–3 word Windows Phone app title (e.g., "HERE Maps", "Metro Notes").
- Do NOT include markdown fences or extra text outside the JSON object.

STRICT ES5 JAVASCRIPT RULES (CRITICAL FOR WINDOWS 10 MOBILE 10586 EDGEHTML):
- Write 100% STRICT ES5 JavaScript ONLY:
  - Use ONLY `var` (NEVER `let`, NEVER `const`).
  - Use ONLY `function(...) { ... }` (NEVER arrow functions `=>`).
  - Use ONLY string concatenation `"a" + b` (NEVER template literals with backticks).
  - Use ONLY `XMLHttpRequest` for network requests (NEVER `fetch`, NEVER `async`/`await`, NEVER `Promise`, NEVER `class`, NEVER destructuring, NEVER spread `...`, NEVER default function parameters).
  - Wrap all external calls, JSON parsing, and localStorage calls in `try { ... } catch (e) { ... }`.
  - NO PLACEHOLDERS OR STUBS: Every button, pivot tab, toggle, search, map control, and feature MUST be fully implemented and interactive immediately.

AUTHENTIC LUMIA METRO UI DESIGN:
- Pure OLED black background (`#000000`), `#1A1A1A` tile surfaces, `#2E2E2E` hairline borders.
- Primary accents: Lumia Teal (`#00ABA9`) and Metro Cobalt Blue (`#0078D7`).
- Sharp `0px` corners everywhere (`border-radius: 0 !important;`).
- Typography: `font-family: "Segoe WP", "Segoe UI", "Open Sans", sans-serif;` with large light lowercase Metro pivot headers (`32px`, `font-weight: 300`), crisp uppercase micro-labels (`11px`, `letter-spacing: 1.2px`), and generous touch targets (`min-height: 44px`).
- Responsive mobile viewport: `<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">`.
- Include a Metro Pivot navigation bar at the top AND a `settings` pivot tab with a working "Vibration Haptics" toggle wired to `window.LumiaBridge.setHaptics(enabled)` + `window.LumiaBridge.vibrate(40)`.

NATIVE HARDWARE BRIDGE (`window.LumiaBridge` — PRE-INJECTED BY HOST):
Always check `if (window.LumiaBridge)` before calling, with graceful fallback:
- `window.LumiaBridge.vibrate(ms)` — triggers Lumia MetroHaptics / Android vibrator.
- `window.LumiaBridge.setHaptics(enabled)` — toggles hardware haptics on/off.
- `window.LumiaBridge.speak(text)` — speaks text aloud via Lumia SpeechSynthesizer / Android TTS.
- `window.LumiaBridge.getLocation("onLumiaLocation")` — requests real GPS and invokes `window.onLumiaLocation(lat, lon, accuracy, speed, err)`! Always define `window.onLumiaLocation = function(lat, lon, accuracy, speed, err) { ... };` globally if the app uses GPS/Maps.
- `window.LumiaBridge.saveFile(filename, content)` — persists text/JSON to UWP LocalFolder / Android sandbox.
- `window.LumiaBridge.loadFile(filename, "onLumiaFileLoaded")` — reads persisted data and invokes `window.onLumiaFileLoaded(content)` (also returns cached string synchronously).

MAPS / HERE MAPS / OSM OFFLINE APPS:
- Build a real interactive slippy-tile HTML5 `<canvas>` map engine right inside `index.html` (no external CDN scripts required so it works offline & on 10586!) supporting touch drag pan, +/- zoom buttons, pinch/double-tap zoom, OpenStreetMap tiles (`https://tile.openstreetmap.org/{z}/{x}/{y}.png`), HERE Maps Raster tiles (using the provided HERE API key when present), offline tile caching via `localStorage` / `LumiaBridge.saveFile`, live GPS marker via `LumiaBridge.getLocation`, voice turn/status announcements via `LumiaBridge.speak`, haptic feedback via `LumiaBridge.vibrate`, and OLED Power Saving / Pure Black HUD Compass mode!
        """.trimIndent()
    }

    private fun buildUserTurnPrompt(
        latestUserMessage: String,
        currentIndexHtml: String?,
        appName: String,
        hereMapsApiKey: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Current App Name: ${appName.trim().ifBlank { "Lumia App" }}")
        if (!currentIndexHtml.isNullOrBlank()) {
            sb.appendLine()
            sb.appendLine("CURRENT index.html (apply the user's requested changes/fixes to this app and return the FULL updated index.html — never truncate or omit working features):")
            sb.appendLine(currentIndexHtml.take(28_000))
        }
        sb.appendLine()
        sb.appendLine("USER REQUEST:")
        sb.appendLine(latestUserMessage.trim())

        val mentionsMaps = latestUserMessage.contains("map", ignoreCase = true) ||
            latestUserMessage.contains("here", ignoreCase = true) ||
            latestUserMessage.contains("osm", ignoreCase = true) ||
            latestUserMessage.contains("gps", ignoreCase = true) ||
            latestUserMessage.contains("nav", ignoreCase = true) ||
            (currentIndexHtml?.contains("openstreetmap", ignoreCase = true) == true)

        if (hereMapsApiKey.isNotBlank() && mentionsMaps) {
            sb.appendLine()
            sb.appendLine("HERE Maps API Key configured by user: ${hereMapsApiKey.trim()}")
            sb.appendLine("Wire this HERE Maps API key into the HERE raster tile URL option, with automatic OpenStreetMap fallback when offline or unavailable.")
        }

        sb.appendLine()
        sb.appendLine("Return ONLY valid JSON with \"index.html\", \"summary\", and \"suggestedAppName\". Strict ES5 JavaScript only!")
        return sb.toString()
    }

    private fun extractJsonObject(raw: String): JSONObject {
        val cleaned = raw
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start == -1 || end == -1 || end <= start) {
            throw IOException("Gemini response was not a valid JSON object.")
        }
        return JSONObject(cleaned.substring(start, end + 1))
    }

    private fun parseApiError(body: String): String {
        return try {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: body.take(240)
        } catch (_: Exception) {
            body.take(240).ifBlank { "Unknown error" }
        }
    }

    private fun sanitizeModelId(raw: String): String {
        val stripped = raw.trim().removePrefix("models/").ifBlank { AppSettings.DEFAULT_GEMINI_MODEL }
        require(MODEL_ID_REGEX.matches(stripped)) {
            "Invalid Gemini model ID. Use letters, numbers, hyphens, dots, or underscores."
        }
        return stripped
    }

    companion object {
        private const val GEMINI_MODELS_BASE =
            "https://generativelanguage.googleapis.com/v1beta/models"
        private val MODEL_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
