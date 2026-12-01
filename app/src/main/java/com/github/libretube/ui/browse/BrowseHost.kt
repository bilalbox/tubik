package com.github.libretube.ui.browse

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.Navigator
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.SearchBarState
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.ui.activities.AbstractPlayerHostActivity

/**
 * The screens of an activity, behind the player.
 *
 * @param isOffline whether a screen without any content is below all others
 */
class BrowseHost(
    private val activity: AbstractPlayerHostActivity,
    start: TubikTab,
    searchHost: SearchBarHost,
    private val isOffline: Boolean = false,
) {
    val navigator = Navigator(start)
    val search = SearchBarState(navigator, searchHost)
    private val pages = BrowsePages(activity, isOffline)
    private val back = BrowseBack(activity, this)

    /** Whether the screen is shown that says that there is no internet. */
    var isLanding by mutableStateOf(isOffline)

    val currentPage: BrowsePage?
        get() = pages.find(navigator.current)

    val canGoBack: Boolean
        get() = if (isOffline) !isLanding else navigator.canGoBack

    fun attach() = back.attach()

    /** Leaves the shown screen. */
    fun goBack() {
        if (isOffline) isLanding = true else navigator.back()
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

    fun select(tab: TubikTab) {
        search.isFocused = false
        if (navigator.select(tab)) currentPage?.scrollsToTop = true
    }

    /** Something outside of the screens changed whether a video was watched. */
    fun onWatchedChanged() {
        (currentPage as? SubscriptionsPage)?.onShown()
    }

    @Composable
    fun Page(layout: BrowseLayout, isMiniPlayerVisible: Boolean) {
        val entry = navigator.current
        val page = pages.get(entry)
        LaunchedEffect(navigator.entries) {
            search.onNavigated()
            pages.keepOnly(navigator.entries)
        }
        key(entry.id) {
            DisposableEffect(page) {
                page.open()
                onDispose { page.close() }
            }
            LaunchedEffect(page, search.text) { page.search(search.text) }
            page.Content(layout, isMiniPlayerVisible)
        }
    }

    @Composable fun BackHandling() = back.Handling()

    fun save() =
        Bundle().apply {
            putBoolean(STATE_LANDING, isLanding)
            putStringArray(STATE_SEARCH, search.save().toTypedArray())
            val lines = navigator.save()
            putInt(STATE_LINES, lines.size)
            lines.forEachIndexed { i, line -> putStringArray("$i", line.toTypedArray()) }
        }

    fun restore(saved: Bundle) {
        isLanding = saved.getBoolean(STATE_LANDING) && isOffline
        val lines = List(saved.getInt(STATE_LINES)) { saved.getStringArray("$it").orEmpty() }
        navigator.restore(lines.map { it.toList() })
        search.restore(saved.getStringArray(STATE_SEARCH).orEmpty().toList())
    }

    private companion object {
        const val STATE_LANDING = "landing"
        const val STATE_SEARCH = "search"
        const val STATE_LINES = "lines"
    }
}
