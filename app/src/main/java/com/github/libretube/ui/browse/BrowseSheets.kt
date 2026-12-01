package com.github.libretube.ui.browse

import android.widget.Toast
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
internal fun BrowsePage.openItem(item: ContentItem, timestamp: Long = 0) {
    val context = activity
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
internal suspend fun BrowsePage.itemOptions(
    item: ContentItem,
    isSubscribed: Boolean,
    onWatchedChanged: () -> Unit,
): List<SheetItem> {
    val id = item.url.toID()
    return when (item.type) {
        StreamItem.TYPE_CHANNEL ->
            channelItems(
                ChannelActions(activity, id, item.name, item.thumbnail, isSubscribed) {
                    showAddToGroup(id)
                },
            )
        StreamItem.TYPE_PLAYLIST -> {
            val name = item.name.orEmpty()
            val type = PlaylistType.PUBLIC
            playlistItems(PlaylistActions(activity, id, name, type, item.thumbnail))
        }
        else -> videoItems(VideoActions(activity, item.toStreamItem()), onWatchedChanged)
    }
}

internal fun BrowsePage.channelItems(actions: ChannelActions): List<SheetItem> {
    val state = actions.state()
    return channelOptions(state).map { option ->
        option.toSheetItem(state) { scope.launch { actions.run(option) } }
    }
}

internal suspend fun BrowsePage.playlistItems(
    actions: PlaylistActions,
    type: PlaylistType = PlaylistType.PUBLIC,
    onDone: () -> Unit = {},
): List<SheetItem> {
    // only public playlists can be followed
    val isFollowed = if (type == PlaylistType.PUBLIC) actions.isFollowed() else null
    return actions.options(isFollowed).map { option ->
        option.toSheetItem {
            scope.launch {
                actions.run(option)
                onDone()
            }
        }
    }
}

internal suspend fun BrowsePage.videoItems(
    actions: VideoActions,
    onWatchedChanged: () -> Unit,
): List<SheetItem> =
    actions.options().map { option ->
        option.toSheetItem {
            scope.launch { if (actions.run(option) != null) onWatchedChanged() }
        }
    }

internal fun BrowsePage.showMusicRemovalChanged(removesMusic: Boolean) {
    val message =
        if (removesMusic) R.string.music_removal_channel_on else R.string.music_removal_channel_off
    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
}
