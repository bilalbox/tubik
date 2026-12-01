package com.github.libretube.util

import android.net.Uri
import com.github.libretube.extensions.isChannelHandle
import com.github.libretube.util.TextUtils.toTimeInSeconds

/** Where a link in a description or comment leads to. */
sealed interface VideoLink {
    data class Seek(val seconds: Long) : VideoLink

    /** The current video without a time. */
    data object Nowhere : VideoLink

    /** Played here, where the Allowlist applies, and not by another app. */
    data class Play(val videoId: String, val seconds: Long = 0) : VideoLink

    data class Channel(val channelId: String) : VideoLink

    /** The Allowlist is applied to the channel this name turns out to belong to. */
    data class NamedChannel(val name: String) : VideoLink

    data class Playlist(val playlistId: String) : VideoLink

    data class Outside(val uri: Uri) : VideoLink

    /** It would lead out of the app while the Allowlist is on. */
    data object Blocked : VideoLink

    companion object {
        private val Hosts =
            setOf(
                "youtube.com",
                "www.youtube.com",
                "m.youtube.com",
                "music.youtube.com",
                "youtube-nocookie.com",
                "www.youtube-nocookie.com",
                "piped.video",
            )
        private const val ShortHost = "youtu.be"
        private val VideoPaths = setOf("shorts", "live", "embed", "v")
        private val VideoId = Regex("[A-Za-z0-9_-]{11}")
        private val ChannelId = Regex("UC[A-Za-z0-9_-]{22}")
        private val PlaylistId = Regex("[A-Za-z0-9_-]+")

        /** @param currentVideoId the video that is played, or null outside of the player */
        fun of(uri: Uri, currentVideoId: String?, isAllowlistOn: Boolean): VideoLink {
            val link = if (isAllowlistOn) inApp(uri) ?: Blocked else openedByDefault(uri)
            if (link !is Play || link.videoId != currentVideoId) return link
            return if (uri.getQueryParameter("t") == null) Nowhere else Seek(link.seconds)
        }

        private fun openedByDefault(uri: Uri): VideoLink {
            val videoId = TextUtils.getVideoIdFromUri(uri)
            return if (videoId.isNullOrEmpty()) namedChannel(uri) ?: Outside(uri)
            else Play(videoId, seconds(uri))
        }

        /**
         * Only what is known to be a video, channel or playlist: YouTube also has links that lead
         * anywhere else.
         */
        private fun inApp(uri: Uri): VideoLink? {
            val path = uri.pathSegments.orEmpty()
            val host = uri.host?.lowercase()
            val isWeb = uri.scheme?.lowercase() in setOf("http", "https")
            return when {
                !isWeb -> null
                host == ShortHost -> play(path.singleOrNull(), uri)
                host !in Hosts -> null
                path == listOf("watch") -> play(uri.getQueryParameter("v"), uri)
                path == listOf("playlist") -> playlist(uri.getQueryParameter("list"))
                path.firstOrNull() == "channel" -> channel(path.getOrNull(1))
                path.firstOrNull()?.isChannelHandle() == true -> namedChannel(uri)
                path.size == 2 && path.first() in VideoPaths -> play(path.last(), uri)
                else -> null
            }
        }

        private fun play(id: String?, uri: Uri) =
            id?.takeIf(VideoId::matches)?.let { Play(it, seconds(uri)) }

        /** Other sites have handles, too. */
        private fun namedChannel(uri: Uri): NamedChannel? {
            val isYouTube =
                uri.scheme?.lowercase() in setOf("http", "https") && uri.host?.lowercase() in Hosts
            val name = uri.pathSegments.orEmpty().firstOrNull()
            return name?.takeIf { isYouTube && it.isChannelHandle() }?.let(::NamedChannel)
        }

        private fun channel(id: String?) = id?.takeIf(ChannelId::matches)?.let(::Channel)

        private fun playlist(id: String?) = id?.takeIf(PlaylistId::matches)?.let(::Playlist)

        private fun seconds(uri: Uri) = uri.getQueryParameter("t")?.toTimeInSeconds() ?: 0
    }
}
