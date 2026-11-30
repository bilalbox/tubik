package com.github.libretube.ui.sheets

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.menuoption.PlayListBottomSheetItem
import com.github.libretube.extensions.serializable
import com.github.libretube.helpers.ContextHelper
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.ui.base.BaseActivity
import kotlinx.coroutines.launch

class PlaylistOptionsBottomSheet : BaseBottomSheet() {
    private fun PlaylistOption.toItem(): PlayListBottomSheetItem =
        when (this) {
            PlaylistOption.PLAY_ON_BACKGROUND -> PlayListBottomSheetItem.PlayOnBackground
            PlaylistOption.DOWNLOAD -> PlayListBottomSheetItem.Download
            PlaylistOption.ADD_TO_QUEUE -> PlayListBottomSheetItem.AddToQueue
            PlaylistOption.SHARE -> PlayListBottomSheetItem.Share
            PlaylistOption.CLONE -> PlayListBottomSheetItem.Clone
            PlaylistOption.FOLLOW -> PlayListBottomSheetItem.Follow
            PlaylistOption.UNFOLLOW -> PlayListBottomSheetItem.Unfollow
            PlaylistOption.EXPORT -> PlayListBottomSheetItem.Export
            PlaylistOption.RENAME -> PlayListBottomSheetItem.Rename
            PlaylistOption.CHANGE_DESCRIPTION -> PlayListBottomSheetItem.ChangeDescription
            PlaylistOption.DELETE -> PlayListBottomSheetItem.Delete
        }

    private fun show(actions: PlaylistActions, isFollowed: Boolean?) {
        val options = actions.options(isFollowed)
        setItems(options.map { it.toItem() }) { which -> actions.run(options[which]) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val arguments = requireArguments()
        val name = arguments.getString(IntentData.playlistName)!!
        val actions =
            PlaylistActions(
                ContextHelper.unwrapActivity<BaseActivity>(requireContext()),
                arguments.getString(IntentData.playlistId)!!,
                name,
                arguments.serializable(IntentData.playlistType)!!,
                arguments.getString(IntentData.playlistThumbnail),
            )

        setTitle(name)
        show(actions, null)

        // we have to update the options list as soon as we know whether the playlist is followed
        lifecycleScope.launch { actions.isFollowed()?.let { show(actions, it) } }
    }

    companion object {
        const val PLAYLIST_OPTIONS_REQUEST_KEY = "playlist_options_request_key"
    }
}
