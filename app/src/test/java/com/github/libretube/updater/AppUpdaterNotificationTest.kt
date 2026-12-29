package com.github.libretube.updater

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.update.UpdateDownload
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterNotificationTest {
    @Test
    fun `background check skips the notification when update notifications are off`() =
        runBlocking {
            val manifest = sampleManifest()
            val settings = InMemorySettingsStore()
            settings.putBoolean(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, false)
            val platform = Platform(Files.createTempDirectory("update-notify-").toFile())
            val updater =
                AppUpdater(
                    platform = platform,
                    settings = settings,
                    httpClient = stubClient(UpdateManifest.encode(manifest)),
                    currentVersionCode = 86,
                    currentSdkInt = 33,
                )

            assertEquals(
                BackgroundCheckOutcome.NotNotified(manifest),
                updater.runBackgroundCheck(),
            )
            assertTrue(platform.notified.isEmpty())
            settings.putBoolean(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, true)
            assertEquals(
                BackgroundCheckOutcome.UpdateNotified(manifest),
                updater.runBackgroundCheck(),
            )
        }

    @Test
    fun `background check doesn't notify about a dismissed update`() = runBlocking {
        val manifest = sampleManifest()
        val platform = Platform(Files.createTempDirectory("update-notify-").toFile())
        val updater =
            AppUpdater(
                platform = platform,
                settings = InMemorySettingsStore(),
                httpClient = stubClient(UpdateManifest.encode(manifest)),
                currentVersionCode = 86,
                currentSdkInt = 33,
            )
        updater.rules.dismiss(manifest)

        assertEquals(
            BackgroundCheckOutcome.NoUpdate(UpdateCheckResult.UpdateAvailable(manifest)),
            updater.runBackgroundCheck(),
        )
        assertTrue(platform.notified.isEmpty())
    }

    private class Platform(override val updatesDir: File) : UpdatePlatform {
        override val packageName = "dev.twenty3p.tubik"
        val notified = mutableListOf<UpdateManifest>()

        override fun isScreenPinned() = false

        override fun canRequestPackageInstalls() = true

        override fun readApkVerificationInfo(apkFile: File) = null

        override fun readInstalledSigners(packageName: String) = null

        override fun commitInstall(apkFile: File) = Result.success(Unit)

        override fun schedulePeriodicCheck(intervalHours: Long) = Unit

        override fun cancelPeriodicCheck() = Unit

        override fun notifyUpdateAvailable(manifest: UpdateManifest) {
            notified += manifest
        }
    }

    private fun stubClient(body: String): OkHttpClient =
        UpdateDownload.buildHttpClient()
            .newBuilder()
            .addInterceptor(
                Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                },
            )
            .build()

    private fun sampleManifest() =
        UpdateManifest(
            schemaVersion = 1,
            versionCode = 91,
            versionName = "1.3.1",
            minSdk = 26,
            sha256 = "a".repeat(64),
            sizeBytes = 1024L,
            apkUrl = "https://tubik-releases.23p.dev/tubik-v1.3.1.apk",
            releaseNotesUrl = "https://github.com/bilalbox/tubik/releases/tag/v1.3.1",
        )
}
