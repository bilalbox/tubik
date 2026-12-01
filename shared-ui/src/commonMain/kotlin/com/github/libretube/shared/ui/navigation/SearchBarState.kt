package com.github.libretube.shared.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the search leads to. */
interface SearchBarHost {
    /**
     * Opens the video, channel or playlist that [query] is a link to.
     *
     * @return whether it is one
     */
    fun openLink(query: String): Boolean

    fun remember(query: String)
}

/** The search in the top bar, which looks through whatever the [Destination.searchScope] says. */
class SearchBarState(private val navigator: Navigator, private val host: SearchBarHost) {
    /** The visit of a screen on which the user opened the search. */
    private var openedOn by mutableStateOf<Int?>(null)
    private var filter by mutableStateOf("")

    /** Whether the cursor is in the search. */
    var isFocused by mutableStateOf(false)

    private val destination
        get() = navigator.current.destination

    private val isOpened
        get() = openedOn == navigator.current.id

    private val isFilter
        get() = destination.searchScope != SearchScope.ONLINE

    /** Whether closing the search leaves the screen as it is. */
    private val isPartOfScreen
        get() = isFilter || (destination is Destination.Search && navigator.isAtFirstScreen)

    val scope: SearchScope
        get() = destination.searchScope

    val text: String
        get() =
            when (val shown = destination) {
                is Destination.Search -> shown.query
                is Destination.SearchResults -> shown.query
                else -> if (isOpened) filter else ""
            }

    val isShown: Boolean
        get() =
            when (destination) {
                is Destination.Search -> !isPartOfScreen || isOpened || text.isNotEmpty()
                is Destination.SearchResults -> true
                else -> isOpened && isFilter
            }

    /** Whether Back closes the search before it leaves the screen. */
    val isTyping: Boolean
        get() = isShown && (isFocused || isPartOfScreen)

    fun open() {
        if (!isFilter) navigator.openSearch()
        openedOn = navigator.current.id
        filter = ""
        isFocused = true
    }

    fun type(text: String) {
        if (isFilter) filter = text else navigator.changeQuery(text)
    }

    /** Searches for what was typed. Filters are applied while typing. */
    fun submit() {
        isFocused = false
        val query = text
        if (isFilter || query.isBlank() || host.openLink(query)) return
        navigator.open(Destination.SearchResults(query))
        host.remember(query)
    }

    /** Searches for a suggestion or a tag, whatever is shown. */
    fun search(query: String) {
        edit(query)
        submit()
    }

    /** Lets the user go on typing after [query]. */
    fun edit(query: String) {
        when (destination) {
            is Destination.Search,
            is Destination.SearchResults -> navigator.changeQuery(query)
            else -> navigator.open(Destination.Search(query))
        }
        isFocused = true
    }

    fun endTyping() {
        isFocused = false
        if (!isPartOfScreen) return
        type("")
        openedOn = null
    }

    /** Call whenever another screen is shown. Filters aren't kept. */
    fun onNavigated() {
        if (!isOpened) {
            openedOn = null
            filter = ""
        }
        if (!isShown) isFocused = false
    }

    fun save(): List<String> = listOfNotNull(openedOn?.toString(), filter)

    fun restore(saved: List<String>) {
        val (id, text) = saved.takeIf { it.size == 2 } ?: return
        openedOn = id.toIntOrNull()
        filter = text
    }
}
