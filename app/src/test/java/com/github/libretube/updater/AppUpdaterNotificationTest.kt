package com.github.libretube.updater

import java.io.File
import java.nio.file.Files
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
    fun `background check skips the notification when update notifications are off`() {
        val manifest = sampleManifest()
        val storage = Storage(updateNotificationsEnabled = false)
        val platform = Platform(Files.createTempDirectory("update-notify-").toFile())
        val updater =
            AppUpdater(
                platform = platform,
                storage = storage,
                httpClient = stubClient(UpdateManifest.encode(manifest)),
                currentVersionCode = 86,
                currentSdkInt = 33,
            )

        assertEquals(
            BackgroundCheckOutcome.NotificationsDisabled,
            updater.runBackgroundCheck(),
        )
        assertTrue(platform.notified.isEmpty())
        assertEquals(0, storage.lastNotifiedVersionCode)
    }

    private class Storage(
        override var autoUpdateCheckEnabled: Boolean = true,
        override var updateNotificationsEnabled: Boolean = true,
        override var lastCheckTimestampMillis: Long = 0L,
        override var cachedManifestJson: String? = null,
        override var lastNotifiedVersionCode: Int = 0,
    ) : UpdateStorage

    private class Platform(override val updatesDir: File) : UpdatePlatform {
        override val packageName = "dev.twenty3p.tubik"
        val notified = mutableListOf<UpdateManifest>()

        override fun isScreenPinned() = false

        override fun canRequestPackageInstalls() = true

        override fun readApkVerificationInfo(apkFile: File) = null

        override fun readInstalledSigners(packageName: String) = null

        override fun commitInstall(apkFile: File) = Result.success(Unit)

        override fun schedulePeriodicCheck(intervalHours: Long, replaceExisting: Boolean) = Unit

        override fun cancelPeriodicCheck() = Unit

        override fun notifyUpdateAvailable(manifest: UpdateManifest) {
            notified += manifest
        }
    }

    private fun stubClient(body: String): OkHttpClient =
        AppUpdater.buildHttpClient()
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
