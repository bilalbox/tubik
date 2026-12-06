package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TopBarTest {
    @get:Rule val compose = createComposeRule()

    private val navigator = Navigator(TubikTab.SEARCH)
    private val search =
        SearchBarState(
            navigator,
            object : SearchBarHost {
                override fun openLink(query: String) = false

                override fun remember(query: String) = Unit
            },
        )
    private val events = mutableListOf<String>()
    private val actions =
        TopBarActions(
            { events += "pin" },
            { events += "settings" },
            { events += "about" },
            { events += "back" },
            { search.open() },
        )

    private fun show(pin: ScreenPinState = ScreenPinState()) = compose.setContent {
        TopBar(search, pin, actions)
    }

    @Test
    fun `the search is typed into and submitted`() {
        show()
        compose.onNodeWithContentDescription("Search").performClick()
        val field = compose.onNode(hasSetTextAction())
        field.assertIsFocused()
        field.performTextInput("planets")
        assertEquals(Destination.Search("planets"), navigator.current.destination)
        field.performImeAction()
        assertEquals(Destination.SearchResults("planets"), navigator.current.destination)
        field.assertIsNotFocused()
        // the first typing in the results opens the search, without losing the cursor
        field.performClick()
        field.performTextInput("x")
        compose.waitForIdle()
        field.assertIsFocused()
        assertEquals(true, navigator.current.destination is Destination.Search)
        compose.onNodeWithContentDescription("Clear search").performClick()
        assertEquals("", search.text)
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("back"), events)
    }

    @Test
    fun `the player can take the cursor away`() {
        show()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.runOnIdle { search.isFocused = false }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun `the Screen Pin is only offered if it is on`() {
        show()
        compose.onNodeWithContentDescription("Pin app", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("pin", true, true).assertDoesNotExist()
    }

    @Test
    fun `the Screen Pin shows whether the app is pinned`() {
        show(ScreenPinState(isEnabled = true, isPinned = true))
        compose.onNodeWithContentDescription("pinned", true, true).performClick()
        assertEquals(listOf("pin"), events)
    }

    @Test
    fun `Settings and About are in the menu`() {
        show()
        listOf("Settings", "About").forEach {
            compose.onNodeWithContentDescription("More options").performClick()
            compose.onNodeWithText(it).performClick()
        }
        assertEquals(listOf("settings", "about"), events)
    }

    @Test
    fun `canGoBack shows navigation icon when search is closed`() {
        compose.setContent {
            TopBar(
                search,
                ScreenPinState(),
                actions.copy(canGoBack = true, onNavigateBack = { events += "nav_back" }),
            )
        }
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("nav_back"), events)
    }

    @Test
    fun `there are no tabs if the user hid all`() {
        compose.setContent {
            TubikScaffold(TabBar(emptyList(), TubikTab.SEARCH) {}) { Text("content") }
        }
        compose.onNodeWithTag(TabBarTag).assertDoesNotExist()
        compose.onNodeWithText("content").assertIsDisplayed()
    }

    @Test
    fun `a tab shows how many new videos it has`() {
        val badges = mapOf(TubikTab.SUBSCRIPTIONS to 12, TubikTab.LIBRARY to 5000)
        compose.setContent {
            TubikScaffold(TabBar(TubikTab.entries, TubikTab.SEARCH, badges) {}) {}
        }
        compose.onNodeWithText("12", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("999+", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `without internet there are only the Downloads and another try`() {
        compose.setContent { NoInternetScreen({ events += "retry" }, { events += "downloads" }) }
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("Downloads").performClick()
        assertEquals(listOf("retry", "downloads"), events)
    }

    @Test
    fun `wide top bar shows search pill that opens search`() {
        compose.setContent {
            Box(Modifier.size(960.dp, 80.dp)) { TopBar(search, ScreenPinState(), actions) }
        }
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `wide scaffold toggles between collapsible sidebar and rail`() {
        val badges = mapOf(TubikTab.SUBSCRIPTIONS to 5)
        compose.setContent {
            Box(Modifier.size(1000.dp, 700.dp)) {
                TubikScaffold(TabBar(TubikTab.entries, TubikTab.SUBSCRIPTIONS, badges) {}) {
                    Text("content")
                }
            }
        }
        compose.onNodeWithContentDescription("Collapse sidebar").performClick()
        compose.onNodeWithContentDescription("Expand sidebar").assertIsDisplayed()
        compose.onNodeWithContentDescription("Expand sidebar").performClick()
        compose.onNodeWithContentDescription("Collapse sidebar").assertIsDisplayed()
        compose.onNodeWithText("5", useUnmergedTree = true).assertExists()
    }
}
