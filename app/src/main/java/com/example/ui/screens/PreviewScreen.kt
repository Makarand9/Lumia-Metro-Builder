package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.UwpShellTemplates
import com.example.model.BuildUiState
import com.example.ui.components.MetroPrimaryButton
import com.example.ui.theme.MetroBlack
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroBorderStrong
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroSurfaceSubtle
import com.example.ui.theme.MetroTeal
import com.example.ui.theme.MetroTextMuted
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite
import java.io.File
import java.util.Locale

@Composable
fun PreviewScreen(
    buildState: BuildUiState,
    onBuildAppxOnGitHub: () -> Unit,
    onNavigateToChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var lumiaFrameMode by rememberSaveable { mutableStateOf(true) }
    var refreshNonce by rememberSaveable { mutableIntStateOf(0) }
    var bridgeStatus by remember { mutableStateOf("LumiaBridge Ready (Vibrate • TTS • GPS • Files)") }
    var pendingLocationCallback by remember { mutableStateOf<String?>(null) }

    val webViewRef = remember { arrayOfNulls<WebView>(1) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val ttsHolder = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(context) {
        val tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsHolder[0]?.language = Locale.US
            }
        }
        ttsHolder[0] = tts
        onDispose {
            ttsHolder[0]?.stop()
            ttsHolder[0]?.shutdown()
            ttsHolder[0] = null
        }
    }

    val deliverLocation: (String) -> Unit = remember(context) {
        { callbackName ->
            val safeCallback = sanitizeJsCallback(callbackName)
            fetchRealAndroidLocation(
                context = context,
                onResult = { lat, lon, acc, speed, error ->
                    val statusMsg = if (error == null) {
                        String.format(Locale.US, "GPS: %.5f, %.5f (±%.0fm)", lat, lon, acc)
                    } else {
                        "GPS: $error"
                    }
                    mainHandler.post {
                        bridgeStatus = statusMsg
                        val js = if (error == null) {
                            String.format(
                                Locale.US,
                                "if(window.%s){window.%s(%f,%f,%f,%f,null);}",
                                safeCallback, safeCallback, lat, lon, acc, speed
                            )
                        } else {
                            val escaped = error.replace("\\", "\\\\").replace("'", "\\'")
                            "if(window.$safeCallback){window.$safeCallback(0,0,-1,0,'$escaped');}"
                        }
                        webViewRef[0]?.evaluateJavascript(js, null)
                    }
                }
            )
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val cb = pendingLocationCallback
        pendingLocationCallback = null
        if (granted) {
            bridgeStatus = "GPS permission granted"
            if (cb != null) deliverLocation(cb)
        } else {
            bridgeStatus = "GPS permission denied"
            if (cb != null) {
                val safe = sanitizeJsCallback(cb)
                webViewRef[0]?.evaluateJavascript(
                    "if(window.$safe){window.$safe(0,0,-1,0,'Location permission denied');}",
                    null
                )
            }
        }
    }

    val androidBridge = remember(context) {
        PreviewAndroidBridge(
            context = context.applicationContext,
            getTts = { ttsHolder[0] },
            onStatusUpdate = { msg -> mainHandler.post { bridgeStatus = msg } },
            onRequestLocation = { callbackName ->
                mainHandler.post {
                    val hasFine = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    val hasCoarse = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED

                    if (hasFine || hasCoarse) {
                        bridgeStatus = "GPS: Acquiring fix…"
                        deliverLocation(callbackName)
                    } else {
                        pendingLocationCallback = callbackName
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                }
            }
        )
    }

    val artifacts = buildState.artifacts

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MetroBlack)
    ) {
        // Sleek Top Preview Control Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MetroSurface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Device Frame Toggle (Lumia 1020 768x1280 / Full Screen)
            Row(
                modifier = Modifier
                    .border(1.dp, MetroBorderStrong)
                    .background(MetroSurfaceSubtle)
                    .testTag("preview_frame_toggle")
                    .clickable { lumiaFrameMode = !lumiaFrameMode }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (lumiaFrameMode) Icons.Filled.Smartphone else Icons.Filled.Fullscreen,
                    contentDescription = null,
                    tint = MetroTeal,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (lumiaFrameMode) {
                        stringResource(R.string.preview_frame_lumia)
                    } else {
                        stringResource(R.string.preview_frame_full)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroWhite
                )
            }

            IconButton(
                onClick = { refreshNonce++ },
                enabled = artifacts != null,
                modifier = Modifier
                    .size(40.dp)
                    .border(1.dp, MetroBorderStrong)
                    .background(MetroSurfaceSubtle)
                    .testTag("preview_refresh_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.cd_refresh_preview),
                    tint = MetroWhite,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .background(if (artifacts != null && !buildState.isCompilingGitHub) MetroBlue else MetroBorder)
                    .testTag("preview_build_github_button")
                    .clickable(
                        enabled = artifacts != null && !buildState.isCompilingGitHub,
                        onClick = onBuildAppxOnGitHub
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = null,
                    tint = MetroWhite,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (buildState.isCompilingGitHub) "BUILDING…" else stringResource(R.string.preview_build_github),
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroWhite,
                    maxLines = 1
                )
            }
        }

        if (buildState.isCompilingGitHub) {
            LinearProgressIndicator(
                color = MetroBlue,
                trackColor = MetroBorder,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
        }
        HorizontalDivider(thickness = 1.dp, color = MetroBorder)

        if (artifacts == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Smartphone,
                        contentDescription = null,
                        tint = MetroTeal,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = stringResource(R.string.preview_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MetroWhite
                    )
                    Text(
                        text = stringResource(R.string.preview_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MetroTextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    MetroPrimaryButton(
                        text = stringResource(R.string.preview_go_chat),
                        icon = Icons.Filled.Chat,
                        onClick = onNavigateToChat,
                        testTag = "preview_goto_chat_button"
                    )
                }
            }
        } else {
            val htmlWithAndroidBridge = remember(artifacts.indexHtml, buildState.previewRevision) {
                UwpShellTemplates.injectAndroidPreviewBridge(artifacts.indexHtml)
            }
            val loadKey = "${buildState.previewRevision}_$refreshNonce"

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MetroBlack),
                contentAlignment = Alignment.Center
            ) {
                if (lumiaFrameMode) {
                    // Authentic Lumia 1020 768x1280 (3:5) Hardware Bezel Frame
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(vertical = 10.dp, horizontal = 14.dp)
                            .widthIn(max = 380.dp)
                            .border(2.dp, MetroBorderStrong)
                            .background(MetroBlack),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Top Lumia earpiece / label bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MetroSurfaceSubtle)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "NOKIA • LUMIA 1020 (768×1280)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MetroTextMuted
                            )
                            Text(
                                text = artifacts.appName.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MetroTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(768f / 1280f, matchHeightConstraintsFirst = true)
                                .border(1.dp, MetroBorder)
                        ) {
                            LumiaPreviewWebView(
                                html = htmlWithAndroidBridge,
                                loadKey = loadKey,
                                androidBridge = androidBridge,
                                onWebViewCreated = { webViewRef[0] = it },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        // Classic Windows Phone capacitive Back / Start / Search bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MetroBlack)
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = MetroTextSecondary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        val wv = webViewRef[0]
                                        if (wv != null && wv.canGoBack()) wv.goBack()
                                    }
                            )
                            Icon(
                                imageVector = Icons.Filled.GridView,
                                contentDescription = "Windows Start",
                                tint = MetroWhite,
                                modifier = Modifier.size(18.dp)
                            )
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "Search",
                                tint = MetroTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else {
                    LumiaPreviewWebView(
                        html = htmlWithAndroidBridge,
                        loadKey = loadKey,
                        androidBridge = androidBridge,
                        onWebViewCreated = { webViewRef[0] = it },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Live Bridge Telemetry Ticker Strip
            HorizontalDivider(thickness = 1.dp, color = MetroBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MetroSurfaceSubtle)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = null,
                        tint = MetroTeal,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = bridgeStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MetroTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LumiaPreviewWebView(
    html: String,
    loadKey: String,
    androidBridge: PreviewAndroidBridge,
    onWebViewCreated: (WebView) -> Unit,
    modifier: Modifier = Modifier
) {
    var lastLoadedKey by remember { mutableStateOf("") }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    setGeolocationEnabled(true)
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    allowFileAccess = false
                    allowContentAccess = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                }
                addJavascriptInterface(androidBridge, "AndroidBridge")
                webViewClient = WebViewClient()
                webChromeClient = object : WebChromeClient() {
                    override fun onGeolocationPermissionsShowPrompt(
                        origin: String?,
                        callback: GeolocationPermissions.Callback?
                    ) {
                        callback?.invoke(origin, true, false)
                    }
                }
                onWebViewCreated(this)
                lastLoadedKey = loadKey
                loadDataWithBaseURL("https://lumia.local/", html, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            onWebViewCreated(webView)
            if (lastLoadedKey != loadKey) {
                lastLoadedKey = loadKey
                webView.loadDataWithBaseURL("https://lumia.local/", html, "text/html", "UTF-8", null)
            }
        }
    )
}

private class PreviewAndroidBridge(
    private val context: Context,
    private val getTts: () -> TextToSpeech?,
    private val onStatusUpdate: (String) -> Unit,
    private val onRequestLocation: (callbackName: String) -> Unit
) {
    @Volatile
    private var hapticsEnabled: Boolean = true

    @JavascriptInterface
    fun setHaptics(enabled: Boolean) {
        hapticsEnabled = enabled
        onStatusUpdate("Haptics ${if (enabled) "ENABLED" else "DISABLED"}")
    }

    @JavascriptInterface
    fun vibrate(durationMs: Int) {
        if (!hapticsEnabled) {
            onStatusUpdate("Vibrate skipped (Haptics OFF)")
            return
        }
        val clamped = durationMs.coerceIn(10, 1500).toLong()
        onStatusUpdate("LumiaBridge.vibrate(${clamped}ms)")
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(
                        VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(clamped)
                }
            }
        }
    }

    @JavascriptInterface
    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        onStatusUpdate("TTS: \"${clean.take(40)}\"")
        runCatching {
            getTts()?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "lumia_preview_tts")
        }
    }

    @JavascriptInterface
    fun getLocation(callbackName: String) {
        onRequestLocation(callbackName.ifBlank { "onLumiaLocation" })
    }

    @JavascriptInterface
    fun saveFile(filename: String, content: String) {
        val safeFile = resolveSandboxFile(filename) ?: return
        runCatching {
            safeFile.writeText(content)
            onStatusUpdate("Saved ${safeFile.name} (${content.length} chars)")
        }
    }

    @JavascriptInterface
    fun loadFile(filename: String): String {
        val safeFile = resolveSandboxFile(filename) ?: return ""
        return runCatching {
            if (safeFile.exists()) safeFile.readText() else ""
        }.getOrDefault("")
    }

    private fun resolveSandboxFile(rawName: String): File? {
        val cleaned = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.')
        if (cleaned.isEmpty()) return null
        val dir = File(context.filesDir, "preview_sandbox").apply { mkdirs() }.canonicalFile
        val target = File(dir, cleaned).canonicalFile
        return if (target.path.startsWith(dir.path + File.separator)) target else null
    }
}

private fun sanitizeJsCallback(raw: String): String {
    val cleaned = raw.replace(Regex("[^A-Za-z0-9_]"), "")
    return if (cleaned.isEmpty() || cleaned.first().isDigit()) "onLumiaLocation" else cleaned
}

@SuppressLint("MissingPermission")
private fun fetchRealAndroidLocation(
    context: Context,
    onResult: (lat: Double, lon: Double, acc: Double, speed: Double, error: String?) -> Unit
) {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    if (lm == null) {
        onResult(0.0, 0.0, -1.0, 0.0, "LocationManager unavailable")
        return
    }

    val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER
    ).filter { provider -> runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false) }

    var bestLast: Location? = null
    for (p in providers) {
        val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
        if (loc != null && (bestLast == null || loc.time > bestLast.time)) {
            bestLast = loc
        }
    }

    if (bestLast != null) {
        onResult(
            bestLast.latitude,
            bestLast.longitude,
            bestLast.accuracy.toDouble(),
            bestLast.speed.toDouble(),
            null
        )
        return
    }

    val activeProvider = providers.firstOrNull()
    if (activeProvider == null) {
        onResult(0.0, 0.0, -1.0, 0.0, "Enable GPS or Location on device")
        return
    }

    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            runCatching { lm.removeUpdates(this) }
            onResult(
                location.latitude,
                location.longitude,
                location.accuracy.toDouble(),
                location.speed.toDouble(),
                null
            )
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    try {
        @Suppress("DEPRECATION")
        lm.requestSingleUpdate(activeProvider, listener, Looper.getMainLooper())
    } catch (e: Exception) {
        onResult(0.0, 0.0, -1.0, 0.0, e.message ?: "GPS query failed")
    }
}
