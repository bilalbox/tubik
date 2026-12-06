package com.github.libretube.db

import com.github.libretube.constants.WatchedRule
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SeriesVideo
import com.github.libretube.db.obj.SubscriptionsFeedItem
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.enums.FileType
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class AppDatabaseDaoJvmTest {
    private lateinit var db: AppDatabase

    @BeforeTest
    fun setUp() {
        db = createInMemoryJvmAppDatabase()
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun `watched and unwatched history SQL matches WatchedRule`() = runBlocking {
        val twoHours = 2 * 60 * 60L
        val tenMinutes = 10 * 60L
        val cases =
            mapOf(
                "long_6min_left" to (twoHours - 6 * 60 to twoHours),
                "long_7min_left" to (twoHours - 7 * 60 to twoHours),
                "short_45s_left" to (tenMinutes - 45 to tenMinutes),
                "short_2min_left" to (tenMinutes - 2 * 60 to tenMinutes),
                "early_short" to (20L to 70L),
                "zero_duration" to (100L to 0L),
            )
        cases.forEach { (id, value) ->
            val (position, duration) = value
            db.watchHistoryDao().insert(WatchHistoryItem(videoId = id, duration = duration))
            db.watchPositionDao().insert(WatchPosition(videoId = id, position = position * 1000))
        }
        db.watchHistoryDao().insert(WatchHistoryItem(videoId = "no_position", duration = 300))

        suspend fun page(watched: Boolean?): Set<String> =
            db.watchHistoryDao()
                .getPage(
                    limit = 100,
                    cursor = Long.MAX_VALUE,
                    watched = watched,
                    absoluteWatchedThresholdSeconds = WatchedRule.ABSOLUTE_WATCHED_THRESHOLD,
                    relativeWatchedThreshold = WatchedRule.RELATIVE_WATCHED_THRESHOLD,
                    relativeRemainingWatchedThreshold =
                        WatchedRule.RELATIVE_REMAINING_WATCHED_THRESHOLD,
                )
                .map { it.item.videoId }
                .toSet()

        val expectedWatched =
            cases
                .filter { (_, value) ->
                    WatchedRule.isVideoWatched(value.first * 1000, value.second)
                }
                .keys
        assertEquals(setOf("long_6min_left", "short_45s_left"), expectedWatched)
        assertEquals(expectedWatched, page(watched = true))
        assertEquals(cases.keys - expectedWatched + "no_position", page(watched = false))
        assertEquals(cases.keys + "no_position", page(watched = null))
    }

    @Test
    fun `local playlists CRUD and relations work on JVM SQLite`() = runBlocking {
        val playlistId =
            db.localPlaylistsDao().createPlaylist(LocalPlaylist(name = "Study")).toInt()
        db.localPlaylistsDao()
            .addPlaylistVideo(LocalPlaylistItem(playlistId = playlistId, videoId = "vid1"))
        db.localPlaylistsDao()
            .addPlaylistVideo(LocalPlaylistItem(playlistId = playlistId, videoId = "vid2"))

        val loaded = db.localPlaylistsDao().getAll().single()
        assertEquals("Study", loaded.playlist.name)
        assertEquals(listOf("vid1", "vid2"), loaded.videos.map { it.videoId })

        db.localPlaylistsDao().deletePlaylistById(playlistId.toString())
        assertTrue(db.localPlaylistsDao().getAll().isEmpty())
    }

    @Test
    fun `Series videos survive feed pruning and cascade delete on unfollow`() = runBlocking {
        db.seriesDao().insert(Series(playlistId = "PL1", uploaderUrl = "UC_UNSUBSCRIBED"))
        db.seriesVideoDao()
            .insertAll(
                listOf(
                    SeriesVideo(
                        seriesId = "PL1",
                        videoId = "old",
                        uploaderUrl = "UC_UNSUBSCRIBED",
                        uploaded = 1_000L,
                    ),
                ),
            )
        db.feedDao()
            .insertAll(
                listOf(
                    SubscriptionsFeedItem(
                        videoId = "old",
                        uploaderUrl = "UC_UNSUBSCRIBED",
                        uploaderVerified = false,
                        uploaded = 1_000L,
                    ),
                ),
            )

        db.feedDao().cleanUpOlderThan(olderThan = 2_000_000L)
        db.feedDao().deleteAllExcept(listOf("UC_SUBSCRIBED"))

        assertTrue(db.feedDao().getAll().isEmpty())
        assertEquals(listOf("old"), db.seriesVideoDao().getAll().map { it.videoId })

        db.seriesVideoDao()
            .insertAll(listOf(SeriesVideo(seriesId = "PL1", videoId = "old", foundAt = 9)))
        assertEquals(0L, db.seriesVideoDao().getAll().single().foundAt)

        db.seriesDao().deleteById("PL1")
        assertTrue(db.seriesVideoDao().getAll().isEmpty())
        assertTrue(db.seriesDao().getAll().isEmpty())
    }

    @Test
    fun `DownloadWithItems toStreams maps offline subtitle items`() {
        val entry =
            DownloadWithItems(
                download = Download(videoId = "vid1", title = "Offline Video"),
                downloadItems =
                    listOf(
                        DownloadItem(
                            type = FileType.VIDEO,
                            videoId = "vid1",
                            fileName = "vid1.mp4",
                            path = "/tmp/vid1.mp4",
                        ),
                        DownloadItem(
                            type = FileType.SUBTITLE,
                            videoId = "vid1",
                            fileName = "vid1_en",
                            path = "/tmp/subtitles/vid1_en",
                            format = "application/ttml+xml",
                            language = "en",
                        ),
                    ),
            )
        val streams = entry.toStreams()
        assertEquals(1, streams.subtitles.size)
        val subtitle = streams.subtitles.single()
        assertEquals("/tmp/subtitles/vid1_en", subtitle.url)
        assertEquals("application/ttml+xml", subtitle.mimeType)
        assertEquals("en", subtitle.code)
        assertEquals(false, subtitle.autoGenerated)
    }
}
