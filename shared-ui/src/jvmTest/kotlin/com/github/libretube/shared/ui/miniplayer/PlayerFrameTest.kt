package com.github.libretube.shared.ui.miniplayer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.github.libretube.shared.ui.audio.PlayAction
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PlayerFrameTest {
    @get:Rule val compose = createComposeRule()

    private val position = PlayerPosition()
    private val settled = mutableListOf<Boolean>()
    private val moved = mutableListOf<Float>()
    private val events = mutableListOf<String>()
    private val host =
        object : PlayerFrameHost {
            override fun onMoved(progress: Float) {
                moved += progress
            }

            override fun onSettled(isMini: Boolean) {
                settled += isMini
            }

            override fun onClosed() {
                events += "close"
            }
        }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun show(isMuted: Boolean = false) {
        compose.setContent {
            Box(Modifier.size(300.dp, 600.dp)) {
                Text("behind", Modifier.fillMaxSize().clickable { events += "behind" })
                PlayerFrame(
                    position,
                    host,
                    80.dp,
                    { Text("full", Modifier.fillMaxSize()) },
                    {
                        MiniPlayer(
                            MiniPlayerState("title", PlayAction.PAUSE, isMuted),
                            { events += "pause" },
                            { events += "close" },
                            Modifier.testTag("mini"),
                        ) {}
                    },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun exists(text: String) =
        compose.onNodeWithText(text).let { runCatching { it.assertExists() }.isSuccess }

    private fun swipe(by: Float) {
        val bounds = compose.onNodeWithTag("mini", useUnmergedTree = true).getBoundsInRoot()
        // not relative to the mini player, as that moves
        compose.onRoot().performTouchInput {
            val start = Offset(150.dp.toPx(), (bounds.top + bounds.height / 2).toPx())
            swipe(start, start + Offset(0f, by), durationMillis = 200)
        }
        compose.waitForIdle()
    }

    @Test
    fun `only what can be seen exists`() {
        show()
        assertTrue(exists("title") && !exists("full"))
        position.maximize()
        compose.waitForIdle()
        assertTrue(!exists("title") && exists("full"))
        position.minimize()
        compose.waitForIdle()
        assertTrue(exists("title") && !exists("full"))
        assertEquals(listOf(true, false, true), settled)
        assertEquals(1f, moved.last())
        assertTrue(0f in moved && moved.any { it in 0.1f..0.9f })
    }

    @Test
    fun `the mini player is above what it must not cover`() {
        show()
        val bounds = compose.onNodeWithTag("mini", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(520.dp, bounds.bottom)
    }

    @Test
    fun `a click next to the mini player reaches what is behind it, but not behind the full one`() {
        show()
        compose.onRoot().performTouchInput {
            down(Offset(150f, 200f))
            up()
        }
        assertEquals(listOf("behind"), events)
        position.maximize()
        compose.waitForIdle()
        compose.onRoot().performTouchInput {
            down(Offset(150f, 200f))
            up()
        }
        assertEquals(listOf("behind"), events)
    }

    @Test
    fun `a click on the mini player opens it, and one on its buttons doesn't`() {
        show()
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(listOf("pause", "close"), events)
        assertTrue(position.isMini)
        compose.onNodeWithText("title").performClick()
        assertFalse(position.isMini)
    }

    @Test
    fun `it is swiped up to open and down to close`() {
        show()
        swipe(-40f)
        assertTrue(position.isMini)
        swipe(-440f)
        assertFalse(position.isMini)
        assertEquals(emptyList<String>(), events)
        position.minimize()
        compose.waitForIdle()
        swipe(40f)
        assertEquals(emptyList<String>(), events)
        assertTrue(position.isMini)
        swipe(150f)
        assertEquals(listOf("close"), events)
    }

    @Test
    fun `it follows the finger`() {
        show()
        compose.onRoot().performTouchInput {
            down(Offset(150f, 500f))
            // beyond what is still a click
            moveBy(Offset(0f, -30f))
        }
        compose.waitForIdle()
        val started = compose.onNodeWithTag("mini", true).getBoundsInRoot().top
        repeat(10) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, -20f)) }
            compose.waitForIdle()
        }
        val moved = started - compose.onNodeWithTag("mini", true).getBoundsInRoot().top
        assertEquals(200f, moved.value, 5f)
        compose.onRoot().performTouchInput { up() }
    }

    @Test
    fun `the Back gesture moves it, and it returns if that is cancelled`() {
        position.place(mini = false)
        show()
        position.hold(0.4f)
        compose.waitForIdle()
        assertEquals(0.4f, position.progress)
        assertEquals(listOf(false), settled)
        position.maximize()
        compose.waitForIdle()
        assertEquals(0f, position.progress)
        assertEquals(listOf(false, false), settled)
    }

    @Test
    fun `an Overload Mute is told, also in the mini player`() {
        show(isMuted = true)
        compose
            .onNodeWithContentDescription("Audio muted: device is too slow for Music Removal")
            .assertIsDisplayed()
    }
}
