package com.github.libretube.desktop

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.app.PlaylistRef
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPlaylistDownloadEnqueueTest {
    @Test
    fun `public playlist inserts cross-refs and skips already downloaded`() = runTest {
        val root = Files.createTempDirectory("tubik-playlist-dl")
        try {
            val playlists = mutableListOf<DownloadPlaylist>()
            val crossRefs = mutableListOf<DownloadPlaylistVideosCrossRef>()
            val enqueued = mutableListOf<String>()
            val notices = mutableListOf<String>()
            val enqueue =
                DesktopPlaylistDownloadEnqueue(
                    scope = this,
                    downloadRoot = { root },
                    enqueueVideo = { id ->
                        enqueued += id
                        if (id == "skip-me") DesktopEnqueueResult.AlreadyDownloaded
                        else DesktopEnqueueResult.Started
                    },
                    onNotice = notices::add,
                    io = UnconfinedTestDispatcher(testScheduler),
                    insertPlaylist = { playlists += it },
                    insertCrossRef = { crossRefs += it },
                    fetchPlaylist = { _, _ ->
                        Playlist(
                            name = "Kids mix",
                            relatedStreams =
                                listOf(
                                    StreamItem(url = "/watch?v=new-1"),
                                    StreamItem(url = "/watch?v=skip-me"),
                                    StreamItem(url = "/watch?v=new-2"),
                                ),
                            nextpage = "page-2",
                        )
                    },
                    fetchNextPage = { _, _ ->
                        Playlist(
                            relatedStreams = listOf(StreamItem(url = "/watch?v=new-3")),
                            nextpage = null,
                        )
                    },
                )

            val (started, skipped) =
                enqueue.enqueueNow(
                    PlaylistRef(
                        id = "PLtest123456789012345678901234567890",
                        name = "Kids mix",
                        type = PlaylistType.PUBLIC,
                        thumbnailUrl = null,
                    ),
                )

            assertEquals(3, started)
            assertEquals(1, skipped)
            assertEquals(listOf("new-1", "skip-me", "new-2", "new-3"), enqueued)
            assertEquals(1, playlists.size)
            assertEquals(4, crossRefs.size)
            assertTrue(notices.any { it.contains("started 3") && it.contains("skipped 1") })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `private playlist does not insert DownloadPlaylist row`() = runTest {
        val root = Files.createTempDirectory("tubik-playlist-private")
        try {
            val playlists = mutableListOf<DownloadPlaylist>()
            val crossRefs = mutableListOf<DownloadPlaylistVideosCrossRef>()
            val enqueue =
                DesktopPlaylistDownloadEnqueue(
                    scope = this,
                    downloadRoot = { root },
                    enqueueVideo = { DesktopEnqueueResult.Started },
                    onNotice = {},
                    io = UnconfinedTestDispatcher(testScheduler),
                    insertPlaylist = { playlists += it },
                    insertCrossRef = { crossRefs += it },
                    fetchPlaylist = { _, _ ->
                        Playlist(
                            name = "Local",
                            relatedStreams = listOf(StreamItem(url = "/watch?v=a")),
                        )
                    },
                    fetchNextPage = { _, _ -> error("private playlists have no next page") },
                )

            enqueue.enqueueNow(
                PlaylistRef(
                    id = "local-1",
                    name = "Local",
                    type = PlaylistType.PRIVATE,
                    thumbnailUrl = null,
                ),
            )

            assertTrue(playlists.isEmpty())
            assertEquals(1, crossRefs.size)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
