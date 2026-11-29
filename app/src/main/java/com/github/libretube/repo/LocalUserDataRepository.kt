package com.github.libretube.repo

import androidx.room.withTransaction
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.api.obj.toLocalPlaylistItem
import com.github.libretube.api.obj.toWatchHistoryItem
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.db.dao.WatchHistoryRow
import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.db.obj.LocalPlaylistWithVideos
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.util.AccessControl

/**
 * Read seam for local playlists, watch history, and bookmarks used by [LocalUserDataRepository].
 */
interface LocalUserDataSource {
    suspend fun getLocalPlaylists(): List<LocalPlaylistWithVideos>

    suspend fun getLocalPlaylist(playlistId: String): LocalPlaylistWithVideos? =
        getLocalPlaylists().firstOrNull { it.playlist.id.toString() == playlistId }

    suspend fun removePlaylistVideo(playlistVideo: LocalPlaylistItem) {
        error("removePlaylistVideo not implemented")
    }

    suspend fun updatePlaylist(playlist: LocalPlaylist) {
        error("updatePlaylist not implemented")
    }

    suspend fun getWatchHistoryPage(
        limit: Int,
        cursor: Long,
        watched: Boolean?,
        absoluteWatchedThresholdSeconds: Float,
        relativeWatchedThreshold: Float,
        relativeRemainingWatchedThreshold: Float,
    ): List<WatchHistoryRow>

    suspend fun getSeriesList(): List<Series>

    suspend fun getWatchPosition(videoId: String): Long?

    suspend fun getWatchPositions(videoIds: List<String>): List<WatchPosition>
}

internal object RoomLocalUserDataSource : LocalUserDataSource {
    override suspend fun getLocalPlaylists(): List<LocalPlaylistWithVideos> =
        Database.localPlaylistsDao().getAll()

    override suspend fun getLocalPlaylist(playlistId: String): LocalPlaylistWithVideos? =
        playlistId.toIntOrNull()?.let { Database.localPlaylistsDao().getById(it) }

    override suspend fun removePlaylistVideo(playlistVideo: LocalPlaylistItem) {
        Database.localPlaylistsDao().removePlaylistVideo(playlistVideo)
    }

    override suspend fun updatePlaylist(playlist: LocalPlaylist) {
        Database.localPlaylistsDao().updatePlaylist(playlist)
    }

    override suspend fun getWatchHistoryPage(
        limit: Int,
        cursor: Long,
        watched: Boolean?,
        absoluteWatchedThresholdSeconds: Float,
        relativeWatchedThreshold: Float,
        relativeRemainingWatchedThreshold: Float,
    ): List<WatchHistoryRow> =
        Database.watchHistoryDao()
            .getPage(
                limit = limit,
                cursor = cursor,
                watched = watched,
                absoluteWatchedThresholdSeconds = absoluteWatchedThresholdSeconds,
                relativeWatchedThreshold = relativeWatchedThreshold,
                relativeRemainingWatchedThreshold = relativeRemainingWatchedThreshold,
            )

    override suspend fun getSeriesList(): List<Series> = Database.seriesDao().getAll()

    override suspend fun getWatchPosition(videoId: String): Long? =
        Database.watchPositionDao().findById(videoId)?.position

    override suspend fun getWatchPositions(videoIds: List<String>): List<WatchPosition> =
        Database.watchPositionDao().findByIds(videoIds)
}

class LocalUserDataRepository(
    private val accessControl: AccessControl = AccessControl.instance,
    private val localDataSource: LocalUserDataSource = RoomLocalUserDataSource,
) : UserDataRepository {
    private val WATCH_HISTORY_PAGE_SIZE = 30

    override suspend fun getPlaylist(playlistId: String): Playlist {
        val relation =
            localDataSource.getLocalPlaylist(playlistId)
                ?: throw NoSuchElementException("Local playlist $playlistId not found")
        val filteredVideos = accessControl.snapshot().filterLocalPlaylistItems(relation.videos)

        return Playlist(
            name = relation.playlist.name,
            description = relation.playlist.description,
            thumbnailUrl = relation.playlist.thumbnailUrl,
            videos = filteredVideos.size,
            relatedStreams = filteredVideos.map { it.toStreamItem() },
        )
    }

    override suspend fun getPlaylists(): List<Playlists> {
        val snapshot = accessControl.snapshot()
        return localDataSource.getLocalPlaylists().map {
            val filteredVideos = snapshot.filterLocalPlaylistItems(it.videos)
            Playlists(
                id = it.playlist.id.toString(),
                name = it.playlist.name,
                shortDescription = it.playlist.description,
                thumbnail = it.playlist.thumbnailUrl,
                videos = filteredVideos.size.toLong(),
            )
        }
    }

    override suspend fun addToPlaylist(playlistId: String, vararg videos: StreamItem): Boolean {
        val localPlaylist = localDataSource.getLocalPlaylist(playlistId) ?: return false

        Database.withTransaction {
            val dao = Database.localPlaylistsDao()
            for (video in videos) {
                val localPlaylistItem = video.toLocalPlaylistItem(playlistId)

                val existingVideo = dao.getPlaylistVideo(playlistId, localPlaylistItem.videoId)
                if (existingVideo != null) {
                    // update existing video metadata
                    localPlaylistItem.id = existingVideo.id
                    dao.updatePlaylistVideo(localPlaylistItem)
                    continue
                }

                // add the new video to the database
                dao.addPlaylistVideo(localPlaylistItem)

                val playlist = localPlaylist.playlist
                if (playlist.thumbnailUrl.isEmpty()) {
                    // set the new playlist thumbnail URL
                    localPlaylistItem.thumbnailUrl?.let {
                        playlist.thumbnailUrl = it
                        dao.updatePlaylist(playlist)
                    }
                }
            }
        }

        return true
    }

    override suspend fun renamePlaylist(playlistId: String, newName: String): Boolean {
        val playlist = localDataSource.getLocalPlaylist(playlistId)?.playlist ?: return false
        playlist.name = newName
        localDataSource.updatePlaylist(playlist)

        return true
    }

    override suspend fun changePlaylistDescription(
        playlistId: String,
        newDescription: String,
    ): Boolean {
        val playlist = localDataSource.getLocalPlaylist(playlistId)?.playlist ?: return false
        playlist.description = newDescription
        localDataSource.updatePlaylist(playlist)

        return true
    }

    override suspend fun removeFromPlaylist(
        playlistId: String,
        videoId: String,
        index: Int,
    ): Boolean {
        val transaction = localDataSource.getLocalPlaylist(playlistId)
        val target = transaction?.let {
            it.videos.firstOrNull { video -> video.videoId == videoId }
                ?: it.videos.getOrNull(index)
        }
        if (transaction == null || target == null) return false
        localDataSource.removePlaylistVideo(target)
        val remaining =
            transaction.videos.filter {
                it !== target && (target.id == 0 || it.id != target.id)
            }
        if (
            transaction.playlist.thumbnailUrl == target.thumbnailUrl ||
                transaction.playlist.thumbnailUrl.isEmpty()
        ) {
            transaction.playlist.thumbnailUrl = remaining.firstOrNull()?.thumbnailUrl.orEmpty()
            localDataSource.updatePlaylist(transaction.playlist)
        }

        return true
    }

    override suspend fun createPlaylist(playlistName: String): String {
        val playlist = LocalPlaylist(name = playlistName, thumbnailUrl = "")
        return Database.localPlaylistsDao().createPlaylist(playlist).toString()
    }

    override suspend fun deletePlaylist(playlistId: String): Boolean {
        Database.localPlaylistsDao().deletePlaylistById(playlistId)
        Database.localPlaylistsDao().deletePlaylistItemsByPlaylistId(playlistId)

        return true
    }

    override suspend fun subscribe(
        channelId: String,
        name: String,
        uploaderAvatar: String?,
        verified: Boolean,
    ) {
        val localSubscription =
            LocalSubscription(
                channelId = channelId,
                name = name,
                avatar = uploaderAvatar,
                verified = verified,
            )

        Database.localSubscriptionDao().insert(localSubscription)
    }

    override suspend fun unsubscribe(channelId: String) {
        Database.localSubscriptionDao().deleteById(channelId)
    }

    override suspend fun isSubscribed(channelId: String): Boolean {
        return Database.localSubscriptionDao().includes(channelId)
    }

    override suspend fun getSubscriptions(): List<Subscription> {
        // load all channels that have not been fetched yet
        val unfinished = Database.localSubscriptionDao().getChannelsWithoutMetaInfo()
        runCatching {
            importSubscriptions(unfinished.map { it.channelId })
        }

        return Database.localSubscriptionDao().getAll().map {
            Subscription(
                url = it.channelId,
                name = it.name.orEmpty(),
                avatar = it.avatar,
                verified = it.verified,
            )
        }
    }

    override suspend fun getSubscriptionChannelIds(): List<String> {
        return Database.localSubscriptionDao().getAll().map { it.channelId }
    }

    override suspend fun submitSubscriptionChannelInfosChanged(subscriptions: List<Subscription>) {
        Database.localSubscriptionDao()
            .updateAll(
                subscriptions.map {
                    LocalSubscription(
                        it.url,
                        it.name,
                        it.avatar,
                        it.verified,
                    )
                },
            )
    }

    override suspend fun createSubscriptionGroup(name: String): String {
        Database.subscriptionGroupsDao().createGroup(SubscriptionGroup(name = name))

        // name is the ID in our database modeling
        return name
    }

    override suspend fun renameSubscriptionGroup(
        subscriptionGroupId: String,
        newName: String,
    ) {
        val updatedGroup =
            Database.subscriptionGroupsDao().getByName(subscriptionGroupId)!!.copy(name = newName)

        // delete the old version of the group first before updating it, as the name is the
        // primary key
        Database.subscriptionGroupsDao().deleteGroup(subscriptionGroupId)
        Database.subscriptionGroupsDao().createGroup(updatedGroup)
    }

    override suspend fun deleteSubscriptionGroup(subscriptionGroupId: String) {
        Database.subscriptionGroupsDao().deleteGroup(subscriptionGroupId)
    }

    override suspend fun getSubscriptionGroup(subscriptionGroupId: String): SubscriptionGroup {
        return Database.subscriptionGroupsDao().getByName(subscriptionGroupId)!!
    }

    override suspend fun getSubscriptionGroups(): List<SubscriptionGroup> {
        return Database.subscriptionGroupsDao().getAll().sortedBy { it.index }
    }

    override suspend fun addToSubscriptionGroup(
        subscriptionGroupId: String,
        channelId: String,
    ) {
        val group = Database.subscriptionGroupsDao().getByName(subscriptionGroupId)!!
        group.channels = group.channels.plus(channelId).distinct()
        Database.subscriptionGroupsDao().updateGroup(group)
    }

    override suspend fun removeFromSubscriptionGroup(
        subscriptionGroupId: String,
        channelId: String,
    ) {
        val group = Database.subscriptionGroupsDao().getByName(subscriptionGroupId)!!
        group.channels = group.channels.filter { it != channelId }
        Database.subscriptionGroupsDao().updateGroup(group)
    }

    override suspend fun addToWatchHistory(watchHistoryEntry: WatchHistoryEntry) {
        val watchHistoryItem =
            watchHistoryEntry.video.toWatchHistoryItem(watchHistoryEntry.metadata.videoId)
        Database.watchHistoryDao().insert(watchHistoryItem)

        // create watch position
        updateWatchHistoryEntry(watchHistoryEntry.metadata)
    }

    override suspend fun updateWatchHistoryEntry(metadata: WatchHistoryEntryMetadata) {
        metadata.positionMillis?.let {
            Database.watchPositionDao()
                .insert(WatchPosition(videoId = metadata.videoId, position = it))
        }
    }

    override suspend fun removeFromWatchHistory(videoId: String) {
        Database.watchHistoryDao().deleteByVideoId(videoId)
        Database.watchPositionDao().deleteByVideoId(videoId)
    }

    override suspend fun getWatchHistory(
        pageSize: Int,
        cursor: Any?,
        watchedState: WatchHistoryStatus,
    ): Pair<List<WatchHistoryEntry>, Any?> {
        val rows =
            localDataSource.getWatchHistoryPage(
                limit = pageSize,
                cursor = cursor as? Long ?: Long.MAX_VALUE,
                watched = watchedState.isWatched,
                absoluteWatchedThresholdSeconds = ABSOLUTE_WATCHED_THRESHOLD,
                relativeWatchedThreshold = RELATIVE_WATCHED_THRESHOLD,
                relativeRemainingWatchedThreshold = RELATIVE_REMAINING_WATCHED_THRESHOLD,
            )

        val nextCursor = rows.lastOrNull()?.rowId?.minus(1)?.takeIf { rows.size == pageSize }
        val entries =
            accessControl
                .snapshot()
                .filterWatchHistoryEntries(rows.map { it.toWatchHistoryEntry() })
        return entries to nextCursor
    }

    override suspend fun getFromWatchHistory(videoId: String): WatchHistoryEntry? {
        val historyRow = Database.watchHistoryDao().findById(videoId) ?: return null
        return historyRow.toWatchHistoryEntry()
    }

    override suspend fun clearWatchHistory() {
        Database.watchHistoryDao().deleteAll()
    }

    override suspend fun getWatchPosition(videoId: String): Long? =
        localDataSource.getWatchPosition(videoId)

    override suspend fun getWatchPositions(videoIds: Collection<String>): Map<String, Long> {
        if (videoIds.isEmpty()) return emptyMap()
        return buildMap {
            for (chunk in videoIds.distinct().chunked(WATCH_POSITION_BATCH_SIZE)) {
                for (watchPosition in localDataSource.getWatchPositions(chunk)) {
                    put(watchPosition.videoId, watchPosition.position)
                }
            }
        }
    }

    override suspend fun getSeriesList(): List<Series> =
        accessControl.snapshot().filterSeries(localDataSource.getSeriesList())

    companion object {
        // SQLite's bind parameter limit is 999; keep IN(...) batches comfortably below it.
        private const val WATCH_POSITION_BATCH_SIZE = 900

        // can only mark as watched if less than 60s remaining
        const val ABSOLUTE_WATCHED_THRESHOLD =
            com.github.libretube.constants.WatchedRule.ABSOLUTE_WATCHED_THRESHOLD

        // can only mark as watched if at least 75% watched
        const val RELATIVE_WATCHED_THRESHOLD =
            com.github.libretube.constants.WatchedRule.RELATIVE_WATCHED_THRESHOLD

        // also watched when at most 5% is left, so long talks with a long outro count as watched
        const val RELATIVE_REMAINING_WATCHED_THRESHOLD =
            com.github.libretube.constants.WatchedRule.RELATIVE_REMAINING_WATCHED_THRESHOLD
    }
}
