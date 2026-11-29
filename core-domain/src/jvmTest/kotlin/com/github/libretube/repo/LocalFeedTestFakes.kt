package com.github.libretube.repo

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionsFeedItem
import com.github.libretube.enums.ContentFilter
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs

internal class FakeLocalFeedStore(
    var subscribedChannelIds: List<String> = emptyList(),
    initialFeedItems: List<SubscriptionsFeedItem> = emptyList(),
) : LocalFeedStore {
    private val itemsByVideoId = ConcurrentHashMap(initialFeedItems.associateBy { it.videoId })
    val updatedSubscriptions: MutableList<Subscription> =
        Collections.synchronizedList(mutableListOf())
    val getFeedItemsCalls = AtomicInteger(0)

    override suspend fun getSubscribedChannelIds(): List<String> = subscribedChannelIds

    override suspend fun submitSubscriptionChannelInfosChanged(subscriptions: List<Subscription>) {
        updatedSubscriptions.addAll(subscriptions)
    }

    override suspend fun getFeedItems(): List<SubscriptionsFeedItem> {
        getFeedItemsCalls.incrementAndGet()
        return itemsByVideoId.values.sortedByDescending { it.uploaded }
    }

    override suspend fun insertFeedItems(feedItems: List<SubscriptionsFeedItem>) {
        for (item in feedItems) {
            itemsByVideoId[item.videoId] = item
        }
    }

    override suspend fun updateFeedItem(feedItem: SubscriptionsFeedItem) {
        if (itemsByVideoId.containsKey(feedItem.videoId)) {
            itemsByVideoId[feedItem.videoId] = feedItem
        }
    }

    override suspend fun containsFeedItem(videoId: String): Boolean =
        itemsByVideoId.containsKey(videoId)

    override suspend fun cleanUpOlderThan(olderThanMillis: Long) {
        itemsByVideoId.entries.removeIf { (_, item) ->
            item.uploaded < olderThanMillis && item.uploaded != -1L
        }
    }

    override suspend fun deleteChannel(channelId: String) {
        itemsByVideoId.entries.removeIf { (_, item) -> item.uploaderUrl == channelId }
    }

    override suspend fun deleteAllExcept(channelIds: List<String>) {
        val allowed = channelIds.toSet()
        itemsByVideoId.entries.removeIf { (_, item) -> item.uploaderUrl !in allowed }
    }
}

internal class FakeChannelFeedSource : ChannelFeedSource {
    val rssByChannel = ConcurrentHashMap<String, () -> ChannelFeedRss?>()
    val detailsByChannel = ConcurrentHashMap<String, () -> ChannelFeedDetails>()
    val fetchedDetailsChannels: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override suspend fun fetchRssFeed(channelId: String): ChannelFeedRss? =
        rssByChannel[channelId]?.invoke()

    override suspend fun fetchChannelDetails(channelId: String): ChannelFeedDetails {
        fetchedDetailsChannels.add(channelId)
        return detailsByChannel.getValue(channelId).invoke()
    }
}

internal class FakeFeedPreferences(
    override var lastLocalFeedRefreshTimestampMillis: Long = 0L,
    var enabledFilters: Set<ContentFilter> = ContentFilter.entries.toSet(),
) : FeedPreferences {
    override fun isContentFilterEnabled(filter: ContentFilter): Boolean = filter in enabledFilters
}

internal class MutableClock(var nowMillis: Long) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = Instant.ofEpochMilli(nowMillis)
}

private const val NowMillis = 1_700_000_000_000L

@Suppress("InjectDispatcher") // Deterministic unconfined dispatcher for unit tests
internal fun createRepository(
    store: FakeLocalFeedStore = FakeLocalFeedStore(),
    source: FakeChannelFeedSource = FakeChannelFeedSource(),
    preferences: FakeFeedPreferences = FakeFeedPreferences(),
    clock: MutableClock = MutableClock(NowMillis),
): FeedRepository =
    LocalFeedRepository(
        feedStore = store,
        channelFeedSource = source,
        preferences = preferences,
        clock = clock,
        progressDispatcher = Dispatchers.Unconfined,
    )

internal fun streamItem(
    videoId: String,
    channelId: String = "channel-a",
    title: String? = "Title $videoId",
    uploaded: Long = NowMillis - 1_000L,
    uploadedDate: String? = "2023-11-14",
    duration: Long? = 120L,
    isShort: Boolean = false,
    uploaderName: String? = "Name $channelId",
): StreamItem =
    StreamItem(
        url = videoId,
        type = StreamItem.TYPE_STREAM,
        title = title,
        uploaderName = uploaderName,
        uploaderUrl = channelId,
        duration = duration,
        uploaded = uploaded,
        uploadedDate = uploadedDate,
        isShort = isShort,
    )

internal fun feedDbItem(
    videoId: String,
    uploaderUrl: String? = "channel-a",
    uploaded: Long = NowMillis - 1_000L,
    title: String = "Cached $videoId",
): SubscriptionsFeedItem =
    SubscriptionsFeedItem(
        videoId = videoId,
        title = title,
        uploaderName = "Name $uploaderUrl",
        uploaderUrl = uploaderUrl,
        uploaderVerified = false,
        uploaded = uploaded,
    )

internal fun singleVideosTabDetails(
    channelName: String,
    vararg entries: ChannelFeedEntry,
    avatarUrl: String? = "https://img/avatar.png",
    isVerified: Boolean = true,
): ChannelFeedDetails =
    ChannelFeedDetails(
        name = channelName,
        avatarUrl = avatarUrl,
        isVerified = isVerified,
        tabs = listOf(ChannelFeedTab(listOf(ChannelTabs.VIDEOS)) { entries.toList() }),
    )

internal fun singleRssFeed(
    channelId: String,
    videoId: String,
    uploaded: Long = NowMillis - 1_000L,
): ChannelFeedRss =
    ChannelFeedRss(
        name = "Name $channelId",
        items = listOf(ChannelFeedEntry(streamItem(videoId, channelId, uploaded = uploaded))),
    )

@Suppress("TopLevelPropertyNaming") // Matches existing test references
internal const val nowMillis = NowMillis
internal val oneDayMillis = Duration.ofDays(1).toMillis()
internal val minimumDateMillis = NowMillis - Duration.ofDays(365).toMillis()
