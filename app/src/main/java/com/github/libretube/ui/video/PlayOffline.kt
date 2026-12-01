package com.github.libretube.ui.video

import androidx.lifecycle.LifecycleOwner
import com.github.libretube.constants.IntentData
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.dialogs.PlayOfflineDialog

/** Lets the user choose between the video and its [download]. */
internal fun askToPlayOffline(
    activity: BaseActivity,
    owner: LifecycleOwner,
    download: DownloadWithItems,
    onChosen: (isOffline: Boolean) -> Unit,
) {
    val fragments = activity.supportFragmentManager
    fragments.setFragmentResultListener(
        PlayOfflineDialog.PLAY_OFFLINE_DIALOG_REQUEST_KEY,
        owner,
    ) { _, result ->
        onChosen(result.getBoolean(IntentData.isPlayingOffline))
    }
    val info = DownloadHelper.extractDownloadInfoText(activity, download).toTypedArray()
    PlayOfflineDialog()
        .apply {
            arguments =
                legacyBundleOf(
                    IntentData.videoId to download.download.videoId,
                    IntentData.videoTitle to download.download.title,
                    IntentData.downloadInfo to info,
                )
        }
        .show(fragments, null)
}
