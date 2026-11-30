package com.github.libretube.shared.ui.browse

import com.github.libretube.enums.PlaylistType

/** What can be done with a playlist or Series. */
enum class PlaylistOption {
    PLAY_ON_BACKGROUND,
    DOWNLOAD,
    ADD_TO_QUEUE,
    SHARE,
    CLONE,
    FOLLOW,
    UNFOLLOW,
    EXPORT,
    RENAME,
    CHANGE_DESCRIPTION,
    DELETE,
}

/** What can be done with a video. */
enum class VideoOption {
    PLAY_ON_BACKGROUND,
    PLAY_NEXT,
    ADD_TO_QUEUE,
    MARK_UNWATCHED,
    MARK_WATCHED,
    ADD_TO_PLAYLIST,
    DOWNLOAD,
    SHARE,
}

/**
 * @param isFollowed whether the playlist is a followed Series; null while unknown or when it can't
 *   be followed (the Allowlist hides Follow for owners that aren't Allowed Channels)
 */
fun playlistOptions(
    type: PlaylistType,
    isFollowed: Boolean?,
    hasQueue: Boolean,
): List<PlaylistOption> = buildList {
    add(PlaylistOption.PLAY_ON_BACKGROUND)
    add(PlaylistOption.DOWNLOAD)
    if (hasQueue) add(PlaylistOption.ADD_TO_QUEUE)

    if (type == PlaylistType.PUBLIC) {
        add(PlaylistOption.SHARE)
        add(PlaylistOption.CLONE)
        // only public playlists can be followed as a Series
        when (isFollowed) {
            true -> add(PlaylistOption.UNFOLLOW)
            false -> add(PlaylistOption.FOLLOW)
            null -> Unit
        }
    } else {
        add(PlaylistOption.EXPORT)
        add(PlaylistOption.RENAME)
        add(PlaylistOption.CHANGE_DESCRIPTION)
        add(PlaylistOption.DELETE)
    }
}

/**
 * @property isCurrent whether the video is the one that is playing
 * @property hasOnlineQueue whether videos can be added to the playing queue
 * @property tracksWatching whether watch positions or the watch history are enabled
 * @property hasPosition whether a watch position is stored, however short
 */
data class VideoOptionsState(
    val isLive: Boolean,
    val isCurrent: Boolean,
    val hasOnlineQueue: Boolean,
    val tracksWatching: Boolean,
    val hasPosition: Boolean,
    val isWatched: Boolean,
)

fun videoOptions(state: VideoOptionsState): List<VideoOption> = buildList {
    // these options are only available for other videos than the currently playing one
    if (!state.isCurrent) {
        add(VideoOption.PLAY_ON_BACKGROUND)
        if (state.hasOnlineQueue) {
            add(VideoOption.PLAY_NEXT)
            add(VideoOption.ADD_TO_QUEUE)
        }
        if (state.tracksWatching) {
            if (state.hasPosition) add(VideoOption.MARK_UNWATCHED)
            if (!state.isWatched) add(VideoOption.MARK_WATCHED)
        }
    }
    add(VideoOption.ADD_TO_PLAYLIST)
    if (!state.isLive) add(VideoOption.DOWNLOAD)
    add(VideoOption.SHARE)
}
