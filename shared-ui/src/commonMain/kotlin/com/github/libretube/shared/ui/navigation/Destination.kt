package com.github.libretube.shared.ui.navigation

import com.github.libretube.enums.PlaylistType

/** What the search in the top bar looks through. */
enum class SearchScope {
    ONLINE,
    PLAYLIST,
    DOWNLOADS,
}

/** A screen that the user can go to. Each applies the Allowlist itself, however it was reached. */
sealed interface Destination {
    val searchScope: SearchScope
        get() = SearchScope.ONLINE

    data class Search(val query: String = "") : Destination

    data class SearchResults(val query: String) : Destination

    data object Subscriptions : Destination

    data object Library : Destination

    data object Downloads : Destination {
        override val searchScope = SearchScope.DOWNLOADS
    }

    data object WatchHistory : Destination

    data class Channel(val id: String) : Destination

    data class NamedChannel(val name: String) : Destination

    data class Playlist(val id: String, val type: PlaylistType) : Destination {
        override val searchScope = SearchScope.PLAYLIST
    }
}

internal val TubikTab.root: Destination
    get() =
        when (this) {
            TubikTab.SEARCH -> Destination.Search()
            TubikTab.SUBSCRIPTIONS -> Destination.Subscriptions
            TubikTab.LIBRARY -> Destination.Library
            TubikTab.DOWNLOADS -> Destination.Downloads
        }
