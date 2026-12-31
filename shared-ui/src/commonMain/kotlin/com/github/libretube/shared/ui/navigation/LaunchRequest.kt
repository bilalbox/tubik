package com.github.libretube.shared.ui.navigation

import com.github.libretube.enums.PlaylistType

/** What a notification, a shortcut, another app or an entered link asks for. */
data class LaunchExtras(
    val maximizesPlayer: Boolean = false,
    val isAudioOnly: Boolean = false,
    val isOffline: Boolean = false,
    val channelId: String? = null,
    val channelName: String? = null,
    val playlistId: String? = null,
    val videoIds: List<String>? = null,
    val videoId: String? = null,
    val seconds: Long = 0,
    val query: String? = null,
    val opensDownloads: Boolean = false,
    val shortcut: String? = null,
    val opensUpdate: Boolean = false,
)

/** Videos and channels are only asked for here: what they lead to obeys the Allowlist. */
sealed interface LaunchRequest {
    data object ShowVideoPlayer : LaunchRequest

    data class ShowAudioPlayer(val isOffline: Boolean) : LaunchRequest

    data class Open(val destination: Destination) : LaunchRequest

    data class Select(val tab: TubikTab) : LaunchRequest

    /** Offers the update that a notification was about, once the Settings are open. */
    data object ShowUpdate : LaunchRequest

    data class SaveVideos(val videoIds: List<String>) : LaunchRequest

    data class Play(val videoId: String, val seconds: Long) : LaunchRequest

    data class Search(val query: String) : LaunchRequest

    companion object {
        /** @return null if the app was just started */
        fun of(extras: LaunchExtras): LaunchRequest? =
            extras.player() ?: extras.media() ?: extras.screen()

        private fun LaunchExtras.player(): LaunchRequest? =
            when {
                !maximizesPlayer -> null
                isAudioOnly -> ShowAudioPlayer(isOffline)
                else -> ShowVideoPlayer
            }

        private fun LaunchExtras.media(): LaunchRequest? =
            when {
                channelId != null -> Open(Destination.Channel(channelId))
                channelName != null -> Open(Destination.NamedChannel(channelName))
                // another app never knows the user's own playlists
                playlistId != null -> Open(Destination.Playlist(playlistId, PlaylistType.PUBLIC))
                videoIds != null -> SaveVideos(videoIds)
                videoId != null -> Play(videoId, seconds)
                else -> null
            }

        private fun LaunchExtras.screen(): LaunchRequest? =
            when {
                query != null -> Search(query)
                opensUpdate -> ShowUpdate
                opensDownloads -> Open(Destination.Downloads)
                shortcut == "subscriptions" -> Select(TubikTab.SUBSCRIPTIONS)
                shortcut == "library" -> Select(TubikTab.LIBRARY)
                else -> null
            }
    }
}
