package com.github.libretube.ui.dialogs

import android.os.Looper
import android.provider.Settings
import com.github.libretube.R
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.update.UpdateDownload
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.base.ThemedActivity
import com.github.libretube.updater.ApkVerificationInfo
import com.github.libretube.updater.AppUpdater
import com.github.libretube.updater.UpdateInstallStatus
import com.github.libretube.updater.UpdateManifest
import com.github.libretube.updater.UpdatePlatform
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

private const val NOTES = "https://github.com/bilalbox/tubik/releases/tag/v1.3.0"

@RunWith(RobolectricTestRunner::class)
class AppUpdateControllerTest {
    private class Platform(override val updatesDir: File) : UpdatePlatform {
        override val packageName = "dev.twenty3p.tubik"
        var isPinned = false
        var canInstall = true

        override fun isScreenPinned() = isPinned

        override fun canRequestPackageInstalls() = canInstall

        override fun readApkVerificationInfo(apkFile: File): ApkVerificationInfo? = null

        override fun readInstalledSigners(packageName: String): Set<String>? = null

        override fun commitInstall(apkFile: File): Result<Unit> = error("not installed here")

        override fun schedulePeriodicCheck(intervalHours: Long) = Unit

        override fun cancelPeriodicCheck() = Unit

        override fun notifyUpdateAvailable(manifest: UpdateManifest) = Unit
    }

    private val context = RuntimeEnvironment.getApplication()
    private val activity by lazy {
        Robolectric.buildActivity(ThemedActivity::class.java).setup().get()
    }
    private val platform = Platform(Files.createTempDirectory("updates").toFile())
    private val manifest =
        UpdateManifest(
            schemaVersion = 1,
            versionCode = 90,
            versionName = "1.3.0",
            minSdk = 26,
            sha256 = "a".repeat(64),
            sizeBytes = APK_CHUNKS * APK_CHUNK_BYTES.toLong(),
            apkUrl = "https://tubik-releases.23p.dev/tubik-v1.3.0.apk",
            releaseNotesUrl = NOTES,
            changelog = "Bug fixes",
        )
    private val apkReads = AtomicInteger()
    private val updater by lazy {
        val client =
            UpdateDownload.buildHttpClient()
                .newBuilder()
                .addInterceptor(
                    Interceptor { chain ->
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                if (chain.request().url.encodedPath.endsWith(".apk")) {
                                    slowApk.buffer().asResponseBody(null, -1L)
                                } else {
                                    UpdateManifest.encode(manifest)
                                        .toResponseBody("application/json".toMediaType())
                                },
                            )
                            .build()
                    },
                )
                .build()
        AppUpdater(
            platform,
            InMemorySettingsStore(),
            client,
            currentVersionCode = 86,
            currentSdkInt = 33,
        )
    }
    private val scope = MainScope()
    private val controller by lazy { AppUpdateController(activity, scope, {}, updater) }
    private val pinned
        get() = context.getString(R.string.update_unpin_before_install)

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
        PreferenceHelper.putBoolean(PreferenceKeys.ALLOWLIST_ENABLED, false)
    }

    @After
    fun tearDown() {
        controller.stop()
        scope.cancel()
        PreferenceHelper.settingsStore.clear()
    }

    private fun until(condition: () -> Boolean) {
        repeat(ATTEMPTS) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(WAIT_MILLIS)
        }
        fail("not reached")
    }

    private val opened
        get() = shadowOf(activity).nextStartedActivity

    private fun startWithUpdate() {
        controller.start()
        until { controller.state.hasNotes && controller.state.canAct }
    }

    @Test
    fun `release notes open only while the screen isn't pinned`() {
        startWithUpdate()
        platform.isPinned = true
        controller.openNotes()
        assertEquals(pinned, controller.state.status)
        assertNull(opened)
        platform.isPinned = false
        controller.openNotes()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(NOTES, opened?.dataString)
    }

    @Test
    fun `the install permission opens only while the screen isn't pinned`() {
        platform.canInstall = false
        startWithUpdate()
        controller.act()
        until { controller.asksForPermission }
        platform.isPinned = true
        controller.openPermission()
        assertEquals(pinned, controller.state.status)
        assertNull(opened)
        platform.isPinned = false
        controller.openPermission()
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, opened?.action)
    }

    @Test
    fun `an update isn't installed while the screen is pinned`() {
        startWithUpdate()
        platform.isPinned = true
        controller.act()
        until { controller.state.status == pinned }
        assertTrue(controller.state.canAct)
        assertNull(controller.state.progress)
    }

    @Test
    fun `the installer is told to have stopped for the pinned screen`() {
        startWithUpdate()
        updater.onInstallCallback(UpdateInstallStatus.BlockedByScreenPin)
        until { controller.state.status == pinned }
    }

    @Test
    fun `closing the dialog stops the download`() {
        startWithUpdate()
        controller.act()
        until { apkReads.get() > 2 }
        controller.stop()
        until { platform.updatesDir.list().orEmpty().isEmpty() }
        assertTrue("read ${apkReads.get()}", apkReads.get() < APK_CHUNKS)
    }

    /** Sends zeros for a second. */
    private val slowApk =
        object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (apkReads.incrementAndGet() > APK_CHUNKS) return -1L
                Thread.sleep(WAIT_MILLIS)
                sink.write(ByteArray(APK_CHUNK_BYTES))
                return APK_CHUNK_BYTES.toLong()
            }

            override fun timeout() = Timeout.NONE

            override fun close() = Unit
        }

    private companion object {
        const val APK_CHUNKS = 100
        const val APK_CHUNK_BYTES = 8 * 1024
        const val ATTEMPTS = 500
        const val WAIT_MILLIS = 10L
    }
}
