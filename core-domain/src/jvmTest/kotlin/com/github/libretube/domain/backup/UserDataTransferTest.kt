package com.github.libretube.domain.backup

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.enums.ImportFormat
import com.github.libretube.enums.PlaylistType
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.repo.UserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDataTransferTest {
    @Test
    fun `exportPlaylists reads through UserDataRepository so Allowlist filtering applies`() =
        runTest {
            val repo = FakeUserDataRepository()
            repo.playlists += Playlists(id = "local-1", name = "Favorites")
            // Only the Allowed Channel video is returned by UserDataRepository.getPlaylist.
            repo.playlistVideos["local-1"] =
                Playlist(
                    name = "Favorites",
                    relatedStreams =
                        listOf(
                            StreamItem(
                                url = "allowedVid",
                                title = "Allowed Video",
                                uploaderUrl = "/channel/UC_ALLOWED",
                            ),
                        ),
                )
            val transfer =
                UserDataTransfer(
                    settings = InMemorySettingsStore(),
                    database = { error("playlist export must not bypass UserDataRepository") },
                    userData = { repo },
                )

            val exported = transfer.exportPlaylists(ImportFormat.PIPED)

            assertTrue(exported.contains("allowedVid"))
            assertFalse(exported.contains("blockedVid"))
            assertEquals(listOf("local-1"), repo.fetchedPlaylistIds)
        }

    @Test
    fun `importPlaylists routes through UserDataRepository importPlaylists`() = runTest {
        val repo = FakeUserDataRepository()
        val transfer =
            UserDataTransfer(
                settings = InMemorySettingsStore(),
                database = { error("playlist import must not write bare rows directly to DAO") },
                userData = { repo },
            )
        val csv = "Video Id,Time Added\nabc12345678,2026-01-01T00:00:00Z\n"

        val outcome =
            transfer.importPlaylists(
                content = csv,
                format = ImportFormat.YOUTUBECSV,
                fallbackName = "Kids Stories",
                extractVideoId = { it },
            )

        assertEquals(TransferOutcome.Imported(1), outcome)
        assertEquals(1, repo.importedPlaylists.size)
        assertEquals("Kids Stories", repo.importedPlaylists.first().name)
        assertEquals(listOf("abc12345678"), repo.importedPlaylists.first().videos)
    }

    @Test
    fun `importSubscriptions handles empty imported and unsupported outcomes`() = runTest {
        val imported = mutableListOf<String>()
        val transfer =
            UserDataTransfer(
                settings = InMemorySettingsStore(),
                database = { error("unused") },
                writeSubscriptions = { imported += it },
            )

        val ok =
            transfer.importSubscriptions(
                content =
                    """{"subscriptions":[{"service_id":0,""" +
                        """"url":"https://www.youtube.com/channel/UC123","name":"Chan"}]}""",
                format = ImportFormat.NEWPIPE,
            )
        assertEquals(TransferOutcome.Imported(1), ok)
        assertEquals(listOf("UC123"), imported)

        val bad = transfer.importSubscriptions("not-json", ImportFormat.NEWPIPE)
        assertTrue(bad is TransferOutcome.UnsupportedFormat)

        val empty = transfer.importSubscriptions("""{"subscriptions":[]}""", ImportFormat.NEWPIPE)
        assertEquals(TransferOutcome.Empty, empty)
    }

    @Test
    fun `exportSubscriptions formats from readSubscriptions`() = runTest {
        val transfer =
            UserDataTransfer(
                settings = InMemorySettingsStore(),
                database = { error("unused") },
                readSubscriptions = {
                    listOf(
                        Subscription(
                            url = "/channel/UC_ONE",
                            name = "One",
                            verified = true,
                        ),
                    )
                },
            )

        val text = transfer.exportSubscriptions(ImportFormat.NEWPIPE)

        assertTrue(text.contains("UC_ONE"))
    }

    @Test
    fun `importWatchHistory inserts parsed rows and reports count`() = runTest {
        val inserted = mutableListOf<WatchHistoryItem>()
        val transfer =
            UserDataTransfer(
                settings = InMemorySettingsStore(),
                database = { error("unused") },
                writeWatchHistory = { inserted += it },
            )
        val json =
            """[{"title":"Watched Vid","titleUrl":"https://www.youtube.com/watch?v=vid12345678","time":"2026-01-01T00:00:00Z","subtitles":[{"name":"Chan","url":"https://www.youtube.com/channel/UC1"}],"activityControls":["YouTube watch history"]}]"""

        val outcome = transfer.importWatchHistory(json, ImportFormat.YOUTUBEJSON)

        assertEquals(TransferOutcome.Imported(1), outcome)
        assertEquals(listOf("vid12345678"), inserted.map { it.videoId })
    }

    @Test
    fun `filename and YouTube CSV playlist name helpers work identically`() {
        assertEquals(
            "tubik-backup.json",
            UserDataTransfer.defaultExportFileName("tubik-backup", null, false, "20260402-090503"),
        )
        assertEquals(
            "tubik-playlists-20260402-090503.db",
            UserDataTransfer.defaultExportFileName(
                "tubik-playlists",
                ImportFormat.FREETUBE,
                true,
                "20260402-090503",
            ),
        )
        assertEquals(
            "Kids Stories",
            UserDataTransfer.extractYouTubeCsvPlaylistName("Kids Stories-videos.csv"),
        )
        assertEquals(
            PlaylistType.PUBLIC,
            UserDataTransfer.playlistTypeFor("PL" + "a".repeat(32)),
        )
        assertEquals(PlaylistType.PRIVATE, UserDataTransfer.playlistTypeFor("local-1"))
    }
}

private class FakeUserDataRepository : UserDataRepository {
    val playlists = mutableListOf<Playlists>()
    val playlistVideos = mutableMapOf<String, Playlist>()
    val fetchedPlaylistIds = mutableListOf<String>()
    val importedPlaylists = mutableListOf<PipedImportPlaylist>()

    override suspend fun getPlaylists(): List<Playlists> = playlists

    override suspend fun getPlaylist(playlistId: String): Playlist {
        fetchedPlaylistIds += playlistId
        return playlistVideos.getValue(playlistId)
    }

    override suspend fun importPlaylists(playlists: List<PipedImportPlaylist>) {
        importedPlaylists += playlists
    }

    override suspend fun subscribe(
        channelId: String,
        name: String,
        uploaderAvatar: String?,
        verified: Boolean,
    ) = error("unused")

    override suspend fun unsubscribe(channelId: String) = error("unused")

    override suspend fun isSubscribed(channelId: String): Boolean? = error("unused")

    override suspend fun getSubscriptions(): List<Subscription> = error("unused")

    override suspend fun getSubscriptionChannelIds(): List<String> = error("unused")

    override suspend fun addToPlaylist(playlistId: String, vararg videos: StreamItem): Boolean =
        error("unused")

    override suspend fun renamePlaylist(playlistId: String, newName: String): Boolean =
        error("unused")

    override suspend fun changePlaylistDescription(
        playlistId: String,
        newDescription: String,
    ): Boolean = error("unused")

    override suspend fun removeFromPlaylist(
        playlistId: String,
        videoId: String,
        index: Int,
    ): Boolean = error("unused")

    override suspend fun createPlaylist(playlistName: String): String? = error("unused")

    override suspend fun deletePlaylist(playlistId: String): Boolean = error("unused")

    override suspend fun createSubscriptionGroup(name: String): String = error("unused")

    override suspend fun renameSubscriptionGroup(subscriptionGroupId: String, newName: String) =
        error("unused")

    override suspend fun deleteSubscriptionGroup(subscriptionGroupId: String) = error("unused")

    override suspend fun getSubscriptionGroup(subscriptionGroupId: String): SubscriptionGroup =
        error("unused")

    override suspend fun getSubscriptionGroups(): List<SubscriptionGroup> = error("unused")

    override suspend fun addToSubscriptionGroup(subscriptionGroupId: String, channelId: String) =
        error("unused")

    override suspend fun removeFromSubscriptionGroup(
        subscriptionGroupId: String,
        channelId: String,
    ) = error("unused")

    override suspend fun addToWatchHistory(watchHistoryEntry: WatchHistoryEntry) = error("unused")

    override suspend fun updateWatchHistoryEntry(metadata: WatchHistoryEntryMetadata) =
        error("unused")

    override suspend fun removeFromWatchHistory(videoId: String) = error("unused")

    override suspend fun getWatchHistory(
        pageSize: Int,
        cursor: Any?,
        watchedState: WatchHistoryStatus,
    ): Pair<List<WatchHistoryEntry>, Any?> = error("unused")

    override suspend fun getFromWatchHistory(videoId: String): WatchHistoryEntry? = error("unused")

    override suspend fun clearWatchHistory() = error("unused")

    override suspend fun getSeriesList(): List<Series> = error("unused")
}
