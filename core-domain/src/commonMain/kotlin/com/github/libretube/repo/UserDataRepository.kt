package com.github.libretube.repo

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.parallelMap
import com.github.libretube.extensions.toChannelUrl
import com.github.libretube.extensions.toID
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.repo.LocalFeedRepository.Companion.CHANNEL_BATCH_DELAY
import com.github.libretube.repo.LocalFeedRepository.Companion.CHANNEL_BATCH_SIZE
import com.github.libretube.repo.LocalFeedRepository.Companion.CHANNEL_CHUNK_SIZE
import com.github.libretube.youtube.YouTubeRuntime
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import org.schabi.newpipe.extractor.channel.ChannelInfo

// Preserves legacy UserDataRepository contract & import helpers while moving into :core-domain.
@Suppress(
    "TooManyFunctions",
    "ForbiddenComment",
    "TooGenericExceptionCaught",
    "TooGenericExceptionThrown",
    "UnsafeCallOnNullableType",
    "SpreadOperator",
)
interface UserDataRepository {
    suspend fun subscribe(
        channelId: String,
        name: String,
        uploaderAvatar: String?,
        verified: Boolean,
    )

    suspend fun unsubscribe(channelId: String)

    // TODO: isSubscribed shouldn't be able to return null?
    suspend fun isSubscribed(channelId: String): Boolean?

    suspend fun getSubscriptions(): List<Subscription>

    suspend fun getSubscriptionChannelIds(): List<String>

    suspend fun submitSubscriptionChannelInfosChanged(subscriptions: List<Subscription>) {}

    suspend fun getPlaylist(playlistId: String): Playlist

    suspend fun getPlaylists(): List<Playlists>

    suspend fun addToPlaylist(playlistId: String, vararg videos: StreamItem): Boolean

    suspend fun renamePlaylist(playlistId: String, newName: String): Boolean

    suspend fun changePlaylistDescription(playlistId: String, newDescription: String): Boolean

    suspend fun removeFromPlaylist(playlistId: String, videoId: String, index: Int): Boolean

    suspend fun createPlaylist(playlistName: String): String?

    suspend fun deletePlaylist(playlistId: String): Boolean

    suspend fun createSubscriptionGroup(name: String): String

    suspend fun renameSubscriptionGroup(subscriptionGroupId: String, newName: String)

    suspend fun deleteSubscriptionGroup(subscriptionGroupId: String)

    suspend fun getSubscriptionGroup(subscriptionGroupId: String): SubscriptionGroup

    suspend fun getSubscriptionGroups(): List<SubscriptionGroup>

    /** Stores that the groups are shown in this order. */
    suspend fun orderSubscriptionGroups(subscriptionGroupIds: List<String>) {}

    suspend fun addToSubscriptionGroup(subscriptionGroupId: String, channelId: String)

    suspend fun removeFromSubscriptionGroup(subscriptionGroupId: String, channelId: String)

    suspend fun addToWatchHistory(watchHistoryEntry: WatchHistoryEntry)

    suspend fun updateWatchHistoryEntry(metadata: WatchHistoryEntryMetadata)

    suspend fun removeFromWatchHistory(videoId: String)

    suspend fun getWatchHistory(
        pageSize: Int,
        cursor: Any?,
        watchedState: WatchHistoryStatus,
    ): Pair<List<WatchHistoryEntry>, Any?>

    suspend fun getFromWatchHistory(videoId: String): WatchHistoryEntry?

    suspend fun clearWatchHistory()

    suspend fun getWatchPosition(videoId: String): Long? = null

    suspend fun getWatchPositions(videoIds: Collection<String>): Map<String, Long> = emptyMap()

    /** Series visible under the Allowlist; following goes through [SeriesRepository]. */
    suspend fun getSeriesList(): List<Series>

    // The following methods can be overriden to offload the work to the server, but in most cases
    // the default implementation should work out just fine.

    suspend fun importSubscriptions(newChannels: List<String>) {
        val subscribedChannels = getSubscriptionChannelIds()

        val newFiltered = newChannels.filter { !subscribedChannels.contains(it) }

        val failedChannels = mutableListOf<String>()

        val channelExtractionCount = AtomicInteger()
        for (chunk in newFiltered.chunked(CHANNEL_CHUNK_SIZE)) {
            // avoid being rate-limited by adding random delays between requests
            val count = channelExtractionCount.get()
            if (count >= CHANNEL_BATCH_SIZE) {
                // add a delay after each BATCH_SIZE amount of fully-fetched channels
                delay(CHANNEL_BATCH_DELAY.random())
                channelExtractionCount.set(0)
            }

            chunk.parallelMap { channelId ->
                try {
                    val channelUrl = channelId.toChannelUrl()
                    val channelInfo = ChannelInfo.getInfo(channelUrl)

                    val avatarUrl = channelInfo.avatars.maxByOrNull { it.height }?.url
                    subscribe(
                        resolvedChannelId(channelId, channelInfo.id),
                        channelInfo.name,
                        avatarUrl,
                        channelInfo.isVerified,
                    )
                } catch (e: Exception) {
                    YouTubeRuntime.logger.e(TAG(), e.toString(), e)
                    failedChannels.add(channelId)
                }
            }
        }

        if (!failedChannels.isEmpty()) {
            throw Exception("Failed to import ${failedChannels.joinToString(", ")}")
        }
    }

    suspend fun clonePlaylist(playlistId: String): String? {
        val playlist = MediaServiceRepository.instance.getPlaylist(playlistId)
        val newPlaylist = createPlaylist(playlist.name ?: "Unknown name") ?: return null

        addToPlaylist(newPlaylist, *playlist.relatedStreams.toTypedArray())

        var nextPage = playlist.nextpage
        while (nextPage != null) {
            nextPage =
                runCatching {
                    MediaServiceRepository.instance
                        .getPlaylistNextPage(playlistId, nextPage)
                        .apply {
                            addToPlaylist(newPlaylist, *relatedStreams.toTypedArray())
                        }
                        .nextpage
                }
                    .getOrNull()
        }

        return playlistId
    }

    suspend fun importPlaylists(playlists: List<PipedImportPlaylist>) {
        for (playlist in playlists) {
            val playlistId =
                createPlaylist(playlist.name!!) ?: throw Exception("failed to create playlist")

            // if not logged in, all video information needs to become fetched manually
            // Only do so with `MAX_CONCURRENT_IMPORT_CALLS` videos at once to prevent performance
            // issues
            for (videoIdList in playlist.videos.chunked(MAX_CONCURRENT_IMPORT_CALLS)) {
                val streams =
                    videoIdList
                        .parallelMap {
                            runCatching { MediaServiceRepository.instance.getStreams(it) }
                                .getOrNull()
                                ?.toStreamItem(it)
                        }
                        .filterNotNull()

                addToPlaylist(playlistId, *streams.toTypedArray())
            }
        }
    }

    companion object {
        const val MAX_CONCURRENT_IMPORT_CALLS = 5

        val instance: UserDataRepository by lazy { LocalUserDataRepository() }
    }
}

private const val ChannelIdPrefix = "UC"

/** Prefers the extracted `UC...` ID, so a handle never becomes a subscription's identity. */
internal fun resolvedChannelId(requested: String, extracted: String?): String {
    val requestedId = requested.toID()
    if (requestedId.startsWith(ChannelIdPrefix)) return requestedId
    return extracted?.toID()?.takeIf { it.startsWith(ChannelIdPrefix) } ?: requestedId
}
