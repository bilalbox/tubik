package com.github.libretube.shared.ui.browse

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.add_to_group
import com.github.libretube.shared.ui.resources.audio_only_default
import com.github.libretube.shared.ui.resources.enabled
import com.github.libretube.shared.ui.resources.feed_scope
import com.github.libretube.shared.ui.resources.feed_scope_all_uploads
import com.github.libretube.shared.ui.resources.feed_scope_series_only
import com.github.libretube.shared.ui.resources.ic_add_to_bookmark
import com.github.libretube.shared.ui.resources.ic_headphones
import com.github.libretube.shared.ui.resources.ic_playlist
import com.github.libretube.shared.ui.resources.ic_share
import com.github.libretube.shared.ui.resources.ic_subscriptions
import com.github.libretube.shared.ui.resources.off
import com.github.libretube.shared.ui.resources.playOnBackground
import com.github.libretube.shared.ui.resources.play_latest_videos
import com.github.libretube.shared.ui.resources.share

/** What can be done with a channel. None of it weakens protection or needs the Parent PIN. */
enum class ChannelOption {
    SHARE,
    PLAY_LATEST,
    PLAY_ON_BACKGROUND,
    ADD_TO_GROUP,
    FEED_SCOPE,
    AUDIO_ONLY_DEFAULT,
}

data class ChannelOptionsState(
    val isSubscribed: Boolean,
    val isSeriesOnly: Boolean,
    val isAudioOnly: Boolean,
)

fun channelOptions(state: ChannelOptionsState): List<ChannelOption> =
    ChannelOption.entries.filter {
        when (it) {
            ChannelOption.ADD_TO_GROUP,
            ChannelOption.FEED_SCOPE -> state.isSubscribed
            else -> true
        }
    }

fun ChannelOption.toSheetItem(state: ChannelOptionsState, onSelect: () -> Unit): SheetItem =
    when (this) {
        ChannelOption.SHARE ->
            SheetItem(Res.string.share, Res.drawable.ic_share, onSelect = onSelect)
        ChannelOption.PLAY_LATEST ->
            SheetItem(Res.string.play_latest_videos, Res.drawable.ic_playlist, onSelect = onSelect)
        ChannelOption.PLAY_ON_BACKGROUND ->
            SheetItem(Res.string.playOnBackground, Res.drawable.ic_headphones, onSelect = onSelect)
        ChannelOption.ADD_TO_GROUP ->
            SheetItem(Res.string.add_to_group, Res.drawable.ic_add_to_bookmark, onSelect = onSelect)
        ChannelOption.FEED_SCOPE ->
            SheetItem(
                Res.string.feed_scope,
                Res.drawable.ic_subscriptions,
                if (state.isSeriesOnly) Res.string.feed_scope_series_only
                else Res.string.feed_scope_all_uploads,
                onSelect,
            )
        ChannelOption.AUDIO_ONLY_DEFAULT ->
            SheetItem(
                Res.string.audio_only_default,
                Res.drawable.ic_headphones,
                if (state.isAudioOnly) Res.string.enabled else Res.string.off,
                onSelect,
            )
    }
