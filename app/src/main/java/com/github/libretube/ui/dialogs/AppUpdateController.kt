package com.github.libretube.ui.dialogs

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import com.github.libretube.R
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.shared.ui.dialogs.UpdateState
import com.github.libretube.updater.AppUpdater
import com.github.libretube.updater.DownloadAndInstallOutcome
import com.github.libretube.updater.UpdateCheckResult
import com.github.libretube.updater.UpdateInstallStatus
import com.github.libretube.updater.UpdateManifest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the app update dialog shows of [AppUpdater]'s checks, downloads and installs, without
 * deciding anything of that itself. Nothing leaves the app while the screen is pinned.
 */
internal class AppUpdateController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onStateUpdated: () -> Unit,
    private val updater: AppUpdater = AppUpdater.getInstance(context),
    private val initialManifest: UpdateManifest? = null,
    private val autoInstall: Boolean = false,
) {
    var state by
        mutableStateOf(UpdateState("", actionLabel = context.getString(R.string.update_check_now)))
        private set

    /** Whether to explain how to allow installing the update. */
    var asksForPermission by mutableStateOf(false)

    /** The update was installed, and the dialog has nothing left to show. */
    var onSucceeded: () -> Unit = {}

    private var manifest: UpdateManifest? = null
    private val jobs = mutableListOf<Job>()

    private val pinned
        get() = context.getString(R.string.update_unpin_before_install)

    fun start() {
        jobs += scope.launch { updater.installEvents.collectLatest(::onInstallEvent) }
        val direct = initialManifest
        if (direct != null && autoInstall) {
            state = show(UpdateCheckResult.UpdateAvailable(direct))
            install(direct)
            return
        }
        val cached = updater.cachedState().result
        state =
            if (cached != null) show(cached)
            else withButtons(state.copy(status = context.getString(R.string.update_checking)))
        check()
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
    }

    private fun onInstallEvent(event: UpdateInstallStatus) {
        state = state.copy(progress = null)
        when (event) {
            UpdateInstallStatus.BlockedByScreenPin -> state = state.copy(status = pinned)
            UpdateInstallStatus.Succeeded -> {
                state = state.copy(status = context.getString(R.string.update_install_success))
                onSucceeded()
            }
            UpdateInstallStatus.Aborted -> state = withButtons(state)
            is UpdateInstallStatus.Failed ->
                state =
                    withButtons(
                        state.copy(
                            status =
                                context.getString(
                                    R.string.update_install_failed,
                                    event.message ?: "",
                                ),
                        ),
                    )
        }
    }

    private fun show(result: UpdateCheckResult): UpdateState {
        manifest = (result as? UpdateCheckResult.UpdateAvailable)?.manifest
        return withButtons(state.showing(context, result))
    }

    private fun withButtons(state: UpdateState): UpdateState {
        val manifest = manifest
        val notes = manifest?.releaseNotesUrl.orEmpty()
        return state.copy(
            actionLabel =
                context.getString(
                    if (manifest != null) R.string.update_download_and_install
                    else R.string.update_check_now,
                ),
            canAct = true,
            hasNotes = notes.isNotBlank() && UpdateManifest.isAllowedReleaseNotesUrl(notes),
        )
    }

    fun act() {
        val manifest = manifest
        if (manifest != null) install(manifest) else check()
    }

    fun openNotes() {
        val notes = manifest?.releaseNotesUrl ?: return
        if (updater.canOpenExternalLink()) IntentHelper.openLinkFromHref(context, notes)
        else state = state.copy(status = pinned)
    }

    fun openPermission() {
        if (updater.canOpenExternalLink()) {
            val uri = "package:${context.packageName}".toUri()
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri))
        } else {
            state = state.copy(status = pinned)
        }
    }

    private fun check() {
        state =
            state.copy(
                canAct = false,
                progress = Float.NaN,
                status =
                    if (manifest == null) context.getString(R.string.update_checking)
                    else state.status,
            )
        jobs += scope.launch {
            val result = withContext(Dispatchers.IO) { updater.checkForUpdate() }
            state = state.copy(progress = null, canAct = true)
            onStateUpdated()
            state =
                result.fold(::show) {
                    withButtons(
                        state.copy(
                            status =
                                context.getString(
                                    R.string.update_check_failed,
                                    it.displayMessage(),
                                ),
                        ),
                    )
                }
        }
    }

    private fun install(manifest: UpdateManifest) {
        state =
            state.copy(
                canAct = false,
                progress = 0f,
                status = context.getString(R.string.update_downloading),
            )
        jobs += scope.launch {
            val outcome =
                withContext(Dispatchers.IO) {
                    updater.downloadAndInstall(manifest) { stage ->
                        scope.launch(Dispatchers.Main) { state = state.showing(context, stage) }
                    }
                }
            if (outcome == DownloadAndInstallOutcome.InstallCommitted) return@launch
            if (outcome == DownloadAndInstallOutcome.NeedsUnknownSourcesPermission) {
                asksForPermission = true
            }
            state =
                state.copy(
                    progress = null,
                    canAct = true,
                    status = outcomeStatus(context, outcome) ?: state.status,
                )
        }
    }
}
