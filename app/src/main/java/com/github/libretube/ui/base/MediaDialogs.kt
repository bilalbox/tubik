package com.github.libretube.ui.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.browse.OptionsSheet
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.shared.ui.dialogs.ChoicesDialog
import com.github.libretube.shared.ui.dialogs.ExportDialog
import com.github.libretube.shared.ui.dialogs.PlayOfflineDialog
import com.github.libretube.shared.ui.dialogs.QuestionDialog
import com.github.libretube.shared.ui.dialogs.ShareDialog
import com.github.libretube.shared.ui.dialogs.UpdateDialog
import com.github.libretube.ui.dialogs.DownloadExports
import com.github.libretube.ui.dialogs.PlaylistDownloadChoices
import com.github.libretube.ui.dialogs.Sharing
import com.github.libretube.ui.dialogs.VideoDownloadChoices
import com.github.libretube.ui.sheets.VideoActions
import kotlinx.coroutines.launch

/** The dialogs about sharing, downloading and updating, which any activity may show. */
@Composable
internal fun MediaDialog(dialog: ActivityDialog, activity: BaseActivity, onDismiss: () -> Unit) {
    when (dialog) {
        is ActivityDialog.Share -> Share(dialog, activity, onDismiss)
        is ActivityDialog.Download -> Download(dialog.videoId, activity, onDismiss)
        is ActivityDialog.DownloadPlaylist -> {
            val choices =
                remember(dialog) {
                    PlaylistDownloadChoices(activity, dialog.id, dialog.name, dialog.type)
                }
            ChoicesDialog(
                activity.getString(R.string.download_playlist),
                dialog.name,
                choices.fields,
                activity.getString(R.string.download),
                { if (choices.download(it)) onDismiss() },
                onDismiss,
                note = activity.getString(R.string.download_playlist_note),
            )
        }
        is ActivityDialog.PlayOffline ->
            PlayOfflineDialog(dialog.title, dialog.details) {
                onDismiss()
                dialog.onChoice(it)
            }
        is ActivityDialog.Export -> {
            val isDone = DownloadExports.isDone[dialog.videoId]
            val dismiss by rememberUpdatedState(onDismiss)
            // it failed, or the app was closed while it was going on
            LaunchedEffect(isDone == null) { if (isDone == null) dismiss() }
            if (isDone != null) ExportDialog(isDone, onDismiss)
        }
        is ActivityDialog.Update -> Update(dialog, activity, onDismiss)
        is ActivityDialog.VideoOptions -> VideoOptions(dialog, activity, onDismiss)
        else -> Unit
    }
}

@Composable
private fun Share(dialog: ActivityDialog.Share, activity: BaseActivity, onDismiss: () -> Unit) {
    var seconds by remember(dialog) { mutableLongStateOf(dialog.seconds ?: 0L) }
    if (dialog.seconds == null && dialog.target.type == ShareObjectType.VIDEO) {
        LaunchedEffect(dialog) { Sharing.watchedSeconds(dialog.target.id)?.let { seconds = it } }
    }
    ShareDialog(
        dialog.target,
        seconds,
        PreferenceHelper.getBoolean(PreferenceKeys.SHARE_WITH_TIME_CODE, false),
        { PreferenceHelper.putBoolean(PreferenceKeys.SHARE_WITH_TIME_CODE, it) },
        { Sharing.copy(activity, it) },
        { Sharing.send(activity, it, dialog.title, dialog.preview) },
        onDismiss,
    )
}

@Composable
private fun Download(videoId: String, activity: BaseActivity, onDismiss: () -> Unit) {
    val choices = remember(videoId) { VideoDownloadChoices(activity, videoId) }
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(choices) { choices.load(this) { dismiss() } }
    ChoicesDialog(
        activity.getString(R.string.download),
        choices.title.ifEmpty { null },
        choices.fields,
        activity.getString(R.string.download),
        { if (choices.download(it)) onDismiss() },
        onDismiss,
        choices.isDownloaded,
    )
}

@Composable
private fun Update(dialog: ActivityDialog.Update, activity: BaseActivity, onDismiss: () -> Unit) {
    val controller = dialog.controller
    DisposableEffect(controller) {
        controller.onSucceeded = onDismiss
        controller.start()
        onDispose(controller::stop)
    }
    UpdateDialog(
        activity.getString(R.string.app_updates),
        controller.state,
        controller::act,
        controller::openNotes,
        onDismiss,
    )
    if (controller.asksForPermission) {
        QuestionDialog(
            activity.getString(R.string.update_unknown_sources_title),
            activity.getString(R.string.update_unknown_sources_message),
            activity.getString(R.string.update_open_install_permission),
            controller::openPermission,
        ) {
            controller.asksForPermission = false
        }
    }
}

@Composable
private fun VideoOptions(
    dialog: ActivityDialog.VideoOptions,
    activity: BaseActivity,
    onDismiss: () -> Unit,
) {
    val actions = remember(dialog) { VideoActions(activity, dialog.video, dialog.playlistId) }
    var items by remember(dialog) { mutableStateOf<List<SheetItem>?>(null) }
    LaunchedEffect(dialog) {
        items =
            actions.options().map { option ->
                option.toSheetItem {
                    // it goes on when the sheet is closed
                    activity.lifecycleScope.launch {
                        if (actions.run(option) != null) dialog.onWatchedChanged?.invoke()
                    }
                }
            }
    }
    items?.let { OptionsSheet(dialog.video.title.orEmpty(), it, onDismiss) }
}
