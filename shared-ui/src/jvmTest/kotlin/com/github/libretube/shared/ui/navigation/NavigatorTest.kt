package com.github.libretube.shared.ui.navigation

import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.settings.SettingsDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val Results = Destination.SearchResults("a")
private val Channel = Destination.Channel("UC1")

class NavigatorTest {
    private val navigator = Navigator(TubikTab.SUBSCRIPTIONS)
    private val shown
        get() = navigator.current.destination

    @Test
    fun `back leads through the tab, then to the first tab, then out`() {
        navigator.select(TubikTab.LIBRARY)
        navigator.open(Destination.WatchHistory)
        navigator.open(Channel)
        listOf(Destination.WatchHistory, Destination.Library, Destination.Subscriptions).forEach {
            assertTrue(navigator.canGoBack)
            assertTrue(navigator.back())
            assertEquals(it, shown)
        }
        assertFalse(navigator.canGoBack)
        assertFalse(navigator.back())
        assertEquals(Destination.Subscriptions, shown)
    }

    @Test
    fun `every tab keeps what was opened in it`() {
        navigator.open(Channel)
        val entry = navigator.current
        assertFalse(navigator.select(TubikTab.LIBRARY))
        assertEquals(Destination.Library, shown)
        assertTrue(entry in navigator.entries)
        assertFalse(navigator.select(TubikTab.SUBSCRIPTIONS))
        assertEquals(entry, navigator.current)
    }

    @Test
    fun `selecting the shown tab leads to its first screen, and then to its top`() {
        navigator.open(Channel)
        assertFalse(navigator.select(TubikTab.SUBSCRIPTIONS))
        assertEquals(Destination.Subscriptions, shown)
        assertTrue(navigator.select(TubikTab.SUBSCRIPTIONS))
    }

    @Test
    fun `the same screen isn't opened on itself, but again later`() {
        navigator.open(Channel)
        val first = navigator.current
        navigator.open(Channel)
        assertEquals(first, navigator.current)
        navigator.open(Results)
        navigator.open(Channel)
        assertEquals(4, navigator.entries.size)
        assertFalse(first.id == navigator.current.id)
    }

    @Test
    fun `back from the results skips the search that led to them`() {
        navigator.open(Channel)
        navigator.openSearch()
        navigator.changeQuery("a")
        assertEquals(Destination.Search("a"), shown)
        navigator.open(Results)
        navigator.open(Destination.SearchResults("corrected"))
        navigator.back()
        assertEquals(Channel, shown)
    }

    @Test
    fun `back from a screen that was found leads to the results`() {
        navigator.openSearch()
        navigator.open(Results)
        navigator.open(Channel)
        navigator.back()
        assertEquals(Results, shown)
    }

    @Test
    fun `results without a search are left like any other screen`() {
        navigator.open(Channel)
        navigator.open(Results)
        navigator.back()
        assertEquals(Channel, shown)
    }

    @Test
    fun `typing leaves the results only if it changes their query`() {
        navigator.openSearch()
        navigator.open(Results)
        navigator.changeQuery("a")
        assertEquals(Results, shown)
        navigator.changeQuery("ab")
        assertEquals(Destination.Search("ab"), shown)
        val id = navigator.current.id
        navigator.changeQuery("abc")
        assertEquals(NavEntry(id, Destination.Search("abc")), navigator.current)
        navigator.back()
        assertEquals(Results, shown)
    }

    @Test
    fun `typing in a playlist or the downloads filters them`() {
        val playlist = Destination.Playlist("PL1", PlaylistType.PUBLIC)
        listOf(playlist, Destination.Downloads).forEach {
            navigator.open(it)
            navigator.changeQuery("a")
            assertEquals(it, shown)
        }
    }

    @Test
    fun `the search opens once`() {
        navigator.openSearch()
        navigator.changeQuery("a")
        navigator.openSearch()
        assertEquals(Destination.Search("a"), shown)
    }

    @Test
    fun `an entered link leaves no search behind`() {
        navigator.open(Channel)
        navigator.openSearch()
        navigator.changeQuery("https://a.example")
        navigator.leaveSearch()
        assertEquals(Channel, shown)
    }

    @Test
    fun `the Settings are left for the tab they were selected on`() {
        navigator.select(TubikTab.LIBRARY)
        navigator.open(Channel)
        navigator.select(TubikTab.SETTINGS)
        navigator.open(Destination.Settings(SettingsDestination.PLAYER))
        navigator.leaveSettings()
        assertEquals(Channel, shown)
        // also if they were opened on another screen
        navigator.open(Destination.Settings())
        navigator.open(Destination.Settings(SettingsDestination.PLAYER))
        navigator.leaveSettings()
        assertEquals(Channel, shown)
        navigator.leaveSettings()
        assertEquals(Channel, shown)
    }

    @Test
    fun `Back from restored Settings leads to a tab that exists`() {
        navigator.select(TubikTab.SETTINGS)
        val restored = Navigator(TubikTab.LIBRARY).apply { restore(navigator.save()) }
        restored.leaveSettings()
        assertEquals(Destination.Library, restored.current.destination)
    }

    @Test
    fun `switching between pages of the Settings leaves one way back`() {
        navigator.select(TubikTab.SETTINGS)
        listOf(SettingsDestination.SAFETY, SettingsDestination.CHANNEL_RULES).forEach {
            navigator.open(Destination.Settings(it))
        }
        navigator.switchSettings(SettingsDestination.PLAYER)
        navigator.switchSettings(SettingsDestination.HISTORY)
        assertEquals(Destination.Settings(SettingsDestination.HISTORY), shown)
        navigator.back()
        assertEquals(Destination.Settings(), shown)
        navigator.switchSettings(SettingsDestination.MAIN)
        assertEquals(Destination.Settings(), shown)
        assertTrue(navigator.isAtFirstScreen)
    }

    private val all =
        listOf(
            Destination.Search("a, b"),
            Destination.SearchResults(""),
            Destination.Subscriptions,
            Destination.Library,
            Destination.Downloads,
            Destination.WatchHistory,
            Destination.Settings(),
            Destination.Settings(SettingsDestination.PLAYER),
            Channel,
            Destination.NamedChannel("@name"),
            Destination.Playlist("1", PlaylistType.PRIVATE),
            Destination.Playlist("PL1", PlaylistType.PUBLIC),
        )

    @Test
    fun `everything that was open is restored`() {
        navigator.open(Channel)
        navigator.select(TubikTab.LIBRARY)
        all.forEach(navigator::open)
        val restored = Navigator(TubikTab.SUBSCRIPTIONS).apply { restore(navigator.save()) }
        assertEquals(navigator.tab, restored.tab)
        assertEquals(navigator.entries, restored.entries)
        restored.open(Channel)
        assertEquals(restored.entries.size, restored.entries.distinctBy { it.id }.size)
    }

    @Test
    fun `back still leads out after the first tab was changed`() {
        val restored = Navigator(TubikTab.LIBRARY).apply { restore(navigator.save()) }
        assertEquals(Destination.Subscriptions, restored.current.destination)
        assertTrue(restored.back())
        assertEquals(Destination.Library, restored.current.destination)
        assertFalse(restored.back())
    }

    @Test
    fun `what can't be read is ignored`() {
        val valid = listOf("LIBRARY", "1", "library")
        listOf(
                emptyList(),
                listOf(listOf("LIBRARY")),
                listOf(listOf("HOME"), listOf("HOME", "1", "library")),
                listOf(listOf("LIBRARY"), listOf("LIBRARY", "x", "library")),
                listOf(listOf("LIBRARY"), valid, listOf("LIBRARY", "2", "trending")),
                listOf(listOf("LIBRARY"), valid, listOf("LIBRARY", "2", "channel")),
                listOf(listOf("LIBRARY"), valid, listOf("LIBRARY", "2", "playlist", "a", "x")),
                listOf(listOf("LIBRARY"), valid, valid),
                // the tab that older versions had
                listOf(listOf("SEARCH"), listOf("SEARCH", "1", "search", "")),
                listOf(listOf("LIBRARY"), valid, listOf("LIBRARY", "2", "settings", "TRENDING")),
            )
            .forEach {
                val before = navigator.save()
                navigator.restore(it)
                assertEquals(it.toString(), before, navigator.save())
            }
    }
}
