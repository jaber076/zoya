package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.license.ZoyaLicenseController
import com.example.license.ZoyaRemoteConfig
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
import com.example.update.ZoyaInAppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InAppUpdateTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `safe https url validator allows valid release links and blocks unsafe hosts`() {
        assertTrue(GitHubUpdateChecker.isSafeHttpsUrl("https://github.com/jaber076/zoya/releases/download/v2.0/Zoya.apk"))
        assertTrue(GitHubUpdateChecker.isSafeHttpsUrl("https://example.com/updates/zoya-2.0.apk"))

        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("http://github.com/jaber076/zoya/releases/latest"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("javascript:alert(1)"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("file:///data/local/tmp/app.apk"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("https://localhost/app.apk"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("https://127.0.0.1/app.apk"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("https://169.254.169.254/latest/meta-data"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("https://192.168.1.10/app.apk"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl("https://10.0.0.1/app.apk"))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl(""))
        assertFalse(GitHubUpdateChecker.isSafeHttpsUrl(null))
    }

    @Test
    fun `version comparison and mandatory remote config evaluation work accurately`() {
        assertTrue(GitHubUpdateChecker.isNewerVersion(remote = "v1.8", current = "1.7"))
        assertTrue(GitHubUpdateChecker.isNewerVersion(remote = "v1.10.0", current = "1.7.9"))
        assertFalse(GitHubUpdateChecker.isNewerVersion(remote = "v1.7", current = "1.7"))
        assertFalse(GitHubUpdateChecker.isNewerVersion(remote = "v1.6", current = "1.7"))

        // Mandatory update when minAppVersionCode > BuildConfig.VERSION_CODE
        val mandatoryConfig = ZoyaRemoteConfig(
            minAppVersionCode = BuildConfig.VERSION_CODE + 1,
            latestAppVersion = "v2.0",
            updatePublished = false,
            updateUrl = "https://github.com/jaber076/zoya/releases/download/v2.0/Zoya.apk"
        )
        val mandatoryRes = ZoyaLicenseController.evaluateRemoteUpdate(mandatoryConfig)
        assertTrue(mandatoryRes is UpdateCheckResult.Success)
        val mandatoryRelease = (mandatoryRes as UpdateCheckResult.Success).release
        assertTrue(mandatoryRelease.isUpdateAvailable)
        assertTrue(mandatoryRelease.isMandatory)
        assertEquals("Owner Panel", mandatoryRelease.source)

        // Unsafe http:// URL should be stripped cleanly
        val unsafeConfig = ZoyaRemoteConfig(
            updatePublished = true,
            latestAppVersion = "v9.9",
            updateUrl = "http://insecure.example.com/app.apk"
        )
        val unsafeRes = ZoyaLicenseController.evaluateRemoteUpdate(unsafeConfig) as UpdateCheckResult.Success
        assertEquals(null, unsafeRes.release.apkDownloadUrl)
        assertEquals(GitHubUpdateChecker.REPO_RELEASES_URL, unsafeRes.release.htmlUrl)
    }

    @Test
    fun `in app update manager sanitizes apk names formats sizes and persists skip preferences`() {
        assertEquals("Zoya_v2.0.apk", ZoyaInAppUpdateManager.buildSafeApkFileName("v2.0"))
        assertEquals("Zoya_v2.0_beta.apk", ZoyaInAppUpdateManager.buildSafeApkFileName("../../v2.0/beta"))
        assertEquals("512 KB", ZoyaInAppUpdateManager.formatBytes(512L * 1024L))
        assertEquals("24.5 MB", ZoyaInAppUpdateManager.formatBytes((24.5 * 1024 * 1024).toLong()))
        assertEquals("Calculating...", ZoyaInAppUpdateManager.formatSpeed(0L))
        assertEquals("1.5 MB/s", ZoyaInAppUpdateManager.formatSpeed((1.5 * 1024 * 1024).toLong()))

        val now = 1_000_000_000L
        assertEquals("Not checked yet", ZoyaInAppUpdateManager.formatLastChecked(0L, now))
        assertEquals("Just now", ZoyaInAppUpdateManager.formatLastChecked(now - 20_000L, now))
        assertEquals("5m ago", ZoyaInAppUpdateManager.formatLastChecked(now - 5 * 60_000L, now))
        assertEquals("2h ago", ZoyaInAppUpdateManager.formatLastChecked(now - 2 * 3600_000L, now))

        ZoyaInAppUpdateManager.skipVersion(context, "v1.8")
        assertTrue(ZoyaInAppUpdateManager.isVersionSkipped(context, "v1.8"))
        assertFalse(ZoyaInAppUpdateManager.isVersionSkipped(context, "v1.9"))
        ZoyaInAppUpdateManager.clearSkippedVersion(context)
        assertFalse(ZoyaInAppUpdateManager.isVersionSkipped(context, "v1.8"))

        ZoyaInAppUpdateManager.setAutoCheckEnabled(context, false)
        assertFalse(ZoyaInAppUpdateManager.autoCheckEnabledFlow.value)
        ZoyaInAppUpdateManager.setAutoCheckEnabled(context, true)
        assertTrue(ZoyaInAppUpdateManager.autoCheckEnabledFlow.value)
    }
}
