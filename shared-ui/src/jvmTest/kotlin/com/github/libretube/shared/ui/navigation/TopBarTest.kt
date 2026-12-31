package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.channels
import com.github.libretube.shared.ui.resources.delete_all_downloads
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_person
import com.github.libretube.shared.ui.resources.library
import com.github.libretube.shared.ui.resources.settings
import com.github.libretube.shared.ui.resources.watch_history
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TopBarTest {
    @get:Rule val compose = createComposeRule()

    private val navigator = Navigator(TubikTab.SUBSCRIPTIONS)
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
            { events += "back" },
            { search.open() },
            onNavigateBack = { events += "nav_back" },
        )

    private fun show(
        pin: ScreenPinState = ScreenPinState(),
        screen: TopBarScreen = TopBarScreen(Res.string.library),
        actions: TopBarActions = this.actions,
    ) = compose.setContent { TopBar(search, screen, pin, actions) }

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
    fun `a tab shows its name, and what was opened in it also an arrow`() {
        show()
        compose.onNodeWithText("Library").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithContentDescription("Settings").assertDoesNotExist()
    }

    @Test
    fun `the arrow leads out of what was opened`() {
        show(screen = TopBarScreen(Res.string.watch_history, isOpened = true))
        compose.onNodeWithText("Watch history").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("nav_back"), events)
    }

    @Test
    fun `what deletes everything is in a menu, other actions aren't`() {
        val offered =
            listOf(
                ScreenAction(Res.string.channels, Res.drawable.ic_person) { events += "channels" },
                ScreenAction(
                    Res.string.delete_all_downloads,
                    Res.drawable.ic_delete,
                    isInMenu = true,
                ) {
                    events += "delete"
                },
            )
        compose.setContent {
            // there is only room for icons on a phone
            Box(Modifier.requiredSize(400.dp, 700.dp)) {
                TopBar(
                    search,
                    TopBarScreen(Res.string.library, actions = offered),
                    ScreenPinState(),
                    actions,
                )
            }
        }
        compose.onNodeWithText("Channels").assertDoesNotExist()
        compose.onNodeWithContentDescription("Channels").performClick()
        compose.onNodeWithText("Delete all downloads").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete all downloads").performClick()
        assertEquals(listOf("channels", "delete"), events)
        compose.onNodeWithText("Delete all downloads").assertDoesNotExist()
    }

    @Test
    fun `wide windows name the actions`() {
        val action = ScreenAction(Res.string.channels, Res.drawable.ic_person) { events += "open" }
        show(screen = TopBarScreen(Res.string.library, actions = listOf(action)))
        compose.onNodeWithText("Channels").performClick()
        assertEquals(listOf("open"), events)
    }

    @Test
    fun `the Settings have no search`() {
        show(screen = TopBarScreen(Res.string.settings, hasSearch = false))
        compose.onNodeWithContentDescription("Search").assertDoesNotExist()
    }

    @Test
    fun `without tabs the Settings are in the top bar`() {
        show(actions = actions.copy(onSettings = { events += "settings" }))
        compose.onNodeWithContentDescription("Settings").performClick()
        assertEquals(listOf("settings"), events)
    }

    @Test
    fun `there are no tabs without internet`() {
        compose.setContent {
            TubikScaffold(TabBar(null, isShown = false) {}) { _, _ -> Text("content") }
        }
        compose.onNodeWithTag(TabBarTag).assertDoesNotExist()
        compose.onNodeWithText("content").assertIsDisplayed()
    }

    @Test
    fun `a tab shows how many new videos it has`() {
        val badges = mapOf(TubikTab.SUBSCRIPTIONS to 12, TubikTab.LIBRARY to 5000)
        compose.setContent {
            TubikScaffold(TabBar(TubikTab.LIBRARY, badges) {}) { _, _ -> }
        }
        compose.onNodeWithText("12", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("999+", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `phones have the Downloads in the Library, and wide windows as a tab`() {
        var width by mutableStateOf(400.dp)
        compose.setContent {
            Box(Modifier.requiredSize(width, 700.dp)) {
                TubikScaffold(TabBar(TubikTab.DOWNLOADS) { events += it.name }) { _, hasTab ->
                    Text("Downloads are a tab: $hasTab")
                }
            }
        }
        compose.onNodeWithText("Downloads are a tab: false").assertExists()
        compose.onNodeWithText("Downloads").assertDoesNotExist()
        compose.onNodeWithText("Library").assertIsSelected()
        listOf(700.dp, 1000.dp).forEach {
            width = it
            compose.waitForIdle()
            compose.onNodeWithText("Downloads are a tab: true").assertExists()
            compose.onNodeWithText("Downloads").assertIsSelected()
            compose.onNodeWithText("Settings").performClick()
        }
        assertEquals(listOf("SETTINGS", "SETTINGS"), events)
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
            Box(Modifier.size(960.dp, 80.dp)) {
                TopBar(search, TopBarScreen(), ScreenPinState(), actions)
            }
        }
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `wide scaffold toggles between collapsible sidebar and rail`() {
        val badges = mapOf(TubikTab.SUBSCRIPTIONS to 5)
        compose.setContent {
            Box(Modifier.size(1000.dp, 700.dp)) {
                TubikScaffold(TabBar(TubikTab.SUBSCRIPTIONS, badges) {}) { _, _ ->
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
