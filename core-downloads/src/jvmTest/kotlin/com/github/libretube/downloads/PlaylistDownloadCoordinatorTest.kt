package com.github.libretube.downloads

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.enums.PlaylistType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class PlaylistDownloadCoordinatorTest {
    private fun stream(id: String) = StreamItem(url = "/watch?v=$id", title = "Video $id")

    @Test
    fun `private playlist skips metadata and pagination`() = runTest {
        val playlists = mutableListOf<DownloadPlaylist>()
        val crossRefs = mutableListOf<DownloadPlaylistVideosCrossRef>()
        var nextPageCalls = 0
        val processed = mutableListOf<Int>()

        val coordinator =
            PlaylistDownloadCoordinator(
                PlaylistDownloadHooks(
                    fetchPlaylist = { _, _ ->
                        Playlist(
                            name = "Local",
                            videos = 2,
                            nextpage = "ignored-token",
                            relatedStreams = listOf(stream("v1"), stream("v2")),
                        )
                    },
                    fetchNextPage = { _, _ ->
                        nextPageCalls++
                        error("should not paginate private playlist")
                    },
                    insertPlaylist = { playlists += it },
                    insertCrossRef = { crossRefs += it },
                    prepareThumbnailPath = { "/tmp/$it" },
                    downloadThumbnail = { _, _ -> error("no thumbnail for private playlist") },
                    enqueueVideo = { id ->
                        if (id == "v1") PlaylistVideoEnqueueStatus.STARTED
                        else PlaylistVideoEnqueueStatus.ALREADY_DOWNLOADED
                    },
                    onVideoProcessed = { processed += it },
                ),
            )

        val summary = coordinator.enqueue("local-1", PlaylistType.PRIVATE)

        assertEquals(PlaylistEnqueueSummary(started = 1, skipped = 1), summary)
        assertTrue(playlists.isEmpty())
        assertEquals(0, nextPageCalls)
        assertEquals(listOf("v1", "v2"), crossRefs.map { it.videoId })
        assertEquals(listOf(1, 2), processed)
    }

    @Test
    fun `public playlist persists metadata downloads thumbnail and paginates`() = runTest {
        val playlists = mutableListOf<DownloadPlaylist>()
        val crossRefs = mutableListOf<DownloadPlaylistVideosCrossRef>()
        val downloadedThumbnails = mutableListOf<Pair<String, String>>()
        var loadedTotal = -1

        val coordinator =
            PlaylistDownloadCoordinator(
                PlaylistDownloadHooks(
                    fetchPlaylist = { _, _ ->
                        Playlist(
                            name = "Lectures",
                            description = "Full course",
                            thumbnailUrl = "https://img.test/pl.jpg",
                            videos = 3,
                            nextpage = "page-2",
                            relatedStreams = listOf(stream("v1")),
                        )
                    },
                    fetchNextPage = { _, token ->
                        assertEquals("page-2", token)
                        Playlist(
                            nextpage = null,
                            relatedStreams = listOf(stream("v2"), stream("v3")),
                        )
                    },
                    insertPlaylist = { playlists += it },
                    insertCrossRef = { crossRefs += it },
                    prepareThumbnailPath = { "/dl/thumb/$it" },
                    downloadThumbnail = { url, path -> downloadedThumbnails += url to path },
                    enqueueVideo = { id ->
                        when (id) {
                            "v2" -> PlaylistVideoEnqueueStatus.ALREADY_DOWNLOADED
                            "v3" -> PlaylistVideoEnqueueStatus.FAILED
                            else -> PlaylistVideoEnqueueStatus.STARTED
                        }
                    },
                    onPlaylistLoaded = { loadedTotal = it },
                ),
            )

        val summary = coordinator.enqueue("PL1", PlaylistType.PUBLIC)

        assertEquals(PlaylistEnqueueSummary(started = 1, skipped = 1), summary)
        assertEquals(3, loadedTotal)
        assertEquals(1, playlists.size)
        assertEquals("Lectures", playlists.single().title)
        assertEquals("/dl/thumb/PL1", playlists.single().thumbnailPath)
        assertEquals(listOf("https://img.test/pl.jpg" to "/dl/thumb/PL1"), downloadedThumbnails)
        assertEquals(listOf("v1", "v2", "v3"), crossRefs.map { it.videoId })
    }

    @Test
    fun `public pagination retries a failed page once and continues on success`() = runTest {
        val crossRefs = mutableListOf<DownloadPlaylistVideosCrossRef>()
        var attempts = 0
        var pageFailures = 0

        val coordinator =
            PlaylistDownloadCoordinator(
                PlaylistDownloadHooks(
                    fetchPlaylist = { _, _ ->
                        Playlist(
                            name = "Retry Test",
                            nextpage = "p2",
                            relatedStreams = listOf(stream("v1")),
                        )
                    },
                    fetchNextPage = { _, _ ->
                        attempts++
                        if (attempts == 1) throw IllegalStateException("transient")
                        Playlist(nextpage = null, relatedStreams = listOf(stream("v2")))
                    },
                    insertPlaylist = {},
                    insertCrossRef = { crossRefs += it },
                    prepareThumbnailPath = { "/tmp/$it" },
                    downloadThumbnail = { _, _ -> },
                    enqueueVideo = { PlaylistVideoEnqueueStatus.STARTED },
                    onPageFailure = { pageFailures++ },
                ),
            )

        val summary = coordinator.enqueue("PL_RETRY", PlaylistType.PUBLIC)

        assertEquals(2, attempts)
        assertEquals(0, pageFailures)
        assertEquals(PlaylistEnqueueSummary(started = 2, skipped = 0), summary)
        assertEquals(listOf("v1", "v2"), crossRefs.map { it.videoId })
    }

    @Test
    fun `public pagination reports error notice on second consecutive page failure`() = runTest {
        val crossRefs = mutableListOf<DownloadPlaylistVideosCrossRef>()
        var attempts = 0
        var pageFailures = 0

        val coordinator =
            PlaylistDownloadCoordinator(
                PlaylistDownloadHooks(
                    fetchPlaylist = { _, _ ->
                        Playlist(
                            name = "Fail Test",
                            nextpage = "p2",
                            relatedStreams = listOf(stream("v1")),
                        )
                    },
                    fetchNextPage = { _, _ ->
                        attempts++
                        throw IllegalStateException("permanent")
                    },
                    insertPlaylist = {},
                    insertCrossRef = { crossRefs += it },
                    prepareThumbnailPath = { "/tmp/$it" },
                    downloadThumbnail = { _, _ -> },
                    enqueueVideo = { PlaylistVideoEnqueueStatus.STARTED },
                    onPageFailure = { pageFailures++ },
                ),
            )

        val summary = coordinator.enqueue("PL_FAIL", PlaylistType.PUBLIC)

        assertEquals(2, attempts)
        assertEquals(1, pageFailures)
        assertEquals(PlaylistEnqueueSummary(started = 1, skipped = 0), summary)
        assertEquals(listOf("v1"), crossRefs.map { it.videoId })
    }
}
