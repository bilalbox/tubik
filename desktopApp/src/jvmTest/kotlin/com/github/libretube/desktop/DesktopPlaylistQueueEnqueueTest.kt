package com.github.libretube.desktop

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.app.PlaylistRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopPlaylistQueueEnqueueTest {
    @Test
    fun `public playlist appends first page and next pages`() = runTest {
        val queued = mutableListOf<String>()
        val enqueue =
            DesktopPlaylistQueueEnqueue(
                fetchPlaylist = { _, _ ->
                    Playlist(
                        name = "Kids mix",
                        relatedStreams = listOf(stream("a"), stream("b")),
                        nextpage = "page-2",
                    )
                },
                fetchNextPage = { _, token ->
                    when (token) {
                        "page-2" ->
                            Playlist(
                                relatedStreams = listOf(stream("c")),
                                nextpage = "page-3",
                            )
                        else ->
                            Playlist(
                                relatedStreams = listOf(stream("d")),
                                nextpage = null,
                            )
                    }
                },
                addStreams = { streams -> queued += streams.map { it.url.orEmpty() } },
            )

        val first =
            enqueue.enqueueNow(
                PlaylistRef(
                    id = "PLtest123456789012345678901234567890",
                    name = "Kids mix",
                    type = PlaylistType.PUBLIC,
                    thumbnailUrl = null,
                ),
            )

        assertEquals("a", first?.url)
        assertEquals(listOf("a", "b", "c", "d"), queued)
    }

    @Test
    fun `private playlist does not fetch next pages`() = runTest {
        val queued = mutableListOf<String>()
        var nextCalls = 0
        val enqueue =
            DesktopPlaylistQueueEnqueue(
                fetchPlaylist = { _, _ ->
                    Playlist(
                        name = "Local",
                        relatedStreams = listOf(stream("only")),
                        nextpage = "should-not-load",
                    )
                },
                fetchNextPage = { _, _ ->
                    nextCalls++
                    error("private playlists must not page")
                },
                addStreams = { streams -> queued += streams.map { it.url.orEmpty() } },
            )

        val first =
            enqueue.enqueueNow(
                PlaylistRef(
                    id = "local-1",
                    name = "Local",
                    type = PlaylistType.PRIVATE,
                    thumbnailUrl = null,
                ),
            )

        assertEquals("only", first?.url)
        assertEquals(listOf("only"), queued)
        assertEquals(0, nextCalls)
    }

    @Test
    fun `empty playlist returns null first stream`() = runTest {
        val enqueue =
            DesktopPlaylistQueueEnqueue(
                fetchPlaylist = { _, _ -> Playlist(name = "Empty", relatedStreams = emptyList()) },
                fetchNextPage = { _, _ -> error("no pages") },
                addStreams = {},
            )

        assertNull(
            enqueue.enqueueNow(
                PlaylistRef(
                    id = "empty",
                    name = "Empty",
                    type = PlaylistType.PUBLIC,
                    thumbnailUrl = null,
                ),
            ),
        )
    }

    private fun stream(id: String) = StreamItem(url = id, title = "Video $id")
}
