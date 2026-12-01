package com.github.libretube.ui.activities

import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.appcompat.app.AppCompatActivity
import com.github.libretube.constants.IntentData
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.ui.dialogs.DownloadExportDialog

/**
 * Exports a downloaded video to a file the user picks. Construct it together with [activity]. Which
 * video it is gets saved because Android may kill the app while the picker is open.
 */
internal class DownloadExportPicker(private val activity: AppCompatActivity) {
    private var pending: String? = null

    private val createFile =
        activity.registerForActivityResult(CreateDocument("video/mp4")) { uri ->
            val videoId =
                pending
                    ?: activity.savedStateRegistry
                        .consumeRestoredStateForKey(STATE)
                        ?.getString(IntentData.videoId)
            pending = null
            if (uri == null || videoId == null) return@registerForActivityResult
            DownloadExportDialog()
                .apply {
                    arguments =
                        legacyBundleOf(
                            IntentData.videoId to videoId,
                            IntentData.outputUri to uri.toString(),
                        )
                }
                .show(activity.supportFragmentManager, null)
        }

    init {
        activity.savedStateRegistry.registerSavedStateProvider(STATE) {
            Bundle().apply { putString(IntentData.videoId, pending) }
        }
    }

    fun start(videoId: String, title: String) {
        pending = videoId
        createFile.launch(title)
    }

    private companion object {
        const val STATE = "download_export"
    }
}
