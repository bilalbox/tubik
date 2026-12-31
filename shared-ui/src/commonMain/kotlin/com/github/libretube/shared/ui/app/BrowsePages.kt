package com.github.libretube.shared.ui.app

import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.NavEntry
import kotlinx.coroutines.cancel

/**
 * The screens that are shown or can be gone back to.
 *
 * @param downloads the platform's Downloads screen
 * @param settings what the platform adds to the Settings
 */
internal class BrowsePages(
    private val env: () -> PageEnv,
    private val downloads: (PageEnv) -> BrowsePage,
    private val settings: SettingsParts,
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

    private fun create(destination: Destination): BrowsePage {
        val env = env()
        return when (destination) {
            is Destination.Search -> SearchSuggestionsPage(env)
            is Destination.SearchResults -> SearchResultsPage(env, destination.query)
            Destination.Subscriptions -> SubscriptionsPage(env)
            Destination.Library -> LibraryPage(env)
            Destination.Downloads -> downloads(env)
            Destination.WatchHistory -> WatchHistoryPage(env)
            is Destination.Settings -> SettingsPage(env, destination.page, settings)
            is Destination.Channel -> ChannelPage(env, id = destination.id)
            is Destination.NamedChannel -> ChannelPage(env, name = destination.name)
            is Destination.Playlist -> PlaylistPage(env, destination.id, destination.type)
        }
    }
}
