package com.github.libretube.shared.ui.feed

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.isEnabledIn
import com.github.libretube.enums.ContentFilter

/** The order of the Videos list; the stored preference value is the ordinal. */
enum class FeedSort {
    NEWEST,
    OLDEST,
    MOST_VIEWS,
    LEAST_VIEWS,
    CHANNEL,
    CHANNEL_REVERSED;

    /** Sorts [feed], which is the newest first. */
    fun sort(feed: List<StreamItem>): List<StreamItem> =
        when (this) {
            NEWEST -> feed
            OLDEST -> feed.reversed()
            MOST_VIEWS -> feed.sortedBy { it.views }.reversed()
            LEAST_VIEWS -> feed.sortedBy { it.views }
            CHANNEL -> feed.sortedBy { it.uploaderName }
            CHANNEL_REVERSED -> feed.sortedBy { it.uploaderName }.reversed()
        }
}

/** What the user chose to see of the feed. */
data class FeedChoices(
    val sort: FeedSort = FeedSort.NEWEST,
    val hideWatched: Boolean = false,
    val showUpcoming: Boolean = true,
    val content: Set<ContentFilter> = ContentFilter.entries.toSet(),
    val episodes: Boolean = false,
    val seriesOnly: Boolean = false,
    val group: Int = FeedGroups.ALL,
) {
    fun shows(item: StreamItem): Boolean {
        val kind =
            when {
                item.isShort -> ContentFilter.SHORTS
                item.isLive -> ContentFilter.LIVESTREAMS
                else -> ContentFilter.VIDEOS
            }
        return kind in content && (showUpcoming || !item.isUpcoming)
    }

    fun store(settings: SettingsStore) {
        settings.putInt(PreferenceKeys.FEED_SORT_ORDER, sort.ordinal)
        settings.putBoolean(PreferenceKeys.HIDE_WATCHED_FROM_FEED, hideWatched)
        settings.putBoolean(PreferenceKeys.SHOW_UPCOMING_IN_FEED, showUpcoming)
        settings.putStringSet(
            PreferenceKeys.SELECTED_FEED_FILTERS,
            content.mapTo(mutableSetOf()) { it.name },
        )
        settings.putBoolean(PreferenceKeys.FEED_EPISODES_MODE, episodes)
        settings.putBoolean(PreferenceKeys.EPISODES_SERIES_ONLY, seriesOnly)
        settings.putInt(PreferenceKeys.SELECTED_CHANNEL_GROUP, group)
    }

    companion object {
        fun read(settings: SettingsStore) =
            FeedChoices(
                sort =
                    FeedSort.entries.getOrElse(
                        settings.getInt(PreferenceKeys.FEED_SORT_ORDER, 0),
                    ) {
                        FeedSort.NEWEST
                    },
                hideWatched = settings.getBoolean(PreferenceKeys.HIDE_WATCHED_FROM_FEED, false),
                showUpcoming = settings.getBoolean(PreferenceKeys.SHOW_UPCOMING_IN_FEED, true),
                content =
                    ContentFilter.entries.filterTo(mutableSetOf()) { it.isEnabledIn(settings) },
                episodes = settings.getBoolean(PreferenceKeys.FEED_EPISODES_MODE, false),
                seriesOnly = settings.getBoolean(PreferenceKeys.EPISODES_SERIES_ONLY, false),
                group = settings.getInt(PreferenceKeys.SELECTED_CHANNEL_GROUP, FeedGroups.ALL),
            )
    }
}
