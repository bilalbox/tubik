package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.constants.IntentData
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Adds a video that another app shares to a playlist. */
class AddToPlaylistActivity : BaseActivity() {
    override val isDialogActivity: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val videoId =
            intent
                .getStringExtra(Intent.EXTRA_TEXT)
                ?.let { IntentHelper.resolveType(it.toUri()) }
                ?.getStringExtra(IntentData.videoId)

        if (videoId == null) {
            finish()
            return
        }
        // there is nothing else to see
        dialogs.onClosed = ::finish
        // otherwise the dialog is restored
        if (savedInstanceState != null) return

        lifecycleScope.launch {
            val video =
                try {
                    withContext(Dispatchers.IO) {
                        MediaServiceRepository.instance.getStreams(videoId).toStreamItem(videoId)
                    }
                } catch (e: Exception) {
                    toastFromMainDispatcher(R.string.unknown_error)
                    finish()
                    return@launch
                }
            showPlaylistDialog(PlaylistDialog.AddTo(video))
        }
    }
}
