package com.github.libretube.shared.ui.dialogs

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DialogsTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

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
}
