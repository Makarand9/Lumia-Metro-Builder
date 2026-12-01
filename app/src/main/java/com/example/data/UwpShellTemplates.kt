package com.example.data

import android.util.Base64
import com.example.model.AppArtifacts
import com.example.model.AppIdentityHelper
import java.nio.charset.StandardCharsets

object UwpShellTemplates {

    private const val UWP_BRIDGE_SCRIPT = """<script type="text/javascript">
(function() {
  if (window.LumiaBridge && window.LumiaBridge.__native) { return; }
  function notifyHost(payload) {
    try {
      if (window.external && typeof window.external.notify === "function") {
        window.external.notify(JSON.stringify(payload));
      }
    } catch (err) {}
  }
  window.__lumiaCallbacks = window.__lumiaCallbacks || {};
  window.LumiaBridge = {
    __native: true,
    platform: "uwp",
    vibrate: function(ms) {
      notifyHost({ action: "vibrate", ms: typeof ms === "number" ? ms : 60 });
    },
    setHaptics: function(enabled) {
      notifyHost({ action: "setHaptics", enabled: !!enabled });
    },
    speak: function(text) {
      notifyHost({ action: "speak", text: String(text || "") });
    },
    getLocation: function(callbackName) {
      var cb = typeof callbackName === "string" && callbackName ? callbackName : "onLumiaLocation";
      notifyHost({ action: "getLocation", callback: cb });
    },
    saveFile: function(filename, content) {
      try { window.localStorage.setItem("lumia_file_" + filename, String(content || "")); } catch (e) {}
      notifyHost({ action: "saveFile", filename: String(filename || "data.txt"), content: String(content || "") });
    },
    loadFile: function(filename, callbackName) {
      var cb = typeof callbackName === "string" && callbackName ? callbackName : "onLumiaFileLoaded";
      notifyHost({ action: "loadFile", filename: String(filename || "data.txt"), callback: cb });
      try {
        return window.localStorage.getItem("lumia_file_" + filename) || "";
      } catch (e) {
        return "";
      }
    }
  };
})();
</script>"""

    private const val ANDROID_PREVIEW_BRIDGE_SCRIPT = """<script type="text/javascript">
(function() {
  window.LumiaBridge = {
    __native: true,
    platform: "android-preview",
    vibrate: function(ms) {
      try {
        if (window.AndroidBridge && typeof window.AndroidBridge.vibrate === "function") {
          window.AndroidBridge.vibrate(typeof ms === "number" ? ms : 60);
        }
      } catch (e) {}
    },
    setHaptics: function(enabled) {
      try {
        if (window.AndroidBridge && typeof window.AndroidBridge.setHaptics === "function") {
          window.AndroidBridge.setHaptics(!!enabled);
        }
      } catch (e) {}
    },
    speak: function(text) {
      try {
        if (window.AndroidBridge && typeof window.AndroidBridge.speak === "function") {
          window.AndroidBridge.speak(String(text || ""));
        }
      } catch (e) {}
    },
    getLocation: function(callbackName) {
      var cb = typeof callbackName === "string" && callbackName ? callbackName : "onLumiaLocation";
      try {
        if (window.AndroidBridge && typeof window.AndroidBridge.getLocation === "function") {
          window.AndroidBridge.getLocation(cb);
        }
      } catch (e) {}
    },
    saveFile: function(filename, content) {
      try { window.localStorage.setItem("lumia_file_" + filename, String(content || "")); } catch (e) {}
      try {
        if (window.AndroidBridge && typeof window.AndroidBridge.saveFile === "function") {
          window.AndroidBridge.saveFile(String(filename || "data.txt"), String(content || ""));
        }
      } catch (e) {}
    },
    loadFile: function(filename, callbackName) {
      var content = "";
      try {
        if (window.AndroidBridge && typeof window.AndroidBridge.loadFile === "function") {
          content = window.AndroidBridge.loadFile(String(filename || "data.txt")) || "";
        }
      } catch (e) {}
      if (!content) {
        try { content = window.localStorage.getItem("lumia_file_" + filename) || ""; } catch (e) {}
      }
      if (typeof callbackName === "string" && callbackName && typeof window[callbackName] === "function") {
        setTimeout(function() {
          try { window[callbackName](content); } catch (err) {}
        }, 10);
      }
      return content;
    }
  };
})();
</script>"""

    fun injectAndroidPreviewBridge(rawIndexHtml: String): String {
        return injectBridgeIntoHtml(rawIndexHtml, ANDROID_PREVIEW_BRIDGE_SCRIPT)
    }

    fun injectUwpBridge(rawIndexHtml: String): String {
        return injectBridgeIntoHtml(rawIndexHtml, UWP_BRIDGE_SCRIPT)
    }

    private fun injectBridgeIntoHtml(html: String, bridgeScript: String): String {
        val headCloseIdx = html.indexOf("</head>", ignoreCase = true)
        if (headCloseIdx >= 0) {
            return html.substring(0, headCloseIdx) + "\n" + bridgeScript + "\n" + html.substring(headCloseIdx)
        }
        val bodyOpenIdx = html.indexOf("<body", ignoreCase = true)
        if (bodyOpenIdx >= 0) {
            return html.substring(0, bodyOpenIdx) + bridgeScript + "\n" + html.substring(bodyOpenIdx)
        }
        return bridgeScript + "\n" + html
    }

    fun buildArtifacts(
        indexHtml: String,
        appName: String,
        existingManifestXml: String?,
        modelUsed: String
    ): AppArtifacts {
        val cleanAppName = appName.trim().ifBlank { "Lumia App" }
        val safeSuffix = AppIdentityHelper.toSafePackageSuffix(cleanAppName)
        val packageIdentity = "LumiaBuilder.$safeSuffix"

        val mainPageXaml = buildMainPageXaml(cleanAppName)
        val mainPageXamlCs = buildMainPageXamlCs(indexHtml, cleanAppName)
        val manifest = patchPackageAppxManifest(existingManifestXml, cleanAppName)

        return AppArtifacts(
            appName = cleanAppName,
            safePackageName = safeSuffix,
            packageIdentity = packageIdentity,
            indexHtml = indexHtml,
            mainPageXaml = mainPageXaml,
            mainPageXamlCs = mainPageXamlCs,
            packageAppxManifest = manifest,
            modelUsed = modelUsed
        )
    }

    /**
     * Pre-verified Windows 10 Mobile SDK 10.0.10586.0 (1511) MainPage.xaml in namespace LumiaApp.
     * Strictly avoids CornerRadius on Button/Grid/StackPanel, StackPanel Spacing, Grid RowSpacing/ColumnSpacing, and x:Bind.
     */
    fun buildMainPageXaml(appName: String): String {
        val escapedTitle = escapeXmlText(appName.uppercase())
        return """<Page
    x:Class="LumiaApp.MainPage"
    xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
    xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
    xmlns:d="http://schemas.microsoft.com/expression/blend/2008"
    xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006"
    mc:Ignorable="d"
    Background="#000000"
    Loaded="Page_Loaded">

    <Grid Background="#000000">
        <Grid.RowDefinitions>
            <RowDefinition Height="*" />
        </Grid.RowDefinitions>

        <MediaElement
            x:Name="TtsPlayer"
            Visibility="Collapsed"
            AutoPlay="True" />

        <Pivot
            x:Name="MainPivot"
            Background="#000000"
            Foreground="#FFFFFF"
            FontFamily="Segoe WP">

            <PivotItem Header="app" Margin="0">
                <Grid Background="#000000">
                    <WebView
                        x:Name="AppWebView"
                        DefaultBackgroundColor="#000000"
                        ScriptNotify="AppWebView_ScriptNotify" />
                </Grid>
            </PivotItem>

            <PivotItem Header="settings" Margin="16,12,16,16">
                <ScrollViewer VerticalScrollBarVisibility="Auto">
                    <StackPanel Orientation="Vertical">
                        <Border
                            Background="#1A1A1A"
                            BorderBrush="#00ABA9"
                            BorderThickness="3,0,0,0"
                            CornerRadius="0"
                            Padding="14"
                            Margin="0,0,0,14">
                            <StackPanel Orientation="Vertical">
                                <TextBlock
                                    x:Name="AppTitleText"
                                    Text="$escapedTitle"
                                    Foreground="#00ABA9"
                                    FontFamily="Segoe UI"
                                    FontSize="13"
                                    FontWeight="SemiBold"
                                    Margin="0,0,0,4" />
                                <TextBlock
                                    x:Name="StatusBannerText"
                                    Text="Ready on Windows 10 Mobile (10586)"
                                    Foreground="#FFFFFF"
                                    FontFamily="Segoe UI"
                                    FontSize="15" />
                            </StackPanel>
                        </Border>

                        <Border
                            Background="#1A1A1A"
                            BorderBrush="#2E2E2E"
                            BorderThickness="1"
                            CornerRadius="0"
                            Padding="14"
                            Margin="0,0,0,14">
                            <StackPanel Orientation="Vertical">
                                <TextBlock
                                    Text="HARDWARE BRIDGE"
                                    Foreground="#00ABA9"
                                    FontSize="12"
                                    FontWeight="Bold"
                                    Margin="0,0,0,8" />
                                <ToggleSwitch
                                    x:Name="HapticsToggle"
                                    Header="Vibration Haptics"
                                    IsOn="True"
                                    Foreground="#FFFFFF"
                                    Toggled="HapticsToggle_Toggled"
                                    Margin="0,0,0,12" />
                                <Button
                                    x:Name="ReloadAppButton"
                                    Content="RELOAD APP"
                                    Background="#00ABA9"
                                    Foreground="#FFFFFF"
                                    BorderThickness="0"
                                    HorizontalAlignment="Stretch"
                                    Padding="12"
                                    Click="ReloadAppButton_Click" />
                            </StackPanel>
                        </Border>
                    </StackPanel>
                </ScrollViewer>
            </PivotItem>
        </Pivot>
    </Grid>
</Page>
"""
    }

    /**
     * Pre-verified Windows 10 Mobile SDK 10.0.10586.0 (1511) MainPage.xaml.cs in namespace LumiaApp.
     * - Normal multi-line C# formatting with each `using` on its own line.
     * - Never declares MetroHaptics or MetroAudio; never references Windows.Phone.Devices.Notification directly.
     * - Uses Windows.Data.Json and ApplicationData.Current.LocalFolder.
     */
    fun buildMainPageXamlCs(rawIndexHtml: String, appName: String): String {
        val htmlWithBridge = injectUwpBridge(rawIndexHtml)
        val b64 = Base64.encodeToString(
            htmlWithBridge.toByteArray(StandardCharsets.UTF_8),
            Base64.NO_WRAP
        )
        val chunks = b64.chunked(100)
        val chunksBuilder = StringBuilder()
        chunks.forEachIndexed { idx, chunk ->
            chunksBuilder.append("            \"").append(chunk).append("\"")
            if (idx < chunks.lastIndex) {
                chunksBuilder.append(",")
            }
            chunksBuilder.append("\n")
        }

        val escapedAppNameCs = appName.replace("\\", "\\\\").replace("\"", "\\\"")

        return """using System;
using System.Collections.Generic;
using System.IO;
using System.Net.Http;
using System.Text;
using System.Threading.Tasks;
using Windows.Data.Json;
using Windows.Devices.Geolocation;
using Windows.Media.SpeechSynthesis;
using Windows.Storage;
using Windows.UI.Core;
using Windows.UI.Xaml;
using Windows.UI.Xaml.Controls;

namespace LumiaApp
{
    public sealed partial class MainPage : Page
    {
        private bool _isInitialized = false;
        private readonly SpeechSynthesizer _synthesizer = new SpeechSynthesizer();

        private static readonly string[] EmbeddedHtmlBase64Chunks = new string[]
        {
$chunksBuilder        };

        public MainPage()
        {
            this.InitializeComponent();
        }

        private void Page_Loaded(object sender, RoutedEventArgs e)
        {
            if (_isInitialized)
            {
                return;
            }
            _isInitialized = true;

            try
            {
                HapticsToggle.IsOn = MetroHaptics.IsHapticsEnabled;
                StatusBannerText.Text = "$escapedAppNameCs running on Lumia WebView";
            }
            catch (Exception)
            {
            }

            LoadEmbeddedHtmlApp();
        }

        private void LoadEmbeddedHtmlApp()
        {
            try
            {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < EmbeddedHtmlBase64Chunks.Length; i++)
                {
                    sb.Append(EmbeddedHtmlBase64Chunks[i]);
                }

                byte[] bytes = Convert.FromBase64String(sb.ToString());
                string html = Encoding.UTF8.GetString(bytes, 0, bytes.Length);
                AppWebView.NavigateToString(html);
            }
            catch (Exception ex)
            {
                StatusBannerText.Text = "Failed to load app: " + ex.Message;
            }
        }

        private void HapticsToggle_Toggled(object sender, RoutedEventArgs e)
        {
            try
            {
                MetroHaptics.IsHapticsEnabled = HapticsToggle.IsOn;
                ApplicationData.Current.LocalSettings.Values["HapticsEnabled"] = HapticsToggle.IsOn;
            }
            catch (Exception)
            {
            }
        }

        private void ReloadAppButton_Click(object sender, RoutedEventArgs e)
        {
            LoadEmbeddedHtmlApp();
            MainPivot.SelectedIndex = 0;
        }

        private async void AppWebView_ScriptNotify(object sender, NotifyEventArgs e)
        {
            if (string.IsNullOrWhiteSpace(e.Value))
            {
                return;
            }

            try
            {
                JsonObject payload = JsonObject.Parse(e.Value);
                string action = payload.ContainsKey("action") ? payload.GetNamedString("action") : string.Empty;

                if (action == "vibrate")
                {
                    await HandleVibrateAsync();
                }
                else if (action == "setHaptics")
                {
                    bool enabled = payload.ContainsKey("enabled") && payload.GetNamedBoolean("enabled");
                    MetroHaptics.IsHapticsEnabled = enabled;
                    HapticsToggle.IsOn = enabled;
                }
                else if (action == "speak")
                {
                    string text = payload.ContainsKey("text") ? payload.GetNamedString("text") : string.Empty;
                    await HandleSpeakAsync(text);
                }
                else if (action == "getLocation")
                {
                    string callback = payload.ContainsKey("callback") ? payload.GetNamedString("callback") : "onLumiaLocation";
                    await HandleGetLocationAsync(callback);
                }
                else if (action == "saveFile")
                {
                    string filename = payload.ContainsKey("filename") ? payload.GetNamedString("filename") : "data.txt";
                    string content = payload.ContainsKey("content") ? payload.GetNamedString("content") : string.Empty;
                    await HandleSaveFileAsync(filename, content);
                }
                else if (action == "loadFile")
                {
                    string filename = payload.ContainsKey("filename") ? payload.GetNamedString("filename") : "data.txt";
                    string callback = payload.ContainsKey("callback") ? payload.GetNamedString("callback") : "onLumiaFileLoaded";
                    await HandleLoadFileAsync(filename, callback);
                }
            }
            catch (Exception ex)
            {
                StatusBannerText.Text = "Bridge error: " + ex.Message;
            }
        }

        private async Task HandleVibrateAsync()
        {
            try
            {
                if (MetroHaptics.IsHapticsEnabled)
                {
                    await MetroHaptics.StartNavigationSessionAsync(true);
                }
            }
            catch (Exception)
            {
            }
        }

        private async Task HandleSpeakAsync(string text)
        {
            if (string.IsNullOrWhiteSpace(text))
            {
                return;
            }

            try
            {
                SpeechSynthesisStream stream = await _synthesizer.SynthesizeTextToStreamAsync(text);
                await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () =>
                {
                    TtsPlayer.SetSource(stream, stream.ContentType);
                    TtsPlayer.Play();
                });
            }
            catch (Exception ex)
            {
                StatusBannerText.Text = "TTS error: " + ex.Message;
            }
        }

        private async Task HandleGetLocationAsync(string callbackName)
        {
            string safeCallback = SanitizeJsIdentifier(callbackName, "onLumiaLocation");
            try
            {
                GeolocationAccessStatus access = await Geolocator.RequestAccessAsync();
                if (access != GeolocationAccessStatus.Allowed)
                {
                    await InvokeJsAsync("if(window." + safeCallback + "){window." + safeCallback + "(0,0,-1,0,'Location permission denied');}");
                    return;
                }

                Geolocator geolocator = new Geolocator();
                geolocator.DesiredAccuracyInMeters = 25;
                Geoposition pos = await geolocator.GetGeopositionAsync(TimeSpan.FromSeconds(15), TimeSpan.FromSeconds(20));

                double lat = pos.Coordinate.Point.Position.Latitude;
                double lon = pos.Coordinate.Point.Position.Longitude;
                double acc = pos.Coordinate.Accuracy;
                double speed = pos.Coordinate.Speed.HasValue ? pos.Coordinate.Speed.Value : 0.0;

                string js = string.Format(
                    System.Globalization.CultureInfo.InvariantCulture,
                    "if(window.{0}){{window.{0}({1},{2},{3},{4},null);}}",
                    safeCallback,
                    lat,
                    lon,
                    acc,
                    speed
                );
                await InvokeJsAsync(js);
            }
            catch (Exception ex)
            {
                string escapedErr = EscapeForJsString(ex.Message);
                await InvokeJsAsync("if(window." + safeCallback + "){window." + safeCallback + "(0,0,-1,0,'" + escapedErr + "');}");
            }
        }

        private async Task HandleSaveFileAsync(string filename, string content)
        {
            try
            {
                string safeName = SanitizeFileName(filename);
                StorageFolder folder = ApplicationData.Current.LocalFolder;
                StorageFile file = await folder.CreateFileAsync(safeName, CreationCollisionOption.ReplaceExisting);
                await FileIO.WriteTextAsync(file, content);
            }
            catch (Exception ex)
            {
                StatusBannerText.Text = "Save error: " + ex.Message;
            }
        }

        private async Task HandleLoadFileAsync(string filename, string callbackName)
        {
            string safeCallback = SanitizeJsIdentifier(callbackName, "onLumiaFileLoaded");
            try
            {
                string safeName = SanitizeFileName(filename);
                StorageFolder folder = ApplicationData.Current.LocalFolder;
                IStorageItem item = await folder.TryGetItemAsync(safeName);
                string content = string.Empty;
                if (item is StorageFile)
                {
                    content = await FileIO.ReadTextAsync((StorageFile)item);
                }

                string escaped = EscapeForJsString(content);
                await InvokeJsAsync("if(window." + safeCallback + "){window." + safeCallback + "('" + escaped + "');}");
            }
            catch (Exception)
            {
                await InvokeJsAsync("if(window." + safeCallback + "){window." + safeCallback + "('');}");
            }
        }

        private async Task InvokeJsAsync(string script)
        {
            try
            {
                await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, async () =>
                {
                    try
                    {
                        await AppWebView.InvokeScriptAsync("eval", new string[] { script });
                    }
                    catch (Exception)
                    {
                    }
                });
            }
            catch (Exception)
            {
            }
        }

        private static string SanitizeFileName(string raw)
        {
            if (string.IsNullOrWhiteSpace(raw))
            {
                return "lumia_data.txt";
            }

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < raw.Length; i++)
            {
                char c = raw[i];
                if (char.IsLetterOrDigit(c) || c == '.' || c == '_' || c == '-')
                {
                    sb.Append(c);
                }
            }

            string result = sb.ToString().Trim('.');
            if (string.IsNullOrEmpty(result))
            {
                return "lumia_data.txt";
            }
            return result;
        }

        private static string SanitizeJsIdentifier(string raw, string fallback)
        {
            if (string.IsNullOrWhiteSpace(raw))
            {
                return fallback;
            }

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < raw.Length; i++)
            {
                char c = raw[i];
                if (char.IsLetterOrDigit(c) || c == '_')
                {
                    sb.Append(c);
                }
            }

            string result = sb.ToString();
            if (string.IsNullOrEmpty(result) || char.IsDigit(result[0]))
            {
                return fallback;
            }
            return result;
        }

        private static string EscapeForJsString(string value)
        {
            if (string.IsNullOrEmpty(value))
            {
                return string.Empty;
            }

            return value
                .Replace("\\", "\\\\")
                .Replace("'", "\\'")
                .Replace("\r", "\\r")
                .Replace("\n", "\\n");
        }
    }
}
"""
    }

    /**
     * Patches an existing uwp-template/Package.appxmanifest (or builds a clean 10586 manifest template)
     * with unique Identity Name="LumiaBuilder.<SafeName>", DisplayName (in Properties & VisualElements),
     * and DefaultTile ShortName.
     */
    fun patchPackageAppxManifest(existingManifestXml: String?, appName: String): String {
        val cleanName = appName.trim().ifBlank { "Lumia App" }
        val safeSuffix = AppIdentityHelper.toSafePackageSuffix(cleanName)
        val uniqueIdentity = "LumiaBuilder.$safeSuffix"
        val shortName = AppIdentityHelper.toShortTileName(cleanName)

        val escapedDisplayName = escapeXmlText(cleanName)
        val escapedDisplayAttr = escapeXmlAttr(cleanName)
        val escapedShortAttr = escapeXmlAttr(shortName)

        if (existingManifestXml.isNullOrBlank()) {
            return defaultPackageAppxManifest(uniqueIdentity, escapedDisplayName, escapedDisplayAttr, escapedShortAttr)
        }

        var updated = existingManifestXml

        // 1. Replace <Identity Name="..."
        updated = replaceFirstMatch(
            updated,
            Regex("""(<Identity\b[^>]*\bName\s*=\s*")[^"]*(")""")
        ) { match ->
            "${match.groupValues[1]}$uniqueIdentity${match.groupValues[2]}"
        }

        // 2. Replace <DisplayName>...</DisplayName> (covers <Properties> and any nested VisualElements DisplayName)
        updated = Regex("""(<DisplayName>)[^<]*(</DisplayName>)""").replace(updated) { match ->
            "${match.groupValues[1]}$escapedDisplayName${match.groupValues[2]}"
        }

        // 3. Replace DisplayName="..." inside <uap:VisualElements ...>
        updated = Regex("""(<uap:VisualElements\b[^>]*\bDisplayName\s*=\s*")[^"]*(")""").replace(updated) { match ->
            "${match.groupValues[1]}$escapedDisplayAttr${match.groupValues[2]}"
        }

        // 4. Replace or insert ShortName="..." inside <uap:DefaultTile ...>
        val defaultTileShortNameRegex = Regex("""(<uap:DefaultTile\b[^>]*\bShortName\s*=\s*")[^"]*(")""")
        updated = if (defaultTileShortNameRegex.containsMatchIn(updated)) {
            defaultTileShortNameRegex.replace(updated) { match ->
                "${match.groupValues[1]}$escapedShortAttr${match.groupValues[2]}"
            }
        } else {
            replaceFirstMatch(updated, Regex("""(<uap:DefaultTile\b)""")) { match ->
                "${match.groupValues[1]} ShortName=\"$escapedShortAttr\""
            }
        }

        return updated
    }

    private fun replaceFirstMatch(
        input: String,
        regex: Regex,
        transform: (MatchResult) -> String
    ): String {
        val match = regex.find(input) ?: return input
        return input.replaceRange(match.range, transform(match))
    }

    private fun defaultPackageAppxManifest(
        uniqueIdentity: String,
        escapedDisplayName: String,
        escapedDisplayAttr: String,
        escapedShortAttr: String
    ): String {
        return """<?xml version="1.0" encoding="utf-8"?>
<Package
    xmlns="http://schemas.microsoft.com/appx/manifest/foundation/windows10"
    xmlns:mp="http://schemas.microsoft.com/appx/2014/phone/manifest"
    xmlns:uap="http://schemas.microsoft.com/appx/manifest/uap/windows10"
    IgnorableNamespaces="uap mp">

  <Identity
      Name="$uniqueIdentity"
      Publisher="CN=LumiaBuilder"
      Version="1.0.0.0" />

  <mp:PhoneIdentity PhoneProductId="a8c5c190-55d1-4a7e-9c22-105860000001" PhonePublisherId="00000000-0000-0000-0000-000000000000" />

  <Properties>
    <DisplayName>$escapedDisplayName</DisplayName>
    <PublisherDisplayName>Lumia Metro Builder</PublisherDisplayName>
    <Logo>Assets\StoreLogo.png</Logo>
  </Properties>

  <Dependencies>
    <TargetDeviceFamily Name="Windows.Universal" MinVersion="10.0.10586.0" MaxVersionTested="10.0.10586.0" />
  </Dependencies>

  <Resources>
    <Resource Language="x-generate" />
  </Resources>

  <Applications>
    <Application Id="App" Executable="${'$'}targetnametoken${'$'}.exe" EntryPoint="LumiaApp.App">
      <uap:VisualElements
          DisplayName="$escapedDisplayAttr"
          Square150x150Logo="Assets\Square150x150Logo.png"
          Square44x44Logo="Assets\Square44x44Logo.png"
          Description="$escapedDisplayAttr built with Lumia Metro Builder"
          BackgroundColor="#000000">
        <uap:DefaultTile Wide310x150Logo="Assets\Wide310x150Logo.png" ShortName="$escapedShortAttr">
          <uap:ShowNameOnTiles>
            <uap:ShowOn Tile="square150x150Logo" />
            <uap:ShowOn Tile="wide310x150Logo" />
          </uap:ShowNameOnTiles>
        </uap:DefaultTile>
        <uap:SplashScreen Image="Assets\SplashScreen.png" BackgroundColor="#000000" />
      </uap:VisualElements>
    </Application>
  </Applications>

  <Capabilities>
    <Capability Name="internetClient" />
    <DeviceCapability Name="location" />
  </Capabilities>
</Package>
"""
    }

    private fun escapeXmlText(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun escapeXmlAttr(input: String): String {
        return escapeXmlText(input)
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
