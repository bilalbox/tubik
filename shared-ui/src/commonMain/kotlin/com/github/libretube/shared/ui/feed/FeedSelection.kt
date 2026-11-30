package com.github.libretube.shared.ui.feed

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.WatchedRule
import com.github.libretube.extensions.toID
import com.github.libretube.repo.selectEpisodes

/** Filters and sorts a feed. Starts with the Allowlist, so nothing can get around it. */
internal class FeedSelection(
    private val source: FeedSource,
    private val groups: FeedGroups,
    private val justWatched: Set<String>,
    private val seenUntil: Long,
) {
    suspend fun select(feed: List<StreamItem>, choices: FeedChoices): FeedRows {
        // a video can be in the channel feed and in several Series
        val allowed = source.allowed(feed).distinctBy { it.url.orEmpty().toID() }
        val inGroup = groups.filter(allowed, choices.group).filter(choices::shows)
        val positions = source.positions(inGroup)
        val hidesWatched = choices.hideWatched || choices.episodes
        val visible = inGroup.filter { !hidesWatched || !isWatched(it, positions) }
        val items =
            if (choices.episodes) selectEpisodes(visible, choices.seriesOnly)
            else choices.sort.sort(visible)

        return FeedRows(
            rows = items.map { FeedRow(it, positions[it.url.orEmpty().toID()]) },
            caughtUpIndex = caughtUpIndex(items, choices),
            hasUngrouped =
                groups.groups.isNotEmpty() &&
                    groups.filter(allowed, FeedGroups.UNGROUPED).isNotEmpty(),
            isLoaded = true,
        )
    }

    private fun isWatched(item: StreamItem, positions: Map<String, Long>): Boolean {
        val videoId = item.url.orEmpty().toID()
        val position = positions[videoId]
        return videoId in justWatched ||
            (position != null && WatchedRule.isVideoWatched(position, item.duration ?: 0))
    }

    private fun caughtUpIndex(items: List<StreamItem>, choices: FeedChoices): Int? {
        if (choices.episodes || choices.sort != FeedSort.NEWEST) return null
        val index = items.indexOfFirst { it.uploaded <= seenUntil && !it.isUpcoming }
        return index.takeIf { it > 0 && !items[it - 1].isUpcoming }
    }
}
