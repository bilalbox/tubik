package com.github.libretube.shared.ui.navigation

import com.github.libretube.enums.PlaylistType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val Playlist = Destination.Playlist("PL1", PlaylistType.PUBLIC)

class SearchBarStateTest {
    private val navigator = Navigator(TubikTab.LIBRARY)
    private val remembered = mutableListOf<String>()
    private val links = mutableListOf<String>()
    private val search =
        SearchBarState(
            navigator,
            object : SearchBarHost {
                override fun openLink(query: String): Boolean {
                    if (!query.startsWith("https")) return false
                    links += query
                    return true
                }

                override fun remember(query: String) {
                    remembered += query
                }
            },
        )
    private val shown
        get() = navigator.current.destination

    @Test
    fun `typing and submitting leads to the results, and Back to where it started`() {
        search.open()
        assertTrue(search.isShown && search.isTyping)
        search.type("planets")
        assertEquals(Destination.Search("planets"), shown)
        search.submit()
        assertEquals(Destination.SearchResults("planets"), shown)
        assertEquals(listOf("planets"), remembered)
        assertFalse(search.isTyping)
        assertEquals("planets", search.text)
        navigator.back()
        assertEquals(Destination.Library, shown)
        assertFalse(search.isShown)
    }

    @Test
    fun `changing the text leaves the results`() {
        search.search("planets")
        search.type("planet")
        assertEquals(Destination.Search("planet"), shown)
        navigator.back()
        assertEquals(Destination.SearchResults("planets"), shown)
        assertEquals("planets", search.text)
    }

    @Test
    fun `nothing is searched for without a text`() {
        search.open()
        search.type("  ")
        search.submit()
        assertEquals(Destination.Search("  "), shown)
        assertEquals(emptyList<String>(), remembered)
    }

    @Test
    fun `links are opened and not searched for`() {
        search.open()
        search.type("https://a.example")
        search.submit()
        assertEquals(listOf("https://a.example"), links)
        assertEquals(emptyList<String>(), remembered)
        assertEquals(Destination.Search("https://a.example"), shown)
    }

    @Test
    fun `a playlist is only filtered`() {
        navigator.open(Playlist)
        assertFalse(search.isShown)
        search.open()
        search.type("https://a.example")
        search.submit()
        assertEquals(Playlist, shown)
        assertEquals("https://a.example", search.text)
        assertEquals(emptyList<String>(), links + remembered)
        // the filter is in effect, so Back removes it before it leaves the playlist
        assertTrue(search.isTyping)
        search.endTyping()
        assertEquals("", search.text)
        assertFalse(search.isShown || search.isTyping)
        assertEquals(Playlist, shown)
    }

    @Test
    fun `a filter doesn't last`() {
        navigator.open(Playlist)
        search.open()
        search.type("a")
        navigator.open(Destination.Channel("UC1"))
        search.onNavigated()
        assertFalse(search.isShown || search.isFocused)
        navigator.back()
        search.onNavigated()
        assertFalse(search.isShown)
        assertEquals("", search.text)
    }

    @Test
    fun `a tag is searched for from any screen`() {
        listOf(Playlist, Destination.Downloads, Destination.Channel("UC1")).forEach {
            navigator.open(it)
            search.search("tag")
            assertEquals(Destination.SearchResults("tag"), shown)
            navigator.back()
            assertEquals(it, shown)
        }
    }

    @Test
    fun `the Search tab is cleared before it is left`() {
        navigator.select(TubikTab.SEARCH)
        assertFalse(search.isShown)
        search.open()
        assertEquals(Destination.Search(), shown)
        search.type("a")
        search.submit()
        navigator.back()
        assertEquals("a", search.text)
        assertTrue(search.isTyping)
        search.endTyping()
        assertFalse(search.isShown || search.isTyping)
        assertEquals(Destination.Search(), shown)
    }

    @Test
    fun `a filter survives that the activity is recreated`() {
        navigator.open(Playlist)
        search.open()
        search.type("a")
        val restored = Navigator(TubikTab.LIBRARY).apply { restore(navigator.save()) }
        val other =
            SearchBarState(
                restored,
                object : SearchBarHost {
                    override fun openLink(query: String) = false

                    override fun remember(query: String) = Unit
                },
            )
        other.restore(search.save())
        assertTrue(other.isShown)
        assertEquals("a", other.text)
        other.restore(emptyList())
        assertEquals("a", other.text)
    }
}
