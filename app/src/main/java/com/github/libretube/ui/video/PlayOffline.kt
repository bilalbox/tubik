package com.github.libretube.ui.video

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.BaseActivity

/** Lets the user choose between the video and its [download]. */
internal fun askToPlayOffline(
    activity: BaseActivity,
    owner: LifecycleOwner,
    download: DownloadWithItems,
    onChosen: (isOffline: Boolean) -> Unit,
) {
    val details = DownloadHelper.extractDownloadInfoText(activity, download)
    activity.dialogs.show(
        ActivityDialog.PlayOffline(download.download.title, details) { isOffline ->
            // the video may have been closed in the meantime
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) onChosen(isOffline)
        },
    )
}
