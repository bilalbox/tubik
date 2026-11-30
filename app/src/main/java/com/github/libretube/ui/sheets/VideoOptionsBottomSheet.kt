package com.github.libretube.ui.sheets

import android.os.Bundle
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.menuoption.VideoBottomSheetItem
import com.github.libretube.extensions.getJson
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.ContextHelper
import com.github.libretube.shared.ui.browse.VideoOption
import com.github.libretube.ui.base.BaseActivity
import kotlinx.coroutines.launch

/** Dialog with different options for a selected video. */
class VideoOptionsBottomSheet : BaseBottomSheet() {
    private fun VideoOption.toItem(): VideoBottomSheetItem =
        when (this) {
            VideoOption.PLAY_ON_BACKGROUND -> VideoBottomSheetItem.PlayOnBackground
            VideoOption.PLAY_NEXT -> VideoBottomSheetItem.PlayNext
            VideoOption.ADD_TO_QUEUE -> VideoBottomSheetItem.AddToQueue
            VideoOption.MARK_UNWATCHED -> VideoBottomSheetItem.MarkAsUnwatched
            VideoOption.MARK_WATCHED -> VideoBottomSheetItem.MarkAsWatched
            VideoOption.ADD_TO_PLAYLIST -> VideoBottomSheetItem.AddToPlaylist
            VideoOption.DOWNLOAD -> VideoBottomSheetItem.Download
            VideoOption.SHARE -> VideoBottomSheetItem.Share
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val streamItem = arguments?.getJson<StreamItem>(IntentData.streamItem)!!
        setTitle(streamItem.title)
        super.onCreate(savedInstanceState)
        if (streamItem.url == null) return

        val actions =
            VideoActions(
                ContextHelper.unwrapActivity<BaseActivity>(requireContext()),
                streamItem,
                arguments?.getString(IntentData.playlistId),
                parentFragmentManager,
            )
        // set the list exactly once, so the visible sheet never has to rewrite its rows
        lifecycleScope.launch {
            val options = actions.options()
            setItems(options.map { it.toItem() }) { which ->
                actions.run(options[which])?.let { isWatched ->
                    setFragmentResult(
                        VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                        legacyBundleOf(IS_VIDEO_WATCHED to isWatched),
                    )
                }
            }
        }
    }

    companion object {
        const val VIDEO_OPTIONS_SHEET_REQUEST_KEY = "video_options_sheet_request_key"
        const val IS_VIDEO_WATCHED = "isVideoWatched"
    }
}
