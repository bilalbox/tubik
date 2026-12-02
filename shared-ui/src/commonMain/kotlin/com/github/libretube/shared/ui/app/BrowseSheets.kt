package com.github.libretube.shared.ui.app

import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.browse.channelOptions
import com.github.libretube.shared.ui.browse.toSheetItem
import kotlinx.coroutines.launch

/** Opens a video, channel or playlist. */
internal fun BrowsePage.openItem(item: ContentItem, timestampSeconds: Long = 0) {
    when (item.type) {
        StreamItem.TYPE_CHANNEL -> env.browse.openChannel(item.url)
        StreamItem.TYPE_PLAYLIST -> env.browse.openPlaylist(item.url, PlaylistType.PUBLIC)
        else ->
            env.platform.play(
                PlayRequest(
                    item.url.toID(),
                    ownerChannelId = item.uploaderUrl,
                    timestampSeconds = timestampSeconds,
                ),
            )
    }
}

/** Plays [item], with the channel's own settings. */
internal fun BrowsePage.play(item: StreamItem, audioOnly: Boolean = false) {
    val id = item.url?.toID() ?: return
    env.platform.play(PlayRequest(id, ownerChannelId = item.uploaderUrl, audioOnly = audioOnly))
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
            channelItems(ChannelRef(id, item.name, item.thumbnail), isSubscribed)
        StreamItem.TYPE_PLAYLIST -> {
            val ref = PlaylistRef(id, item.name.orEmpty(), PlaylistType.PUBLIC, item.thumbnail)
            playlistItems(ref)
        }
        else -> videoItems(env.platform.actions.video(item.toStreamItem()), onWatchedChanged)
    }
}

internal fun BrowsePage.channelItems(channel: ChannelRef, isSubscribed: Boolean): List<SheetItem> {
    val actions = env.platform.actions.channel(channel, isSubscribed) { showAddToGroup(channel.id) }
    val state = actions.state()
    return channelOptions(state).map { option ->
        option.toSheetItem(state) { scope.launch { actions.run(option) } }
    }
}

internal suspend fun BrowsePage.playlistItems(
    playlist: PlaylistRef,
    onDone: () -> Unit = {},
): List<SheetItem> {
    val actions = env.platform.actions.playlist(playlist)
    // only public playlists can be followed
    val isFollowed = if (playlist.type == PlaylistType.PUBLIC) actions.isFollowed() else null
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
    actions: VideoActionsPort,
    onWatchedChanged: () -> Unit,
): List<SheetItem> =
    actions.options().map { option ->
        option.toSheetItem {
            scope.launch { if (actions.run(option) != null) onWatchedChanged() }
        }
    }

internal fun BrowsePage.showMusicRemovalChanged(removesMusic: Boolean) =
    env.platform.outside.notify(
        if (removesMusic) Notice.MUSIC_REMOVAL_ON else Notice.MUSIC_REMOVAL_OFF,
    )
