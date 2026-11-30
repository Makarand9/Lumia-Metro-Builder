package com.example.data

import com.example.model.AppSettings
import com.example.model.GeneratedUwpCode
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

class GeminiUwpService {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun generateUwpApp(
        apiKey: String,
        userPrompt: String,
        targetNamespace: String,
        hereMapsApiKey: String,
        modelId: String = AppSettings.DEFAULT_GEMINI_MODEL,
        onModelFallback: (failedModel: String, httpCode: Int, reason: String, nextModel: String) -> Unit = { _, _, _, _ -> }
    ): GeneratedUwpCode = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Gemini API Key is missing. Configure it in Settings." }
        require(userPrompt.isNotBlank()) { "App description prompt cannot be empty." }
        val sanitizedModel = sanitizeModelId(modelId)
        val fallbackChain = buildFallbackChain(sanitizedModel)

        val systemInstruction = buildStrictSystemInstruction(targetNamespace)
        val composedUserPrompt = buildUserPrompt(userPrompt, targetNamespace, hereMapsApiKey)

        val requestPayload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().apply {
                    put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                }
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", composedUserPrompt))
                        )
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.2)
                    put("responseMimeType", "application/json")
                    put(
                        "responseSchema",
                        JSONObject().apply {
                            put("type", "OBJECT")
                            put(
                                "properties",
                                JSONObject().apply {
                                    put(
                                        "MainPage.xaml",
                                        JSONObject().put("type", "STRING")
                                    )
                                    put(
                                        "MainPage.xaml.cs",
                                        JSONObject().put("type", "STRING")
                                    )
                                }
                            )
                            put(
                                "required",
                                JSONArray().put("MainPage.xaml").put("MainPage.xaml.cs")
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

                val codeJson = extractJsonObject(combinedText)
                val xaml = codeJson.optString("MainPage.xaml", "").trim()
                val codeBehind = codeJson.optString("MainPage.xaml.cs", "").trim()

                if (xaml.isEmpty() || codeBehind.isEmpty()) {
                    throw IOException(
                        "Gemini ($currentModel) JSON response missing non-empty \"MainPage.xaml\" or \"MainPage.xaml.cs\" keys."
                    )
                }

                GeneratedUwpCode(
                    mainPageXaml = xaml,
                    mainPageXamlCs = codeBehind,
                    namespaceUsed = targetNamespace,
                    promptSummary = userPrompt.trim().take(120),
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

    private fun buildStrictSystemInstruction(targetNamespace: String): String {
        return """
You are a senior Windows 10 Mobile UWP (Universal Windows Platform) architect generating 100% compilable XAML and C# code for Microsoft Lumia devices running Windows 10 Mobile (Target SDK 10.0.14393 / Anniversary Update, ARM).

STRICT OUTPUT FORMAT:
- Return ONLY a single valid JSON object with EXACTLY two string keys: "MainPage.xaml" and "MainPage.xaml.cs".
- Do NOT include markdown fences, commentary, or any extra keys.

STRICT UWP 10.0.14393 COMPILER RULES (MANDATORY):
1. Namespace & Class:
   - In MainPage.xaml: x:Class="$targetNamespace.MainPage"
   - In MainPage.xaml.cs: namespace $targetNamespace { public sealed partial class MainPage : Page { ... } }
   - Never add extra external NuGet packages or third-party assemblies. Use ONLY built-in .NET Core / Windows.UI.Xaml / Windows.Devices / Windows.Storage / Windows.Web.Http / Windows.System / Windows.Data.Json APIs present in UWP SDK 10.0.14393.
2. C# Language Compatibility (C# 7.0 / 7.3 safe):
   - NEVER use C# 8+ syntax: no "using var", no switch expressions, no nullable reference annotations (string?), no target-typed new(), no file-scoped namespaces, no records, no global usings.
   - Include all required "using" directives at the top of MainPage.xaml.cs.
   - Always call this.InitializeComponent(); in the MainPage() constructor.
   - Every x:Name and Click/SelectionChanged/Loaded/Toggled event handler referenced in MainPage.xaml MUST exist with the exact matching signature in MainPage.xaml.cs.
3. XAML 10.0.14393 Compatibility:
   - NEVER use WinUI 2/3 controls (no muxc:, no NavigationView, no InfoBar, no TeachingTip, no NumberBox, no DropDownButton, no TabView).
   - NEVER put CornerRadius on Grid, StackPanel, or RelativePanel (only Border or Button supports CornerRadius, and use CornerRadius="0" for authentic Metro UI).
   - NEVER put Spacing on StackPanel (Spacing was added in 17763 and FAILS to compile on 14393 — use Margin on child elements instead!).
   - NEVER use x:DefaultBindMode or KeyboardAccelerators.
   - Use standard UWP 14393 controls: Grid, StackPanel, ScrollViewer, Pivot, PivotItem, Border, TextBlock, TextBox, Button, ToggleSwitch, Slider, ProgressBar, ListView, ComboBox, CommandBar, AppBarButton, SymbolIcon, WebView, Canvas.
4. Visual Aesthetic & Ergonomics:
   - Authentic Windows Phone Dark Metro OLED UI: Background="#000000", surface tiles "#1A1A1A", accent "#0078D7", crisp white "#FFFFFF" and muted "#A6A6A6" text, sharp 0 corner radius, generous touch targets for phone screens (360-480epx wide).
5. Maps / Offline / Power Saving Apps:
   - If the user asks for Maps, HERE Maps, or OpenStreetMap (OSM) offline/caching: use a UWP WebView with inline HTML/JavaScript/Canvas or tile-fetching logic (or Windows.UI.Xaml.Controls.Maps.MapControl if appropriate, avoiding unreferenced assemblies; WebView with embedded Leaflet/custom slippy-map tile canvas + LocalStorage/ApplicationData tile cache works reliably on every Lumia without missing MapServiceToken crashes!), GPS via Windows.Devices.Geolocation.Geolocator with try/catch permission handling, and real power-saving controls (adaptive GPS interval, OLED dark theme toggle, offline tile cache mode, screen wake toggle via DisplayRequest).
6. Zero Runtime Crashes:
   - Wrap hardware, network, geolocation, and file I/O calls in try/catch blocks and display clear status messages in the UI.
        """.trimIndent()
    }

    private fun buildUserPrompt(
        userPrompt: String,
        targetNamespace: String,
        hereMapsApiKey: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Target UWP Namespace: $targetNamespace")
        sb.appendLine("User App Specification:")
        sb.appendLine(userPrompt.trim())

        val mentionsMaps = userPrompt.contains("map", ignoreCase = true) ||
            userPrompt.contains("here", ignoreCase = true) ||
            userPrompt.contains("osm", ignoreCase = true) ||
            userPrompt.contains("gps", ignoreCase = true) ||
            userPrompt.contains("nav", ignoreCase = true)

        if (hereMapsApiKey.isNotBlank() && mentionsMaps) {
            sb.appendLine()
            sb.appendLine(
                "HERE Maps API Key provided by user for map tiles/routing requests: ${hereMapsApiKey.trim()}"
            )
            sb.appendLine(
                "Integrate this HERE Maps API key into the map tile/geocoding endpoint configuration (with OpenStreetMap fallback if offline or rate-limited)."
            )
        }

        sb.appendLine()
        sb.appendLine("Return strictly the JSON object with keys \"MainPage.xaml\" and \"MainPage.xaml.cs\".")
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
