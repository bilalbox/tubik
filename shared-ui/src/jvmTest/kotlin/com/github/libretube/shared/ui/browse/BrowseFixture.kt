package com.github.libretube.shared.ui.browse

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.AppDatabase
import com.github.libretube.db.createInMemoryJvmAppDatabase
import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SeriesVideo
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.repo.LocalUserDataRepository
import com.github.libretube.repo.SeriesPlaylistSource
import com.github.libretube.repo.SeriesRefreshPreferences
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.WatchStateStore
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import kotlinx.coroutines.runBlocking

const val AllowedChannel = "UC_ALLOWED"
const val BlockedChannel = "UC_BLOCKED"

/**
 * The real repositories and Access Control on a real database, so an Allowlist leak anywhere below
 * the screens fails a test.
 */
class BrowseFixture : AutoCloseable {
    val database: AppDatabase = createInMemoryJvmAppDatabase()
    val allowedChannels = mutableSetOf(AllowedChannel)
    val storage = InMemoryAccessControlStorage()
    val accessControl = AccessControl(storage, { allowedChannels.toSet() })
    private val previousDatabase = DomainRuntime.databaseProvider

    init {
        DomainRuntime.databaseProvider = { database }
    }

    val userData = LocalUserDataRepository(accessControl, databaseProvider = { database })
    val series =
        SeriesRepository(
            playlistSource =
                object : SeriesPlaylistSource {
                    override suspend fun getPlaylist(playlistId: String): Playlist =
                        error("offline")

                    override suspend fun getPlaylistNextPage(
                        playlistId: String,
                        nextPage: String,
                    ): Playlist = error("offline")
                },
            accessControl = accessControl,
            preferences =
                object : SeriesRefreshPreferences {
                    override var lastSeriesRefreshMillis = 0L
                },
        )

    /** Like the app's store, but on this fixture's repository. */
    val watchState =
        object : WatchStateStore {
            override suspend fun position(videoId: String) =
                DomainRuntime.databaseProvider().watchPositionDao().findById(videoId)?.position

            override suspend fun inHistory(videoId: String) =
                DomainRuntime.databaseProvider().watchHistoryDao().findById(videoId) != null

            override suspend fun markWatched(item: StreamItem) =
                DomainRuntime.databaseProvider()
                    .watchPositionDao()
                    .insert(WatchPosition(item.url.orEmpty(), Long.MAX_VALUE))

            override suspend fun restorePosition(videoId: String, positionMillis: Long?) {
                val dao = DomainRuntime.databaseProvider().watchPositionDao()
                if (positionMillis == null) dao.deleteByVideoId(videoId)
                else dao.insert(WatchPosition(videoId, positionMillis))
            }

            override suspend fun removeFromHistory(videoId: String) =
                DomainRuntime.databaseProvider().watchHistoryDao().deleteByVideoId(videoId)
        }

    fun addSeries(id: String, channel: String, vararg videoIds: String) = runBlocking {
        database
            .seriesDao()
            .insert(Series(id, "Series $id", uploader = channel, uploaderUrl = "/channel/$channel"))
        series.store.addVideos(
            videoIds.map {
                SeriesVideo(id, it, uploaderUrl = "/channel/$channel", duration = 100, foundAt = 5)
            },
        )
    }

    fun addPlaylist(name: String, vararg channels: String) = runBlocking {
        val id = database.localPlaylistsDao().createPlaylist(LocalPlaylist(name = name)).toInt()
        channels.forEachIndexed { index, channel ->
            database
                .localPlaylistsDao()
                .addPlaylistVideo(
                    LocalPlaylistItem(
                        playlistId = id,
                        videoId = "$name$index",
                        uploaderUrl = "/channel/$channel",
                    ),
                )
        }
    }

    fun addHistory(videoId: String, channel: String) = runBlocking {
        database
            .watchHistoryDao()
            .insert(
                WatchHistoryItem(
                    videoId = videoId,
                    title = videoId,
                    uploaderUrl = "/channel/$channel",
                    duration = 100,
                ),
            )
    }

    /** Every further query fails. */
    fun breakDatabase() {
        DomainRuntime.databaseProvider = { error("broken") }
    }

    override fun close() {
        DomainRuntime.databaseProvider = previousDatabase
        database.close()
    }
}
