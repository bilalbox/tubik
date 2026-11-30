package com.github.libretube.shared.ui.feed

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.extensions.toID
import com.github.libretube.repo.FeedRefresh

/** The user's channel groups. A selected group is an index, [ALL] or [UNGROUPED]. */
data class FeedGroups(val groups: List<SubscriptionGroup> = emptyList()) {
    /** [group], or [ALL] if it doesn't exist (any more). */
    fun valid(group: Int): Int =
        when {
            group == UNGROUPED && groups.isNotEmpty() -> UNGROUPED
            group in groups.indices -> group
            else -> ALL
        }

    fun filter(feed: List<StreamItem>, group: Int): List<StreamItem> =
        when (group) {
            ALL -> feed
            UNGROUPED -> feed.filter { item -> groups.none { it.has(item) } }
            else -> groups.getOrNull(group)?.let { g -> feed.filter { g.has(it) } } ?: feed
        }

    /** What pulling to refresh has to fetch while [group] is selected. */
    fun refreshOf(group: Int, subscriptions: List<Subscription>?): FeedRefresh =
        when (group) {
            ALL -> FeedRefresh.All
            UNGROUPED ->
                subscriptions?.let { all -> FeedRefresh.OnlySome(all.map { it.url.toID() }) }
                    // fallback if subscriptions weren't loaded yet
                    ?: FeedRefresh.All
            else -> FeedRefresh.OnlySome(groups.getOrNull(group)?.channels.orEmpty())
        }

    private fun SubscriptionGroup.has(item: StreamItem) =
        item.uploaderUrl.orEmpty().toID() in channels

    companion object {
        const val ALL = -1
        const val UNGROUPED = -2
    }
}
