package com.github.libretube.ui.browse

import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.NavEntry
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import kotlinx.coroutines.cancel

/** The screens that are shown or can be gone back to. */
internal class BrowsePages(
    private val activity: AbstractPlayerHostActivity,
    private val isOffline: Boolean,
) {
    private val pages = mutableMapOf<Int, BrowsePage>()

    fun find(entry: NavEntry): BrowsePage? = pages[entry.id]

    fun get(entry: NavEntry): BrowsePage = pages.getOrPut(entry.id) { create(entry.destination) }

    fun keepOnly(entries: List<NavEntry>) {
        val ids = entries.map { it.id }
        pages.keys
            .filter { it !in ids }
            .forEach { id ->
                pages.remove(id)?.run {
                    close()
                    scope.cancel()
                }
            }
    }

    private fun create(destination: Destination): BrowsePage =
        when (destination) {
            is Destination.Search -> SearchSuggestionsPage(activity)
            is Destination.SearchResults -> SearchResultsPage(activity, destination.query)
            Destination.Subscriptions -> SubscriptionsPage(activity)
            Destination.Library -> LibraryPage(activity)
            Destination.Downloads -> DownloadsPage(activity, isOffline)
            Destination.WatchHistory -> WatchHistoryPage(activity)
            is Destination.Channel -> ChannelPage(activity, id = destination.id)
            is Destination.NamedChannel -> ChannelPage(activity, name = destination.name)
            is Destination.Playlist -> PlaylistPage(activity, destination.id, destination.type)
        }
}
