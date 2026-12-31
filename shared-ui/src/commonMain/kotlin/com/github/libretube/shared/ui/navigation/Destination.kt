package com.github.libretube.shared.ui.navigation

import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.downloads
import com.github.libretube.shared.ui.resources.library
import com.github.libretube.shared.ui.resources.subscriptions
import com.github.libretube.shared.ui.resources.watch_history
import com.github.libretube.shared.ui.settings.SettingsDestination
import org.jetbrains.compose.resources.StringResource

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

    /** What the top bar calls it, or null if the screen shows its name itself. */
    val title: StringResource?
        get() = null

    data class Search(val query: String = "") : Destination

    data class SearchResults(val query: String) : Destination

    data object Subscriptions : Destination {
        override val title = Res.string.subscriptions
    }

    data object Library : Destination {
        override val title = Res.string.library
    }

    data object Downloads : Destination {
        override val searchScope = SearchScope.DOWNLOADS
        override val title = Res.string.downloads
    }

    data object WatchHistory : Destination {
        override val title = Res.string.watch_history
    }

    /** Every page of the Settings is behind the lock, however it was reached. */
    data class Settings(val page: SettingsDestination = SettingsDestination.MAIN) : Destination {
        override val title
            get() = page.title
    }

    data class Channel(val id: String) : Destination

    data class NamedChannel(val name: String) : Destination

    data class Playlist(val id: String, val type: PlaylistType) : Destination {
        override val searchScope = SearchScope.PLAYLIST
    }
}

internal val TubikTab.root: Destination
    get() =
        when (this) {
            TubikTab.SUBSCRIPTIONS -> Destination.Subscriptions
            TubikTab.LIBRARY -> Destination.Library
            TubikTab.DOWNLOADS -> Destination.Downloads
            TubikTab.SETTINGS -> Destination.Settings()
        }
