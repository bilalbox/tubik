package com.github.libretube.shared.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.shared.ui.settings.SettingsDestination

/** Every tab keeps the screens that were opened in it. */
class Navigator(private val start: TubikTab) {
    private var state by mutableStateOf(NavState(start))

    /** Where the user was before the Settings. */
    private var lastTab = start

    val tab: TubikTab
        get() = state.tab

    val current: NavEntry
        get() = stack.last()

    /** All that may be gone back to; what others kept of their state can be dropped. */
    val entries: List<NavEntry>
        get() = state.stacks.values.flatten()

    val canGoBack: Boolean
        get() = stack.size > 1 || tab != start

    val isAtFirstScreen: Boolean
        get() = stack.size == 1

    private val stack: List<NavEntry>
        get() = state.stack

    fun open(destination: Destination) {
        // such as the same notification twice
        if (current.destination == destination) return
        val entry = NavEntry(state.nextId, destination)
        state = state.copy(nextId = state.nextId + 1).with(stack + entry)
    }

    /** @return whether the tab already showed its first screen, which should scroll to its top */
    fun select(selected: TubikTab): Boolean {
        val isShown = selected == tab && stack.size == 1
        val old = state
        if (tab != TubikTab.SETTINGS) lastTab = tab
        state =
            when {
                selected == tab -> old.with(stack.take(1))
                else -> old.copy(tab = selected).withRoot()
            }
        return isShown
    }

    /** Shows another page of the Settings in place of the one that is shown. */
    fun switchSettings(page: SettingsDestination) {
        val main = Destination.Settings()
        val rest = stack.dropLastWhile {
            it.destination is Destination.Settings && it.destination != main
        }
        if (rest.isNotEmpty()) state = state.with(rest)
        open(Destination.Settings(page))
    }

    /** Leaves all pages of the Settings that are shown, such as if they stay locked. */
    fun leaveSettings() {
        val rest = stack.dropLastWhile { it.destination is Destination.Settings }
        state = if (rest.isEmpty()) state.copy(tab = lastTab).withRoot() else state.with(rest)
    }

    /** Opens the search unless it is open. */
    fun openSearch() {
        if (current.destination !is Destination.Search) open(Destination.Search())
    }

    /** The user types into the search, whose results are left as soon as that changes them. */
    fun changeQuery(query: String) {
        val shown = current.destination
        when {
            shown is Destination.Search -> replaceCurrent(Destination.Search(query))
            shown.searchScope != SearchScope.ONLINE -> Unit
            shown is Destination.SearchResults && shown.query == query -> Unit
            else -> open(Destination.Search(query))
        }
    }

    private fun replaceCurrent(destination: Destination) {
        state = state.with(stack.dropLast(1) + current.copy(destination = destination))
    }

    /** A link was entered instead of a query, so there is no search to go back to. */
    fun leaveSearch() {
        val search = stack.indexOfLast { it.destination is Destination.Search }
        if (search > 0) state = state.with(stack.take(search))
    }

    /** @return whether there was anything to go back to; else the app is left */
    fun back(): Boolean {
        when {
            !canGoBack -> return false
            stack.size == 1 -> state = state.copy(tab = start)
            else -> {
                // the search that led to the results is skipped
                val search = stack.indexOfLast { it.destination is Destination.Search }
                val isResult = current.destination is Destination.SearchResults
                state =
                    state.with(stack.take(if (isResult && search > 0) search else stack.lastIndex))
            }
        }
        return true
    }

    fun save(): List<List<String>> = state.save()

    /** Leaves everything as it is if [saved] can't be read. */
    fun restore(saved: List<List<String>>) {
        state = NavState.restore(start, saved) ?: state
    }
}
