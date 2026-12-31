package com.github.libretube.shared.ui.navigation

import com.github.libretube.enums.PlaylistType
import org.junit.Assert.assertEquals
import org.junit.Test

class RoutingTest {
    private val everything =
        LaunchExtras(
            maximizesPlayer = true,
            channelId = "UC1",
            channelName = "@name",
            playlistId = "PL1",
            videoIds = listOf("a"),
            videoId = "b",
            seconds = 5,
            query = "c",
            opensUpdate = true,
            opensDownloads = true,
            shortcut = "library",
        )

    @Test
    fun `a launch does the first thing it asks for`() {
        var extras = everything
        fun next(expected: LaunchRequest?, without: LaunchExtras.() -> LaunchExtras) {
            assertEquals(expected, LaunchRequest.of(extras))
            extras = extras.without()
        }
        next(LaunchRequest.ShowVideoPlayer) { copy(isAudioOnly = true, isOffline = true) }
        next(LaunchRequest.ShowAudioPlayer(isOffline = true)) { copy(maximizesPlayer = false) }
        next(LaunchRequest.Open(Destination.Channel("UC1"))) { copy(channelId = null) }
        next(LaunchRequest.Open(Destination.NamedChannel("@name"))) { copy(channelName = null) }
        val playlist = Destination.Playlist("PL1", PlaylistType.PUBLIC)
        next(LaunchRequest.Open(playlist)) { copy(playlistId = null) }
        next(LaunchRequest.SaveVideos(listOf("a"))) { copy(videoIds = null) }
        next(LaunchRequest.Play("b", 5)) { copy(videoId = null) }
        next(LaunchRequest.Search("c")) { copy(query = null) }
        next(LaunchRequest.ShowUpdate) { copy(opensUpdate = false) }
        next(LaunchRequest.Open(Destination.Downloads)) { copy(opensDownloads = false) }
        next(LaunchRequest.Select(TubikTab.LIBRARY)) { copy(shortcut = "subscriptions") }
        next(LaunchRequest.Select(TubikTab.SUBSCRIPTIONS)) { copy(shortcut = "trending") }
        next(null) { this }
    }

    @Test
    fun `back closes what is on top first`() {
        var layers =
            OpenLayers(
                isFullscreen = true,
                isPlayerMaximized = true,
                isTyping = true,
                hasOpenDownloadedPlaylist = true,
                canGoBack = true,
            )
        val actions =
            List(BackAction.entries.size) {
                layers.backAction.also { action ->
                    layers =
                        when (action) {
                            BackAction.LEAVE_FULLSCREEN -> layers.copy(isFullscreen = false)
                            BackAction.MINIMIZE_PLAYER -> layers.copy(isPlayerMaximized = false)
                            BackAction.END_TYPING -> layers.copy(isTyping = false)
                            BackAction.CLOSE_DOWNLOADED_PLAYLIST ->
                                layers.copy(hasOpenDownloadedPlaylist = false)
                            else -> layers.copy(canGoBack = false)
                        }
                }
            }
        assertEquals(BackAction.entries, actions)
    }
}
