package com.github.libretube.shared.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.navigation.BackAction
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.Navigator
import com.github.libretube.shared.ui.navigation.OpenLayers
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.SearchBarState
import com.github.libretube.shared.ui.navigation.TopBarScreen
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.settings.SettingsDestination
import kotlinx.coroutines.CoroutineScope

/** A screen that can show a playlist inside it, which Back closes first. */
interface ShowsPlaylist {
    val isPlaylistOpen: Boolean

    fun closePlaylist()
}

/** What [BrowseHost.save] keeps, in plain strings, for the platform to store. */
data class SavedBrowse(
    val isLanding: Boolean,
    val search: List<String>,
    val lines: List<List<String>>,
    val settings: List<String> = emptyList(),
)

/**
 * Runtime pieces every screen needs; kept out of [BrowseHost]'s constructor so the host stays a
 * thin navigator.
 */
class BrowseRuntime(
    val platform: TubikPlatform,
    val feed: FeedSession,
    val lifecycle: Lifecycle,
    val scope: CoroutineScope,
    val settings: SettingsParts,
    val downloads: (PageEnv) -> BrowsePage,
)

/**
 * The screens of a window or activity, behind the player.
 *
 * @param isOffline whether a screen without any content is below all others
 * @param minimizePlayer shows more of the screens behind the player, if there is one
 */
@Suppress("TooManyFunctions") // one per navigation action the shell exposes
class BrowseHost(
    runtime: BrowseRuntime,
    start: TubikTab,
    searchHost: SearchBarHost,
    private val isOffline: Boolean = false,
    private val minimizePlayer: () -> Unit = {},
) {
    val navigator = Navigator(start)
    val search = SearchBarState(navigator, searchHost)
    private val env by lazy {
        PageEnv(runtime.platform, this, runtime.feed, runtime.lifecycle, runtime.scope)
    }
    private val pages = BrowsePages({ env }, runtime.downloads, runtime.settings)
    private val settingsLock = runtime.settings.lock

    /** Asks for the Parent PIN while the Settings are locked. */
    val settingsPin = settingsLock.pin

    /** Whether the screen is shown that says that there is no internet. */
    var isLanding by mutableStateOf(isOffline)

    /** How far the user has swiped to go back, from 0 to 1. Nothing is left before they let go. */
    var backProgress by mutableFloatStateOf(0f)

    val currentPage: BrowsePage?
        get() = pages.find(navigator.current)

    val canGoBack: Boolean
        get() = if (isOffline) !isLanding else navigator.canGoBack

    /** What the top bar says. */
    val topBar: TopBarScreen
        get() {
            val shown = navigator.current.destination
            return if (isLanding) TopBarScreen()
            else
                TopBarScreen(
                    shown.title,
                    isOpened = isOffline || !navigator.isAtFirstScreen,
                    hasSearch = shown !is Destination.Settings,
                    actions = pages.get(navigator.current).actions,
                )
        }

    /** What is open that Back would close first. */
    val layers
        get() =
            OpenLayers(
                isTyping = !isLanding && search.isTyping,
                hasOpenDownloadedPlaylist =
                    !isLanding && (currentPage as? ShowsPlaylist)?.isPlaylistOpen == true,
                canGoBack = canGoBack,
            )

    /** @return whether [action] was done here, rather than having to leave the app */
    fun perform(action: BackAction): Boolean {
        when (action) {
            BackAction.END_TYPING -> search.endTyping()
            BackAction.CLOSE_DOWNLOADED_PLAYLIST -> (currentPage as? ShowsPlaylist)?.closePlaylist()
            BackAction.GO_BACK -> goBack()
            else -> return false
        }
        return true
    }

    /** Leaves the shown screen. */
    fun goBack() {
        if (isOffline && navigator.isAtFirstScreen) isLanding = true else navigator.back()
    }

    fun openSearch() {
        isLanding = false
        search.open()
    }

    /** The arrow next to the search, which also leaves what was searched for. */
    fun closeSearch() {
        search.isFocused = false
        if (search.isTyping) search.endTyping() else goBack()
    }

    fun open(destination: Destination) {
        search.isFocused = false
        navigator.open(destination)
    }

    fun openSettings() {
        isLanding = false
        open(Destination.Settings())
    }

    /** Leads to the update that a notification was about, unless the Settings stay locked. */
    fun openUpdate() {
        settingsLock.offerUpdate()
        select(TubikTab.SETTINGS)
        navigator.switchSettings(SettingsDestination.UPDATES)
    }

    internal fun switchSettings(page: SettingsDestination) = navigator.switchSettings(page)

    internal fun leaveSettings() {
        val isOutside = isOffline && navigator.current.destination is Destination.Settings
        navigator.leaveSettings()
        if (isOutside && navigator.isAtFirstScreen) isLanding = true
    }

    /** Channels can't be opened without internet. */
    fun openChannel(urlOrId: String?) {
        if (urlOrId == null || isOffline) return
        open(Destination.Channel(urlOrId.toID()))
        minimizePlayer()
    }

    fun openPlaylist(urlOrId: String?, type: PlaylistType) {
        if (urlOrId == null || isOffline) return
        open(Destination.Playlist(urlOrId.toID(), type))
    }

    fun select(tab: TubikTab) {
        search.isFocused = false
        if (navigator.select(tab)) currentPage?.scrollsToTop = true
    }

    /** Something outside of the screens changed whether a video was watched. */
    fun onWatchedChanged() {
        (currentPage as? SubscriptionsPage)?.onShown()
    }

    @Composable
    fun Page(
        layout: BrowseLayout,
        isMiniPlayerVisible: Boolean,
        modifier: Modifier = Modifier,
    ) {
        val entry = navigator.current
        val page = pages.get(entry)
        SideEffect(entry.destination) {
            if (entry.destination !is Destination.Settings) settingsLock.lock()
        }
        SideEffect(navigator.entries) {
            search.onNavigated()
            pages.keepOnly(navigator.entries)
        }
        key(entry.id) {
            DisposableEffect(page) {
                page.open()
                onDispose { page.close() }
            }
            SideEffect(page to search.text) { page.search(search.text) }
            Box(modifier.appear().followBack { backProgress }) {
                page.Content(layout, isMiniPlayerVisible)
            }
        }
    }

    fun save() = SavedBrowse(isLanding, search.save(), navigator.save(), settingsLock.save())

    fun restore(saved: SavedBrowse) {
        isLanding = saved.isLanding && isOffline
        navigator.restore(saved.lines)
        search.restore(saved.search)
        settingsLock.restore(saved.settings)
    }
}
