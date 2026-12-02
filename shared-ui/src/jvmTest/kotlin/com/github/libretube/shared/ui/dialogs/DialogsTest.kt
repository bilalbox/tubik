package com.github.libretube.shared.ui.dialogs

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.libretube.shared.ui.navigation.TabSettings
import com.github.libretube.shared.ui.navigation.TubikTab
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DialogsTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private var saved: TabSettings? = null

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun showTabs() = compose.setContent {
        TabsDialog(TabSettings.of("1,0,-3,2", 2), { saved = it }, { events += "dismiss" })
    }

    @Test
    fun `nothing is changed if only OK is clicked`() {
        showTabs()
        compose.onNodeWithText("OK", ignoreCase = true).performClick()
        assertEquals(TabSettings.of("1,0,-3,2", 2), saved)
    }

    @Test
    fun `tabs are shown, hidden and started with`() {
        showTabs()
        compose.onNodeWithContentDescription("Library: Show this tab").assertIsOn().performClick()
        compose
            .onNodeWithContentDescription("Downloads: Show this tab")
            .assertIsOff()
            .performClick()
        compose.onNodeWithContentDescription("Search: Show this tab").assertIsOn()
        compose.onNodeWithContentDescription("Search: Start with this tab").performClick()
        compose.onNodeWithText("OK", ignoreCase = true).performClick()
        assertEquals("1,0,3,-2", saved?.order)
        assertEquals(TubikTab.SEARCH, saved?.start)
    }

    @Test
    fun `nothing is saved if it is cancelled`() {
        showTabs()
        compose.onNodeWithContentDescription("Library: Show this tab").performClick()
        compose.onNodeWithText("Cancel", ignoreCase = true).performClick()
        assertNull(saved)
        assertEquals(listOf("dismiss"), events)
    }

    @Test
    fun `a screen reader can move tabs`() {
        showTabs()
        val rows =
            compose
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
                .fetchSemanticsNodes()
        val actions = rows.map { it.config[SemanticsActions.CustomActions] }
        assertEquals(listOf(1, 2, 2, 1), actions.map { it.size })
        compose.runOnIdle { actions[0].single().action() }
        compose.onNodeWithText("OK", ignoreCase = true).performClick()
        assertEquals("0,1,-3,2", saved?.order)
    }

    @Test
    fun `the restart is only done if it is confirmed`() {
        compose.setContent { RestartDialog({ events += "restart" }, { events += "dismiss" }) }
        compose.onNodeWithText("Cancel", ignoreCase = true).performClick()
        assertEquals(listOf("dismiss"), events)
        compose.onNodeWithText("OK", ignoreCase = true).performClick()
        assertEquals(listOf("dismiss", "dismiss", "restart"), events)
    }

    @Test
    fun `the error can be copied`() {
        compose.setContent {
            ErrorLogDialog("stack trace", { events += "copy" }, { events += "dismiss" })
        }
        assertEquals(1, compose.onAllNodesWithText("stack trace").fetchSemanticsNodes().size)
        compose.onNodeWithText("Copy", ignoreCase = true).performClick()
        assertEquals(listOf("copy", "dismiss"), events)
    }

    @Test
    fun `an app is chosen for a link`() {
        val apps = listOf("One", "Two").map { LinkApp(it.lowercase(), it, icon = null) }
        compose.setContent { LinkApps(apps, { events += it.id }) }
        compose.onNodeWithText("Two").performClick()
        assertEquals(listOf("two"), events)
    }

    @Test
    fun `the tab to start with is marked`() {
        showTabs()
        compose.onNodeWithContentDescription("Library: Start with this tab").assertIsSelected()
        val search =
            compose.onNodeWithContentDescription("Search: Start with this tab").fetchSemanticsNode()
        assertEquals(false, search.config.getOrNull(SemanticsProperties.Selected))
    }
}
