package com.github.libretube.shared.ui.about

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AboutScreenTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val host =
        object : AboutHost {
            override val version = "1.0 (1)"
            override val deviceInfo = "A device"

            override fun license() = AnnotatedString("The license")

            override fun openLink(url: String) = add("open $url")

            override fun copyLink(url: String) = add("copy link $url")

            override fun copy(text: String) = add("copy $text")

            override fun share(url: String) = add("share $url")

            override fun goBack() = add("back")
        }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun add(event: String) {
        events += event
    }

    private fun show() {
        compose.setContent { AboutScreen(host) }
        compose.waitForIdle()
    }

    @Test
    fun `cards open Tubik's own links only`() {
        show()
        listOf("Website", "GitHub", "Privacy policy").forEach {
            compose.onNodeWithText(it, ignoreCase = true).performClick()
        }
        val links =
            listOf(
                "https://tubik.23p.dev",
                "https://github.com/bilalbox/tubik",
                "https://tubik.23p.dev/privacy",
            )
        assertEquals(links.map { "open $it" }, events)
        listOf("libretube", "piped", "weblate").forEach { name ->
            assertFalse(events.any { name in it.lowercase() })
        }
    }

    @Test
    fun `a long press copies the link and offers to open it`() {
        show()
        compose
            .onNodeWithText("Website", ignoreCase = true)
            .performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        assertEquals(listOf("copy link https://tubik.23p.dev"), events)
        compose.onNodeWithText("Open").performClick()
        compose.waitForIdle()
        assertEquals("open https://tubik.23p.dev", events.last())
    }

    @Test
    fun `the license and the device are shown here`() {
        show()
        compose.onNodeWithText("License", ignoreCase = true).performClick()
        compose.onNodeWithText("The license").assertExists()
        compose.onNodeWithText("OK", ignoreCase = true).performClick()
        compose.onNodeWithText("The license").assertDoesNotExist()
        compose.onNodeWithText("Device info", ignoreCase = true).performClick()
        compose.onNodeWithText("Copy", ignoreCase = true).performClick()
        assertEquals(listOf("copy A device"), events)
    }

    @Test
    fun `the version is copied, and Back goes back`() {
        show()
        compose.onNodeWithText("1.0 (1)").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("copy 1.0 (1)", "back"), events)
    }

    private val window = Size(100f, 200f)
    private val image = Size(50f, 50f)

    @Test
    fun `an image isn't moved before it is zoomed`() =
        assertEquals(Zoom(), Zoom().change(window, image, Offset.Zero, Offset(30f, 30f), 1f))

    @Test
    fun `an image is zoomed up to four times, and never smaller than the window`() {
        val large = Zoom().change(window, image, Offset.Zero, Offset.Zero, 10f)
        assertEquals(4f, large.scale)
        assertEquals(Zoom(), large.change(window, image, Offset.Zero, Offset.Zero, 0.01f))
    }

    @Test
    fun `a zoomed image is moved to its edges, and not beyond`() {
        // 100 wide and high in the window, and so 400 after zooming
        val large = Zoom().change(window, image, Offset.Zero, Offset.Zero, 4f)
        val moved = large.change(window, image, Offset.Zero, Offset(1000f, -1000f), 1f)
        assertEquals(Offset(150f, -100f), moved.offset)
    }

    @Test
    fun `what is under the fingers stays there`() {
        val zoomed = Zoom().change(Size(100f, 100f), image, Offset(20f, 10f), Offset.Zero, 2f)
        assertEquals(Offset(-20f, -10f), zoomed.offset)
    }
}
