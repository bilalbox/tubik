package com.github.libretube.shared.ui.app

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.browse.ChannelOption
import com.github.libretube.shared.ui.browse.ChannelOptionsState
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.shared.ui.browse.VideoOption
import com.github.libretube.shared.ui.feed.VideoLabelKind
import com.github.libretube.shared.ui.video.VideoFormat

/**
 * What the shared screens ask of the platform they run on: playing, the options of videos, channels
 * and playlists, and the few things only the platform can do.
 */
interface TubikPlatform {
    val settings: SettingsStore
    val format: VideoFormat
    val actions: ItemActions
    val text: PlatformText
    val outside: Outside

    /** Whether Downloads is one of the tabs, so that the Library needn't link to it. */
    val showsDownloadsTab: Boolean

    fun play(request: PlayRequest)

    /** What SponsorBlock says the whole video is, such as an ad; null if nothing. */
    suspend fun videoLabel(videoId: String): VideoLabelKind?
}

/** What the options of videos, channels and playlists do. */
interface ItemActions {
    fun video(item: StreamItem, playlistId: String? = null): VideoActionsPort

    fun channel(
        channel: ChannelRef,
        isSubscribed: Boolean,
        onAddToGroup: () -> Unit,
    ): ChannelActionsPort

    fun playlist(playlist: PlaylistRef): PlaylistActionsPort

    fun createPlaylist()
}

/** Text the platform reads or writes in its own way. */
interface PlatformText {
    /** Views, how long ago, and the uploader if it is given; -1 views if they are unknown. */
    fun viewsAndAge(views: Long, uploaded: Long, uploader: String? = null): String

    fun plainText(html: String): String

    /** The ID of the video that [text] links to, if it is such a link. */
    fun videoIdFromLink(text: String): String?

    /** Where a video starts if [text] is a link with a time in it. */
    fun startSecondsOfLink(text: String): Long
}

/** What leaves the app's screens: the clipboard, other apps, and short messages. */
interface Outside {
    fun copy(text: String)

    fun openLink(url: String)

    fun showImage(url: String)

    fun notify(notice: Notice)

    /** For messages that come from elsewhere, such as a failed request. */
    fun notify(message: String)
}

/**
 * @param videoId of the first video; a queue that is to be played has to be set before
 * @param playlistId goes on after the queue, or is what it is filled from
 * @param channelId the same, if there is no playlist
 * @param preferOffline when true, the host must play on-disk download files and must not silently
 *   fall back to network resolve if those files are missing or incomplete
 */
data class PlayRequest(
    val videoId: String,
    val ownerChannelId: String? = null,
    val timestampSeconds: Long = 0,
    val playlistId: String? = null,
    val channelId: String? = null,
    val keepQueue: Boolean = false,
    val audioOnly: Boolean = false,
    val preferOffline: Boolean = false,
)

enum class Notice {
    MUSIC_REMOVAL_ON,
    MUSIC_REMOVAL_OFF,
    SERVER_ERROR,
}

data class ChannelRef(val id: String, val name: String?, val avatarUrl: String?)

data class PlaylistRef(
    val id: String,
    val name: String,
    val type: PlaylistType,
    val thumbnailUrl: String?,
    val description: String = "",
)

/** A dialog about a playlist was closed; [playlistId] is null if none was named. */
data class PlaylistEdit(
    val playlistId: String?,
    val isDeleted: Boolean,
    val name: String?,
    val description: String?,
)

interface VideoActionsPort {
    suspend fun options(): List<VideoOption>

    /** @return whether the video is watched now, or null if [option] doesn't change that */
    suspend fun run(option: VideoOption): Boolean?
}

interface ChannelActionsPort {
    fun state(): ChannelOptionsState

    suspend fun run(option: ChannelOption)
}

interface PlaylistActionsPort {
    /** Whether the playlist is followed, or null if it can't be. */
    suspend fun isFollowed(): Boolean?

    fun options(isFollowed: Boolean?): List<PlaylistOption>

    suspend fun run(option: PlaylistOption)
}
