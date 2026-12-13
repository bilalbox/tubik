package com.github.libretube.downloads

import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.SegmentData
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.dao.DownloadDao
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadChapter
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.db.obj.DownloadPlaylistWithDownload
import com.github.libretube.db.obj.DownloadPlaylistWithDownloadWithItems
import com.github.libretube.db.obj.DownloadSponsorBlockSegment
import com.github.libretube.db.obj.DownloadWithItems
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadMetadataStoreTest {
    private fun sampleStreams(thumbnailUrl: String = "https://img.test/v1.jpg") =
        Streams(
            title = "Lecture 1",
            description = "Intro",
            uploader = "Prof",
            uploaderUrl = "/channel/UC1",
            uploaderVerified = true,
            category = "Education",
            duration = 300,
            views = 1000,
            likes = 50,
            dislikes = 2,
            thumbnailUrl = thumbnailUrl,
            chapters =
                listOf(
                    ChapterSegment(title = "Opening", image = "https://img.test/c1.jpg", start = 0),
                    ChapterSegment(title = "Main", image = "https://img.test/c2.jpg", start = 60),
                ),
        )

    @Test
    fun `persists download chapters segments and thumbnail`() = runTest {
        val dao = RecordingDownloadDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val downloadedThumbnails = mutableListOf<Pair<String, String>>()

        DownloadMetadataStore.persistVideoMetadata(
            dao = dao,
            videoId = "vid1",
            streams = sampleStreams(),
            thumbnailPath = "/dl/thumb/vid1",
            backgroundScope = this,
            sponsorBlockCategories = listOf("sponsor"),
            io = dispatcher,
            callbacks =
                DownloadMetadataCallbacks(
                    downloadThumbnail = { url, target -> downloadedThumbnails += url to target },
                    fetchSegments = { id, cats ->
                        assertEquals("vid1", id)
                        assertEquals(listOf("sponsor"), cats)
                        SegmentData(
                            segments =
                                listOf(
                                    Segment(
                                        uuid = "u1",
                                        actionType = "skip",
                                        category = "sponsor",
                                        locked = 0,
                                        segment = listOf(10f, 20f),
                                        videoDuration = 300.0,
                                        votes = 5,
                                    ),
                                ),
                        )
                    },
                ),
        )
        advanceUntilIdle()

        assertEquals(1, dao.downloads.size)
        assertEquals("vid1", dao.downloads.single().videoId)
        assertEquals("Lecture 1", dao.downloads.single().title)
        assertEquals("/dl/thumb/vid1", dao.downloads.single().thumbnailPath)
        assertEquals(listOf("Opening", "Main"), dao.chapters.map { it.name })
        assertEquals(1, dao.segments.size)
        assertEquals("u1", dao.segments.single().uuid)
        assertEquals(listOf("https://img.test/v1.jpg" to "/dl/thumb/vid1"), downloadedThumbnails)
    }

    @Test
    fun `reports errors from sponsorblock and thumbnail and skips blank thumbnail`() = runTest {
        val dao = RecordingDownloadDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sbErrors = mutableListOf<Throwable>()
        val thumbErrors = mutableListOf<Throwable>()

        DownloadMetadataStore.persistVideoMetadata(
            dao = dao,
            videoId = "vid2",
            streams = sampleStreams(),
            thumbnailPath = "/dl/thumb/vid2",
            backgroundScope = this,
            sponsorBlockCategories = listOf("sponsor"),
            io = dispatcher,
            callbacks =
                DownloadMetadataCallbacks(
                    downloadThumbnail = { _, _ -> error("thumb failed") },
                    fetchSegments = { _, _ -> error("sb failed") },
                    onSponsorBlockError = { sbErrors += it },
                    onThumbnailError = { thumbErrors += it },
                ),
        )
        advanceUntilIdle()

        assertEquals(listOf("sb failed"), sbErrors.map { it.message })
        assertEquals(listOf("thumb failed"), thumbErrors.map { it.message })

        var blankThumbCalled = false
        DownloadMetadataStore.persistVideoMetadata(
            dao = dao,
            videoId = "vid3",
            streams = sampleStreams(thumbnailUrl = ""),
            thumbnailPath = "/dl/thumb/vid3",
            backgroundScope = this,
            sponsorBlockCategories = emptyList(),
            io = dispatcher,
            callbacks =
                DownloadMetadataCallbacks(
                    downloadThumbnail = { _, _ -> blankThumbCalled = true },
                    fetchSegments = { _, _ -> SegmentData() },
                ),
        )
        advanceUntilIdle()

        assertTrue(!blankThumbCalled)
    }

    @Suppress("TooManyFunctions")
    private class RecordingDownloadDao : DownloadDao {
        val downloads = mutableListOf<Download>()
        val chapters = mutableListOf<DownloadChapter>()
        val segments = mutableListOf<DownloadSponsorBlockSegment>()

        override suspend fun insertDownload(download: Download) {
            downloads += download
        }

        override suspend fun insertDownloadChapter(downloadChapter: DownloadChapter) {
            chapters += downloadChapter
        }

        override suspend fun insertSponsorBlockSegments(
            segments: List<DownloadSponsorBlockSegment>,
        ) {
            this.segments += segments
        }

        override suspend fun getAll(): List<DownloadWithItems> = emptyList()

        override suspend fun getDownloadById(videoId: String): DownloadWithItems? = null

        override suspend fun findById(videoId: String): DownloadWithItems? = null

        override suspend fun exists(videoId: String): Boolean = false

        override suspend fun getDownloadedVideoIds(videoIds: List<String>): List<String> =
            emptyList()

        override suspend fun findDownloadItemById(id: Int): DownloadItem? = null

        override suspend fun deleteDownloadItemById(id: Int) = Unit

        override suspend fun insertDownloadItem(downloadItem: DownloadItem): Long = 0L

        override suspend fun updateDownloadItem(downloadItem: DownloadItem) = Unit

        override suspend fun deleteDownload(download: Download) = Unit

        override suspend fun getDownloadPlaylists(): List<DownloadPlaylistWithDownload> =
            emptyList()

        override suspend fun getDownloadPlaylistById(
            playlistId: String,
        ): DownloadPlaylistWithDownload = error("unused")

        override suspend fun getDownloadPlaylistByIdIncludingItems(
            playlistId: String,
        ): DownloadPlaylistWithDownloadWithItems = error("unused")

        override suspend fun insertPlaylist(downloadPlaylist: DownloadPlaylist) = Unit

        override suspend fun insertPlaylistVideoConnection(
            crossRef: DownloadPlaylistVideosCrossRef,
        ) = Unit

        override suspend fun deletePlaylist(playlist: DownloadPlaylist) = Unit

        override suspend fun deletePlaylistCrossRef(playlistId: String) = Unit

        override suspend fun getVideoIdsFromPlaylist(
            playlistId: String,
        ): List<DownloadPlaylistVideosCrossRef> = emptyList()
    }
}
