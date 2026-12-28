package com.github.libretube.updater

import java.io.File
import java.nio.file.Files
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal val VALID_SHA256 = "a".repeat(64)
internal val VALID_CERT = "b".repeat(64)

internal class InMemoryUpdateStorage(
    override var autoUpdateCheckEnabled: Boolean = true,
    override var lastCheckTimestampMillis: Long = 0L,
    override var cachedManifestJson: String? = null,
    override var lastNotifiedVersionCode: Int = 0,
) : UpdateStorage

internal class FakeUpdatePlatform(
    override val updatesDir: File,
    override val packageName: String = "dev.twenty3p.tubik",
    var screenPinned: Boolean = false,
    var canRequestInstalls: Boolean = true,
    var apkInfo: ApkVerificationInfo? =
        ApkVerificationInfo("dev.twenty3p.tubik", setOf(VALID_CERT), versionCode = 90L),
    var installedSigners: Set<String>? = setOf(VALID_CERT),
    var commitResult: Result<Unit> = Result.success(Unit),
    var onReadApkInfo: (() -> Unit)? = null,
) : UpdatePlatform {
    var scheduledCalls = 0
    var lastIntervalHours: Long? = null
    var lastReplaceExisting: Boolean? = null
    var cancelledCalls = 0
    val notifiedManifests = mutableListOf<UpdateManifest>()
    val committedFiles = mutableListOf<File>()

    override fun isScreenPinned(): Boolean = screenPinned

    override fun canRequestPackageInstalls(): Boolean = canRequestInstalls

    override fun readApkVerificationInfo(apkFile: File): ApkVerificationInfo? {
        onReadApkInfo?.invoke()
        return apkInfo
    }

    override fun readInstalledSigners(packageName: String): Set<String>? = installedSigners

    override fun commitInstall(apkFile: File): Result<Unit> {
        committedFiles.add(apkFile)
        return commitResult
    }

    override fun schedulePeriodicCheck(intervalHours: Long, replaceExisting: Boolean) {
        scheduledCalls++
        lastIntervalHours = intervalHours
        lastReplaceExisting = replaceExisting
    }

    override fun cancelPeriodicCheck() {
        cancelledCalls++
    }

    override fun notifyUpdateAvailable(manifest: UpdateManifest) {
        notifiedManifests.add(manifest)
    }
}

internal fun tempUpdatesDir(): File =
    Files.createTempDirectory("app-updater-test-").toFile().apply { deleteOnExit() }

internal fun stubHttpClient(handler: (Request) -> Response): OkHttpClient =
    AppUpdater.buildHttpClient()
        .newBuilder()
        .addInterceptor(Interceptor { chain -> handler(chain.request()) })
        .build()

internal fun jsonResponse(request: Request, body: String, code: Int = 200): Response =
    Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

internal fun bytesResponse(request: Request, bytes: ByteArray, code: Int = 200): Response =
    Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(bytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
        .build()

internal fun sampleManifest(
    versionCode: Int = 90,
    versionName: String = "1.3.0",
    minSdk: Int = 26,
    sha256: String = VALID_SHA256,
    sizeBytes: Long = 1024L,
    apkUrl: String = "https://tubik-releases.23p.dev/tubik-v1.3.0.apk",
    releaseNotesUrl: String = "https://github.com/bilalbox/tubik/releases/tag/v$versionName",
): UpdateManifest =
    UpdateManifest(
        schemaVersion = 1,
        versionCode = versionCode,
        versionName = versionName,
        minSdk = minSdk,
        sha256 = sha256,
        sizeBytes = sizeBytes,
        apkUrl = apkUrl,
        releaseNotesUrl = releaseNotesUrl,
        changelog = "Bug fixes",
    )
