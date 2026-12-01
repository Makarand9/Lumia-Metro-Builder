package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SettingsRepository
import com.example.data.UwpShellTemplates
import com.example.model.AppIdentityHelper
import com.example.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Lumia Metro Builder", appName)
    }

    @Test
    fun `settings repository loads expected defaults and persists values`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        val defaults = repo.loadSettings()
        assertEquals("gemini-4-hydrogen", defaults.geminiModel)
        assertEquals("Makarand9", defaults.githubOwner)
        assertEquals("Lumia-UWP-Builder", defaults.githubRepo)
        assertEquals("http://192.168.43.15", defaults.devicePortalUrl)

        val updated = AppSettings(
            geminiApiKey = "test_gemini_key",
            geminiModel = "gemini-3.8-flash",
            githubToken = "github_pat_test",
            githubOwner = "Makarand9",
            githubRepo = "Lumia-UWP-Builder",
            devicePortalUrl = "http://192.168.43.15",
            devicePortalUsername = "admin",
            devicePortalPassword = "secret",
            hereMapsApiKey = "here_key"
        )
        repo.saveSettings(updated)
        val reloaded = repo.loadSettings()
        assertEquals("test_gemini_key", reloaded.geminiApiKey)
        assertEquals("gemini-3.8-flash", reloaded.geminiModel)
        assertEquals("github_pat_test", reloaded.githubToken)
        assertEquals("here_key", reloaded.hereMapsApiKey)
    }

    @Test
    fun `package identity and manifest patching isolate app names`() {
        assertEquals("HEREMaps", AppIdentityHelper.toSafePackageSuffix("HERE Maps"))
        val patched = UwpShellTemplates.patchPackageAppxManifest(null, "HERE Maps")
        assertTrue(patched.contains("Name=\"LumiaBuilder.HEREMaps\""))
        assertTrue(patched.contains("<DisplayName>HERE Maps</DisplayName>"))
        assertTrue(patched.contains("DisplayName=\"HERE Maps\""))
        assertTrue(patched.contains("ShortName=\"HERE Maps\""))
    }
}
