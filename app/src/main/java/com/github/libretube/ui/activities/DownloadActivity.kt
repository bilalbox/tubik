package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.util.TextUtils

class DownloadActivity : BaseActivity() {
    override val isDialogActivity: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val intentData =
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let {
                IntentHelper.resolveType(it.toUri())
            }

        val videoId = intentData?.getStringExtra(IntentData.videoId)
        val playlistId = intentData?.getStringExtra(IntentData.playlistId)
        when {
            videoId != null -> dialogs.show(ActivityDialog.Download(videoId))
            playlistId != null ->
                dialogs.show(
                    ActivityDialog.DownloadPlaylist(
                        playlistId,
                        intent.getStringExtra(Intent.EXTRA_TITLE)
                            ?: TextUtils.getFileSafeTimeStampNow(),
                        PlaylistType.PUBLIC,
                    ),
                )
            else -> finish()
        }
        dialogs.onClosed = ::finish
    }
}
