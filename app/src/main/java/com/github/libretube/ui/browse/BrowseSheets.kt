package com.github.libretube.ui.browse

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.browse.channelOptions
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.ui.sheets.ChannelActions
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.ui.sheets.VideoActions
import kotlinx.coroutines.launch

/** Opens a video, channel or playlist. */
internal fun ComposeBrowseFragment.openItem(item: ContentItem, timestamp: Long = 0) {
    val context = requireContext()
    when (item.type) {
        StreamItem.TYPE_CHANNEL -> NavigationHelper.navigateChannel(context, item.url)
        StreamItem.TYPE_PLAYLIST ->
            NavigationHelper.navigatePlaylist(context, item.url, PlaylistType.PUBLIC)
        else ->
            NavigationHelper.navigateVideo(
                context,
                PlayerData(item.url.toID(), timestamp = timestamp),
                ownerChannelId = item.uploaderUrl,
            )
    }
}

/** What can be done with a video, channel or playlist. */
internal suspend fun ComposeBrowseFragment.itemOptions(
    item: ContentItem,
    isSubscribed: Boolean,
    onWatchedChanged: () -> Unit,
): List<SheetItem> {
    val id = item.url.toID()
    return when (item.type) {
        StreamItem.TYPE_CHANNEL ->
            channelItems(
                ChannelActions(browseActivity, id, item.name, item.thumbnail, isSubscribed) {
                    showAddToGroup(id)
                },
            )
        StreamItem.TYPE_PLAYLIST -> {
            val name = item.name.orEmpty()
            val type = PlaylistType.PUBLIC
            playlistItems(PlaylistActions(browseActivity, id, name, type, item.thumbnail))
        }
        else -> videoItems(VideoActions(browseActivity, item.toStreamItem()), onWatchedChanged)
    }
}

internal fun ComposeBrowseFragment.channelItems(actions: ChannelActions): List<SheetItem> {
    val state = actions.state()
    return channelOptions(state).map { option ->
        option.toSheetItem(state) { lifecycleScope.launch { actions.run(option) } }
    }
}

internal suspend fun ComposeBrowseFragment.playlistItems(
    actions: PlaylistActions,
    type: PlaylistType = PlaylistType.PUBLIC,
    onDone: () -> Unit = {},
): List<SheetItem> {
    // only public playlists can be followed
    val isFollowed = if (type == PlaylistType.PUBLIC) actions.isFollowed() else null
    return actions.options(isFollowed).map { option ->
        option.toSheetItem {
            lifecycleScope.launch {
                actions.run(option)
                onDone()
            }
        }
    }
}

internal suspend fun ComposeBrowseFragment.videoItems(
    actions: VideoActions,
    onWatchedChanged: () -> Unit,
): List<SheetItem> =
    actions.options().map { option ->
        option.toSheetItem {
            lifecycleScope.launch { if (actions.run(option) != null) onWatchedChanged() }
        }
    }

internal fun ComposeBrowseFragment.showMusicRemovalChanged(removesMusic: Boolean) {
    val message =
        if (removesMusic) R.string.music_removal_channel_on else R.string.music_removal_channel_off
    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
}
