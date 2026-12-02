package com.github.libretube.ui.dialogs

import android.content.Context
import com.github.libretube.BuildConfig
import com.github.libretube.R
import com.github.libretube.shared.ui.dialogs.UpdateState
import com.github.libretube.updater.DownloadAndInstallOutcome
import com.github.libretube.updater.DownloadAndInstallStage
import com.github.libretube.updater.UpdateCheckResult
import com.github.libretube.updater.UpdateManifest
import com.github.libretube.updater.VerificationResult

private const val Percent = 100
private const val BytesPerMib = 1024.0 * 1024.0

internal fun Throwable.displayMessage(): String = localizedMessage ?: javaClass.simpleName

/** What a check found, with the details of an update. */
internal fun UpdateState.showing(context: Context, result: UpdateCheckResult): UpdateState =
    when (result) {
        is UpdateCheckResult.UpdateAvailable ->
            copy(
                status =
                    context.getString(
                        R.string.update_available_header,
                        result.manifest.versionName,
                        BuildConfig.VERSION_NAME,
                    ),
                details = releaseDetails(context, result.manifest),
            )
        is UpdateCheckResult.UpToDate ->
            copy(
                status =
                    context.getString(R.string.update_summary_up_to_date, BuildConfig.VERSION_NAME),
                details = null,
            )
        is UpdateCheckResult.IncompatibleSdk ->
            copy(
                status =
                    context.getString(
                        R.string.update_summary_incompatible,
                        BuildConfig.VERSION_NAME,
                        result.manifest.versionName,
                        result.manifest.minSdk,
                    ),
                details = null,
            )
        is UpdateCheckResult.InvalidManifest ->
            copy(
                status = context.getString(R.string.update_check_failed, result.reason),
                details = null,
            )
    }

/** Where a download and install is. A download of unknown size isn't shown. */
internal fun UpdateState.showing(context: Context, stage: DownloadAndInstallStage): UpdateState =
    when (stage) {
        is DownloadAndInstallStage.Downloading -> {
            if (stage.totalBytes <= 0L) {
                this
            } else {
                val percent =
                    ((stage.bytesRead * Percent) / stage.totalBytes).toInt().coerceIn(0, Percent)
                copy(
                    progress = percent / Percent.toFloat(),
                    status = context.getString(R.string.update_downloading_progress, percent),
                )
            }
        }
        DownloadAndInstallStage.Verifying ->
            copy(progress = Float.NaN, status = context.getString(R.string.update_verifying))
        DownloadAndInstallStage.Installing ->
            copy(progress = Float.NaN, status = context.getString(R.string.update_install_starting))
    }

/** What went wrong, or null if the status stays as it is. */
internal fun outcomeStatus(context: Context, outcome: DownloadAndInstallOutcome): String? =
    when (outcome) {
        DownloadAndInstallOutcome.BlockedByScreenPin ->
            context.getString(R.string.update_unpin_before_install)
        is DownloadAndInstallOutcome.DownloadFailed ->
            context.getString(R.string.update_download_failed, outcome.error.displayMessage())
        is DownloadAndInstallOutcome.VerificationFailed ->
            if (outcome.result == VerificationResult.Success) null
            else context.getString(R.string.update_verification_failed)
        is DownloadAndInstallOutcome.InstallFailed ->
            context.getString(R.string.update_install_failed, outcome.error.displayMessage())
        DownloadAndInstallOutcome.NeedsUnknownSourcesPermission,
        DownloadAndInstallOutcome.InstallCommitted -> null
    }

private fun releaseDetails(context: Context, manifest: UpdateManifest): String {
    val lines = mutableListOf<String>()
    if (manifest.sizeBytes > 0L) {
        lines += context.getString(R.string.update_size_mb, manifest.sizeBytes / BytesPerMib)
    }
    lines += context.getString(R.string.update_release_notes_label)
    lines += manifest.changelog.ifBlank { context.getString(R.string.update_no_release_notes) }
    return lines.joinToString("\n")
}
