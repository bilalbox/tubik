package com.github.libretube.updater

import com.github.libretube.domain.update.ChecksumMismatchException
import com.github.libretube.domain.update.UpdateDownload
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Downloads, verifies and installs an update, with the Screen Pin guards around it. */
internal class ApkInstaller(
    private val platform: UpdatePlatform,
    private val download: UpdateDownload,
    private val currentVersionCode: Int,
) {
    /**
     * Executes the complete interactive OTA install flow: pre-check Screen Pin & Unknown Sources ->
     * HTTPS download -> SHA-256 + signing-certificate verification -> post-download Screen Pin &
     * Unknown Sources re-check -> PackageInstaller commit. Deletes staged APKs on every failure or
     * blocked path. Nothing is installed once this is cancelled.
     */
    suspend fun downloadAndInstall(
        manifest: UpdateManifest,
        onStage: (DownloadAndInstallStage) -> Unit,
    ): DownloadAndInstallOutcome {
        val preBlocked = checkPreconditions()
        val outcome =
            if (preBlocked != null) {
                preBlocked
            } else {
                executeDownloadVerifyAndCommit(manifest, onStage)
            }
        return outcome
    }

    private fun checkPreconditions(): DownloadAndInstallOutcome? =
        when {
            platform.isScreenPinned() -> DownloadAndInstallOutcome.BlockedByScreenPin
            !platform.canRequestPackageInstalls() ->
                DownloadAndInstallOutcome.NeedsUnknownSourcesPermission
            else -> null
        }

    private suspend fun executeDownloadVerifyAndCommit(
        manifest: UpdateManifest,
        onStage: (DownloadAndInstallStage) -> Unit,
    ): DownloadAndInstallOutcome {
        val safeVersion = manifest.versionName.replace(SAFE_VERSION_REGEX, "_")
        val apkFile = File(platform.updatesDir, "tubik-v$safeVersion.apk")
        var outcome: DownloadAndInstallOutcome? = null
        try {
            val downloaded = catching {
                download.fetchFile(manifest.apk, apkFile) { bytesRead, totalBytes ->
                    onStage(DownloadAndInstallStage.Downloading(bytesRead, totalBytes))
                }
            }
            outcome =
                downloaded.fold(
                    onSuccess = { verifyAndCommit(manifest, apkFile, onStage) },
                    onFailure = ::downloadFailure,
                )
            return outcome
        } finally {
            if (outcome != DownloadAndInstallOutcome.InstallCommitted) apkFile.delete()
        }
    }

    private fun downloadFailure(error: Throwable): DownloadAndInstallOutcome =
        if (error is ChecksumMismatchException) {
            DownloadAndInstallOutcome.VerificationFailed(
                VerificationResult.Sha256Mismatch(error.expected, error.actual),
            )
        } else {
            DownloadAndInstallOutcome.DownloadFailed(error)
        }

    private suspend fun verifyAndCommit(
        manifest: UpdateManifest,
        apkFile: File,
        onStage: (DownloadAndInstallStage) -> Unit,
    ): DownloadAndInstallOutcome {
        onStage(DownloadAndInstallStage.Verifying)
        val verification = verifySignatures(apkFile, manifest.versionCode.toLong())
        val blocked = checkPreconditions()
        currentCoroutineContext().ensureActive()
        return when {
            verification != VerificationResult.Success ->
                DownloadAndInstallOutcome.VerificationFailed(verification)
            blocked != null -> blocked
            else -> {
                onStage(DownloadAndInstallStage.Installing)
                platform
                    .commitInstall(apkFile)
                    .fold(
                        onSuccess = { DownloadAndInstallOutcome.InstallCommitted },
                        onFailure = { DownloadAndInstallOutcome.InstallFailed(it) },
                    )
            }
        }
    }

    private fun verifySignatures(apkFile: File, expectedVersionCode: Long): VerificationResult {
        val expectedPackage = platform.packageName
        val archiveInfo = platform.readApkVerificationInfo(apkFile)
        val installedSigners = platform.readInstalledSigners(expectedPackage)
        return when {
            archiveInfo == null || archiveInfo.packageName != expectedPackage ->
                VerificationResult.PackageMismatch(
                    expected = expectedPackage,
                    actual = archiveInfo?.packageName,
                )
            installedSigners.isNullOrEmpty() || archiveInfo.signerSha256Set.isEmpty() ->
                VerificationResult.MissingSignatures
            archiveInfo.signerSha256Set != installedSigners -> VerificationResult.SignatureMismatch
            archiveInfo.versionCode != expectedVersionCode ||
                archiveInfo.versionCode <= currentVersionCode ->
                VerificationResult.VersionMismatch(
                    expected = expectedVersionCode,
                    actual = archiveInfo.versionCode,
                )
            else -> VerificationResult.Success
        }
    }

    private companion object {
        val SAFE_VERSION_REGEX = Regex("[^A-Za-z0-9._-]")
    }
}

/** Like [runCatching], but being cancelled isn't a failure. */
internal inline fun <T> catching(block: () -> T): Result<T> =
    runCatching(block).onFailure { if (it is CancellationException) throw it }
