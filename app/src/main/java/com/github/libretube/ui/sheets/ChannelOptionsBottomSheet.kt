package com.github.libretube.ui.sheets

import android.os.Bundle
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.menuoption.ChannelBottomSheetItem
import com.github.libretube.helpers.ContextHelper
import com.github.libretube.shared.ui.browse.ChannelOption
import com.github.libretube.shared.ui.browse.ChannelOptionsState
import com.github.libretube.shared.ui.browse.channelOptions
import com.github.libretube.ui.base.BaseActivity

/**
 * Dialog with different options for a selected channel.
 *
 * Needs the channelId to load the content from the right channel.
 */
class ChannelOptionsBottomSheet : BaseBottomSheet() {
    private fun ChannelOption.toItem(state: ChannelOptionsState): ChannelBottomSheetItem =
        when (this) {
            ChannelOption.SHARE -> ChannelBottomSheetItem.Share
            ChannelOption.PLAY_LATEST -> ChannelBottomSheetItem.PlayLatestVideos
            ChannelOption.PLAY_ON_BACKGROUND -> ChannelBottomSheetItem.PlayOnBackground
            ChannelOption.ADD_TO_GROUP -> ChannelBottomSheetItem.AddToGroup
            ChannelOption.FEED_SCOPE -> ChannelBottomSheetItem.FeedScope(state.isSeriesOnly)
            ChannelOption.AUDIO_ONLY_DEFAULT ->
                ChannelBottomSheetItem.AudioOnlyDefault(state.isAudioOnly)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val channelName = arguments?.getString(IntentData.channelName)
        val actions =
            ChannelActions(
                ContextHelper.unwrapActivity<BaseActivity>(requireContext()),
                arguments?.getString(IntentData.channelId)!!,
                channelName,
                arguments?.getString(IntentData.channelAvatar),
                arguments?.getBoolean(IntentData.isSubscribed, false) ?: false,
                parentFragmentManager,
            )

        setTitle(channelName)

        val state = actions.state()
        val options = channelOptions(state)
        setItems(options.map { it.toItem(state) }) { which -> actions.run(options[which]) }
    }
}
