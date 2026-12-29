package com.github.libretube.updater

import android.content.Context
import android.os.Build
import com.github.libretube.BuildConfig
import com.github.libretube.api.JsonHelper
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.update.UpdateDownload
import com.github.libretube.domain.update.UpdateFile
import com.github.libretube.domain.update.UpdateRules
import com.github.libretube.domain.update.UpdateSource
import com.github.libretube.helpers.PreferenceHelper
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** Parsed update manifest matching `https://tubik.23p.dev/updates/latest.json`. */
@Serializable
data class UpdateManifest(
    val schemaVersion: Int,
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val minSupportedVersionCode: Int = 0,
    val publishedAt: String = "",
    val sha256: String,
    val sizeBytes: Long,
    val apkUrl: String,
    val releaseNotesUrl: String = "",
    val changelog: String = "",
) {
    val apk: UpdateFile
        get() = UpdateFile(apkUrl, sha256, sizeBytes)

    fun normalized(): UpdateManifest = copy(sha256 = sha256.trim().lowercase())

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
        const val ALLOWED_RELEASE_NOTES_HOST = "github.com"
        const val ALLOWED_RELEASE_NOTES_PATH_PREFIX = "/bilalbox/tubik/releases"
        val SOURCE =
            UpdateSource(
                manifestUrl = "https://tubik.23p.dev/updates/latest.json",
                fileHost = "tubik-releases.23p.dev",
                maxFileBytes = 200L * 1024L * 1024L,
            )

        fun parse(jsonString: String): UpdateManifest =
            JsonHelper.json.decodeFromString(serializer(), jsonString)

        fun encode(manifest: UpdateManifest): String =
            JsonHelper.json.encodeToString(serializer(), manifest)

        fun isAllowedReleaseNotesUrl(url: String): Boolean =
            url.isBlank() ||
                url.trim().toHttpUrlOrNull()?.let { parsed ->
                    parsed.isHttps &&
                        parsed.host.equals(ALLOWED_RELEASE_NOTES_HOST, ignoreCase = true) &&
                        parsed.encodedPath.startsWith(ALLOWED_RELEASE_NOTES_PATH_PREFIX)
                } == true

        fun evaluate(
            manifest: UpdateManifest,
            currentVersionCode: Int,
            currentSdkInt: Int,
        ): UpdateCheckResult {
            val normalized = manifest.normalized()
            val invalidReason = validateManifest(normalized)
            return when {
                invalidReason != null -> UpdateCheckResult.InvalidManifest(invalidReason)
                currentSdkInt < normalized.minSdk ->
                    UpdateCheckResult.IncompatibleSdk(normalized, currentSdkInt)
                normalized.versionCode <= currentVersionCode ->
                    UpdateCheckResult.UpToDate(currentVersionCode)
                else -> UpdateCheckResult.UpdateAvailable(normalized)
            }
        }

        private fun validateManifest(manifest: UpdateManifest): String? =
            when {
                manifest.schemaVersion != SUPPORTED_SCHEMA_VERSION ->
                    "Unsupported schemaVersion: ${manifest.schemaVersion}"
                manifest.versionCode <= 0 || manifest.versionName.isBlank() ->
                    "Invalid version metadata"
                !isAllowedReleaseNotesUrl(manifest.releaseNotesUrl) ->
                    "Release notes URL must point to $ALLOWED_RELEASE_NOTES_HOST$ALLOWED_RELEASE_NOTES_PATH_PREFIX"
                else -> SOURCE.problemWith(manifest.apk)
            }
    }
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val manifest: UpdateManifest) : UpdateCheckResult

    data class UpToDate(val currentVersionCode: Int) : UpdateCheckResult

    data class IncompatibleSdk(val manifest: UpdateManifest, val currentSdkInt: Int) :
        UpdateCheckResult

    data class InvalidManifest(val reason: String) : UpdateCheckResult
}

data class CachedUpdateState(
    val lastCheckTimestampMillis: Long,
    val result: UpdateCheckResult?,
)

sealed interface BackgroundCheckOutcome {
    data object Disabled : BackgroundCheckOutcome

    data class UpdateNotified(val manifest: UpdateManifest) : BackgroundCheckOutcome

    /** It was notified before, or notifications are off. */
    data class NotNotified(val manifest: UpdateManifest) : BackgroundCheckOutcome

    data class NoUpdate(val result: UpdateCheckResult) : BackgroundCheckOutcome

    data class Failed(val error: Throwable) : BackgroundCheckOutcome
}

data class ApkVerificationInfo(
    val packageName: String,
    val signerSha256Set: Set<String>,
    val versionCode: Long = 0L,
)

sealed interface VerificationResult {
    data object Success : VerificationResult

    data class Sha256Mismatch(val expected: String, val actual: String) : VerificationResult

    data class PackageMismatch(val expected: String, val actual: String?) : VerificationResult

    data class VersionMismatch(val expected: Long, val actual: Long) : VerificationResult

    data object MissingSignatures : VerificationResult

    data object SignatureMismatch : VerificationResult
}

sealed interface DownloadAndInstallStage {
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : DownloadAndInstallStage

    data object Verifying : DownloadAndInstallStage

    data object Installing : DownloadAndInstallStage
}

sealed interface DownloadAndInstallOutcome {
    data object BlockedByScreenPin : DownloadAndInstallOutcome

    data object NeedsUnknownSourcesPermission : DownloadAndInstallOutcome

    data class DownloadFailed(val error: Throwable) : DownloadAndInstallOutcome

    data class VerificationFailed(val result: VerificationResult) : DownloadAndInstallOutcome

    data object InstallCommitted : DownloadAndInstallOutcome

    data class InstallFailed(val error: Throwable) : DownloadAndInstallOutcome
}

sealed interface UpdateInstallStatus {
    data object BlockedByScreenPin : UpdateInstallStatus

    data object Succeeded : UpdateInstallStatus

    data object Aborted : UpdateInstallStatus

    data class Failed(val message: String?) : UpdateInstallStatus
}

/** Single Android OS adapter seam for the OTA updater lifecycle. */
interface UpdatePlatform {
    val packageName: String
    val updatesDir: File

    fun isScreenPinned(): Boolean

    fun canRequestPackageInstalls(): Boolean

    fun readApkVerificationInfo(apkFile: File): ApkVerificationInfo?

    fun readInstalledSigners(packageName: String): Set<String>?

    fun commitInstall(apkFile: File): Result<Unit>

    fun schedulePeriodicCheck(intervalHours: Long)

    fun cancelPeriodicCheck()

    fun notifyUpdateAvailable(manifest: UpdateManifest)
}

/**
 * Deep OTA updater module owning manifest evaluation, background scheduling/deduplication, install
 * status events, and staged-APK cleanup. [UpdateDownload] fetches the manifest and the APK, and
 * [ApkInstaller] installs it.
 */
class AppUpdater(
    private val platform: UpdatePlatform,
    settings: SettingsStore,
    httpClient: OkHttpClient = UpdateDownload.buildHttpClient(),
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val currentSdkInt: Int = Build.VERSION.SDK_INT,
    clockMillis: () -> Long = System::currentTimeMillis,
) {
    val rules =
        UpdateRules(
            settings = settings,
            newer = { raw -> (evaluate(raw) as? UpdateCheckResult.UpdateAvailable)?.manifest },
            versionOf = { it.versionCode.toString() },
            clockMillis = clockMillis,
        )
    private val download = UpdateDownload(UpdateManifest.SOURCE, httpClient)
    private val installer = ApkInstaller(platform, download, currentVersionCode)
    private val _installEvents = MutableSharedFlow<UpdateInstallStatus>(extraBufferCapacity = 4)
    val installEvents: SharedFlow<UpdateInstallStatus> = _installEvents

    fun canOpenExternalLink(): Boolean = !platform.isScreenPinned()

    /** Returns cached update status, clearing stale entries after an upgrade. */
    fun cachedState(): CachedUpdateState {
        val timestamp = rules.lastCheckMillis
        val cached = rules.cachedManifest
        val result =
            if (cached != null) {
                evaluate(cached).also {
                    if (
                        it !is UpdateCheckResult.UpdateAvailable &&
                            it !is UpdateCheckResult.IncompatibleSdk
                    ) {
                        rules.forgetManifest()
                    }
                }
            } else {
                null
            } ?: if (timestamp > 0L) UpdateCheckResult.UpToDate(currentVersionCode) else null

        return CachedUpdateState(timestamp, result)
    }

    /** Fetches `latest.json` over HTTPS, evaluates eligibility, and updates cached status. */
    suspend fun checkForUpdate(): Result<UpdateCheckResult> = catching {
        val manifest = UpdateManifest.parse(download.fetchManifest()).normalized()
        val evaluation = UpdateManifest.evaluate(manifest, currentVersionCode, currentSdkInt)

        rules.recordCheck(
            when (evaluation) {
                is UpdateCheckResult.UpdateAvailable,
                is UpdateCheckResult.IncompatibleSdk -> UpdateManifest.encode(manifest)
                is UpdateCheckResult.UpToDate,
                is UpdateCheckResult.InvalidManifest -> null
            },
        )
        evaluation
    }

    /** Null if [rawManifest] can't be read. */
    private fun evaluate(rawManifest: String): UpdateCheckResult? = runCatching {
        UpdateManifest.parse(rawManifest)
    }
        .getOrNull()
        ?.let { UpdateManifest.evaluate(it, currentVersionCode, currentSdkInt) }

    /** Synchronizes periodic background scheduling with the stored auto-update toggle. */
    fun syncSchedule() {
        if (rules.autoCheckEnabled) {
            platform.schedulePeriodicCheck(UpdateRules.CHECK_INTERVAL.inWholeHours)
        } else {
            platform.cancelPeriodicCheck()
        }
    }

    /** Persists the auto-update toggle and reschedules or cancels background work. */
    fun setAutoUpdateEnabled(enabled: Boolean) {
        rules.autoCheckEnabled = enabled
        syncSchedule()
    }

    /** Runs a check in the background and posts at most one notification for each release. */
    suspend fun runBackgroundCheck(): BackgroundCheckOutcome {
        val checked =
            if (rules.isCheckDue()) checkForUpdate()
            else
                Result.success(
                    cachedState().result ?: UpdateCheckResult.UpToDate(currentVersionCode),
                )
        val offered = rules.offered()
        return when {
            !rules.autoCheckEnabled -> BackgroundCheckOutcome.Disabled
            checked.isFailure -> BackgroundCheckOutcome.Failed(checked.exceptionOrNull()!!)
            offered == null -> BackgroundCheckOutcome.NoUpdate(checked.getOrThrow())
            rules.shouldNotify(offered) -> {
                platform.notifyUpdateAvailable(offered)
                rules.markNotified(offered)
                BackgroundCheckOutcome.UpdateNotified(offered)
            }
            else -> BackgroundCheckOutcome.NotNotified(offered)
        }
    }

    /** See [ApkInstaller.downloadAndInstall]. */
    suspend fun downloadAndInstall(
        manifest: UpdateManifest,
        onStage: (DownloadAndInstallStage) -> Unit = {},
    ): DownloadAndInstallOutcome = installer.downloadAndInstall(manifest, onStage)

    /**
     * Processes PackageInstaller broadcast outcomes, cleans staged APKs, and notifies observers.
     */
    fun onInstallCallback(status: UpdateInstallStatus, apkPath: String? = null) {
        apkPath?.let { File(it).delete() }
        download.clear(platform.updatesDir)
        _installEvents.tryEmit(status)
    }

    companion object {
        @Volatile private var sharedInstance: AppUpdater? = null

        /** Returns the process-wide [AppUpdater] wired to Android OS services and preferences. */
        fun getInstance(context: Context): AppUpdater {
            return sharedInstance
                ?: synchronized(this) {
                    sharedInstance
                        ?: run {
                            val appContext = context.applicationContext ?: context
                            PreferenceHelper.initialize(appContext)
                            AppUpdater(
                                platform = AndroidUpdatePlatform(appContext),
                                settings = PreferenceHelper.settingsStore,
                            )
                        }
                            .also { sharedInstance = it }
                }
        }

        internal fun fingerprintCertificate(certBytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(certBytes).joinToString("") {
                "%02x".format(it)
            }
    }
}
