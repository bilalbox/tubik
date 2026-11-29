package com.github.libretube.repo

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.ContentFilter
import com.github.libretube.extensions.toID

private const val LowCadenceFallbackLimit = 15

internal sealed interface FeedRefreshPlan {
    data object UseCachedFeed : FeedRefreshPlan

    data class Refresh(val channelIds: List<String>) : FeedRefreshPlan
}

internal fun planFeedRefresh(
    refresh: FeedRefresh,
    subscribedChannelIds: List<String>,
    cachedUploaderIds: Set<String>,
    millisSinceLastRefresh: Long,
    refreshIntervalMillis: Long,
): FeedRefreshPlan {
    return when (refresh) {
        is FeedRefresh.All -> FeedRefreshPlan.Refresh(subscribedChannelIds)
        is FeedRefresh.OnlySome -> FeedRefreshPlan.Refresh(refresh.channelIds)
        FeedRefresh.Automatically -> {
            val represented = cachedUploaderIds.map { it.toID() }.toSet()
            val missing = subscribedChannelIds.filter { it.toID() !in represented }
            val cacheCoversSubscriptions = represented.isNotEmpty() && missing.isEmpty()
            val fresh = millisSinceLastRefresh < refreshIntervalMillis
            when {
                cacheCoversSubscriptions && fresh -> FeedRefreshPlan.UseCachedFeed
                represented.isEmpty() || !fresh -> FeedRefreshPlan.Refresh(subscribedChannelIds)
                else -> FeedRefreshPlan.Refresh(missing)
            }
        }
    }
}

internal fun shouldFetchChannelVideos(
    feedUploadTimesMillis: List<Long?>,
    newestVideoAlreadyStored: Boolean,
    minimumDateMillis: Long,
    hasCachedVideosForChannel: Boolean,
): Boolean {
    val knownTimes = feedUploadTimesMillis.mapNotNull { it?.takeIf { time -> time > 0L } }
    val newest = knownTimes.maxOrNull()
    return !hasCachedVideosForChannel ||
        newest == null ||
        (newest > minimumDateMillis && !newestVideoAlreadyStored)
}

internal fun selectChannelFeedVideos(
    items: List<StreamItem>,
    minimumDateMillis: Long,
): List<StreamItem> {
    val inWindow = items.filter { it.uploaded <= 0L || it.uploaded > minimumDateMillis }
    return inWindow.ifEmpty { items.take(LowCadenceFallbackLimit) }
}

internal fun matchesEnabledContentFilters(
    item: StreamItem,
    preferences: FeedPreferences,
): Boolean {
    val isVideo = !item.isShort && !item.isLive
    return when {
        !preferences.isContentFilterEnabled(ContentFilter.SHORTS) && item.isShort -> false
        !preferences.isContentFilterEnabled(ContentFilter.VIDEOS) && isVideo -> false
        !preferences.isContentFilterEnabled(ContentFilter.LIVESTREAMS) && item.isLive -> false
        else -> true
    }
}
