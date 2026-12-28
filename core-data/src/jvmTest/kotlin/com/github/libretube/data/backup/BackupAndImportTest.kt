package com.github.libretube.data.backup

import androidx.room.useWriterConnection
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.createInMemoryJvmAppDatabase
import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SeriesOrder
import com.github.libretube.db.obj.SeriesVideo
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.enums.ImportFormat
import com.github.libretube.obj.BackupFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class BackupAndImportTest {
    @Test
    fun `BackupSerializer round-trips database tables and typed preferences`() = runBlocking {
        val srcDb = createInMemoryJvmAppDatabase()
        val dstDb = createInMemoryJvmAppDatabase()
        try {
            srcDb.watchHistoryDao().insert(WatchHistoryItem(videoId = "v1", title = "Video 1"))
            srcDb.watchPositionDao().insert(WatchPosition(videoId = "v1", position = 12_000L))
            srcDb.searchHistoryDao().insert(SearchHistoryItem(query = "quran"))
            srcDb.localSubscriptionDao().insert(LocalSubscription(channelId = "UC1", name = "Ch1"))
            srcDb.seriesDao().insert(Series(playlistId = "PL1", playlistName = "Series 1"))
            srcDb.seriesVideoDao().insertAll(listOf(SeriesVideo(seriesId = "PL1", videoId = "v1")))
            srcDb
                .subscriptionGroupsDao()
                .insertAll(listOf(SubscriptionGroup(name = "Edu", index = 0)))
            val plId = srcDb.localPlaylistsDao().createPlaylist(LocalPlaylist(name = "Fav")).toInt()
            srcDb
                .localPlaylistsDao()
                .addPlaylistVideo(LocalPlaylistItem(playlistId = plId, videoId = "v1"))

            val srcSettings =
                InMemorySettingsStore(
                    mapOf(
                        PreferenceKeys.ALLOWLIST_ENABLED to true,
                        PreferenceKeys.START_FRAGMENT to 2,
                        PreferenceKeys.SELECTED_FEED_FILTERS to setOf("VIDEOS", "SHORTS"),
                        PreferenceKeys.PLAYBACK_SPEED to "1.5",
                    ),
                )
            val dstSettings = InMemorySettingsStore()

            val json = BackupSerializer.encode(BackupSerializer.createBackup(srcDb, srcSettings))
            BackupSerializer.restoreBackup(dstDb, dstSettings, BackupSerializer.decode(json))

            assertEquals(1, dstDb.watchHistoryDao().getAll().size)
            assertEquals(12_000L, dstDb.watchPositionDao().findById("v1")?.position)
            assertEquals(listOf("quran"), dstDb.searchHistoryDao().getAll().map { it.query })
            assertEquals(listOf("UC1"), dstDb.localSubscriptionDao().getAll().map { it.channelId })
            assertEquals(listOf("PL1"), dstDb.seriesDao().getAll().map { it.playlistId })
            assertEquals(listOf("v1"), dstDb.seriesVideoDao().getAll().map { it.videoId })
            assertEquals(listOf("Edu"), dstDb.subscriptionGroupsDao().getAll().map { it.name })
            assertEquals(1, dstDb.localPlaylistsDao().getAll().single().videos.size)

            assertTrue(dstSettings.getBoolean(PreferenceKeys.ALLOWLIST_ENABLED, false))
            assertEquals(2, dstSettings.getInt(PreferenceKeys.START_FRAGMENT, -1))
            assertEquals(
                setOf("VIDEOS", "SHORTS"),
                dstSettings.getStringSet(PreferenceKeys.SELECTED_FEED_FILTERS, emptySet()),
            )
            assertEquals("1.5", dstSettings.getString(PreferenceKeys.PLAYBACK_SPEED, ""))
        } finally {
            srcDb.close()
            dstDb.close()
        }
    }

    @Test
    fun `a restore that fails midway changes neither the database nor the settings`() =
        runBlocking {
            val db = createInMemoryJvmAppDatabase()
            try {
                // Watch history is restored before the Series videos, which can't be written.
                db.useWriterConnection {
                    it.usePrepared(
                        "CREATE TRIGGER full_table BEFORE INSERT ON seriesVideo " +
                            "BEGIN SELECT RAISE(ABORT, 'database is full'); END",
                    ) { statement ->
                        statement.step()
                    }
                }
                val settings = InMemorySettingsStore(mapOf(PreferenceKeys.PLAYBACK_SPEED to "1.5"))
                val backup =
                    BackupFile(
                        watchHistory = listOf(WatchHistoryItem(videoId = "v1", title = "Video 1")),
                        seriesVideos = listOf(SeriesVideo(seriesId = "PL1", videoId = "v1")),
                        preferences = emptyList(),
                    )

                val result = runCatching { BackupSerializer.restoreBackup(db, settings, backup) }

                assertTrue(result.isFailure)
                assertTrue(db.watchHistoryDao().getAll().isEmpty())
                assertEquals("1.5", settings.getString(PreferenceKeys.PLAYBACK_SPEED, ""))
            } finally {
                db.close()
            }
        }

    @Test
    fun `legacy v1_3_2 BackupFile JSON with customInstances and bookmark-only Series decodes`() {
        val legacy =
            """{"format":"Piped","version":1,"customInstances":[{"name":"Old","apiUrl":"https://a.test","frontendUrl":"https://b.test"}],"playlistBookmarks":[{"playlistId":"PL2","playlistName":"Old","videos":3}]}"""
        val decoded = BackupSerializer.decode(legacy)
        assertEquals("Piped", decoded.format)
        val series = decoded.playlistBookmarks.orEmpty().single()
        assertEquals("PL2", series.playlistId)
        assertFalse(series.hasBaseline)
        assertEquals(SeriesOrder.PLAYLIST, series.order)
        assertTrue(decoded.seriesVideos.orEmpty().isEmpty())
    }

    @Test
    fun `ImportParser round-trips subscriptions, playlists, and watch history`() {
        val subs =
            listOf(
                Subscription(
                    url = "/channel/UC1234567890123456789012",
                    name = "Ch",
                    verified = false,
                ),
            )
        for (format in listOf(ImportFormat.NEWPIPE, ImportFormat.FREETUBE)) {
            val encoded = ImportParser.formatSubscriptions(subs, format)
            assertEquals(
                listOf("UC1234567890123456789012"),
                ImportParser.parseSubscriptions(encoded, format),
            )
        }

        val playlists =
            listOf(
                Playlist(
                    name = "MyList",
                    relatedStreams = listOf(StreamItem(url = "/watch?v=dQw4w9WgXcQ")),
                ),
            )
        for (format in listOf(ImportFormat.PIPED, ImportFormat.FREETUBE, ImportFormat.URLSORIDS)) {
            val encoded = ImportParser.formatPlaylists(playlists, format)
            val parsed =
                ImportParser.parsePlaylists(
                    content = encoded,
                    format = format,
                    fallbackName = "Fallback",
                    extractVideoIdFromUrl = { url -> url.substringAfter("v=", "").take(11) },
                )
            assertEquals(listOf("dQw4w9WgXcQ"), parsed.single().videos)
        }

        val ytHistory =
            """[{"title":"Watched Sample","titleUrl":"https://www.youtube.com/watch?v=dQw4w9WgXcQ","subtitles":[{"name":"Author","url":"https://www.youtube.com/channel/UC1234567890123456789012"}],"activityControls":["YouTube watch history"]}]"""
        val historyItems = ImportParser.parseWatchHistory(ytHistory, ImportFormat.YOUTUBEJSON)
        assertEquals("dQw4w9WgXcQ", historyItems.single().videoId)
        assertEquals("Sample", historyItems.single().title)
    }

    private fun importedUploaderUrl(channelUrl: String) =
        ImportParser.parseWatchHistory(
                """[{"title":"Watched Sample","titleUrl":"https://youtu.be/dQw4w9WgXcQ",""" +
                    """"subtitles":[{"name":"Author","url":"$channelUrl"}],""" +
                    """"activityControls":["YouTube watch history"]}]""",
                ImportFormat.YOUTUBEJSON,
            )
            .single()
            .uploaderUrl

    @Test
    fun `watch history import accepts channel URLs of any length`() {
        val id = "UC1234567890123456789012"
        assertEquals(id, importedUploaderUrl("https://www.youtube.com/channel/$id"))
        assertEquals("c/1", importedUploaderUrl("https://youtube.com/c/1"))
        assertEquals(null, importedUploaderUrl(""))
    }

    @Test
    fun `a truncated YouTube CSV playlist imports nothing instead of crashing`() {
        val header = "Playlist Id,Channel Id,Time Created,Title,Description,Visibility"
        for (content in
            listOf(
                "",
                header,
                """
                $header
                PL1,UC1,now,Mine,Text,Private

                Video Id
                """
                    .trimIndent(),
            )) {
            val playlists =
                ImportParser.parsePlaylists(content, ImportFormat.YOUTUBECSV, "Fallback") { it }
            assertTrue(playlists.all { it.videos.isEmpty() })
        }
    }
}
