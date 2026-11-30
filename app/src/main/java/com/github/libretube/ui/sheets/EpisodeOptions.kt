package com.github.libretube.ui.sheets

import androidx.fragment.app.Fragment
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.extensions.jsonArg
import com.github.libretube.extensions.legacyBundleOf

/**
 * Shows the options of an episode. [onWatchedChanged] has to reload the list: unlike the Videos
 * list, which only updates the row, Episodes never shows watched videos.
 */
fun Fragment.showEpisodeOptions(episode: StreamItem, onWatchedChanged: () -> Unit) {
    val fragmentManager = requireActivity().supportFragmentManager
    fragmentManager.setFragmentResultListener(
        VideoOptionsBottomSheet.VIDEO_OPTIONS_SHEET_REQUEST_KEY,
        viewLifecycleOwner,
    ) { _, _ ->
        onWatchedChanged()
    }
    VideoOptionsBottomSheet()
        .apply { arguments = legacyBundleOf(jsonArg(IntentData.streamItem, episode)) }
        .show(fragmentManager, VideoOptionsBottomSheet::class.java.name)
}
