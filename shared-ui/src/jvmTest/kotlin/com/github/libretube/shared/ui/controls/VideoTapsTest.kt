package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTapsTest : VideoGesturesFixture() {
    @Test
    fun `a tap shows and hides the controls, but only once it can't become a double tap`() {
        touch { tap(0.5f, 0.3f) }
        assertFalse(controller.isShown)
        settle()
        assertTrue(controller.isShown)
        touch { tap(0.5f, 0.3f) }
        settle()
        assertFalse(controller.isShown)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `tapping on after a double tap goes on seeking, but not for long`() {
        touch {
            tap(0.9f)
            advanceEventTime(100)
            tap(0.9f)
        }
        settle()
        repeat(2) {
            time += 600.milliseconds
            touch { tap(0.9f) }
            settle()
        }
        assertEquals(listOf("forward", "forward", "forward"), events)
        time += 701.milliseconds
        touch { tap(0.9f) }
        settle()
        assertEquals(3, events.size)
        assertTrue(controller.isShown)
    }

    @Test
    fun `seeking with double taps can be turned off`() {
        settings.doubleTapSeeks = false
        touch {
            tap(0.1f)
            advanceEventTime(100)
            tap(0.1f)
        }
        settle()
        assertEquals(emptyList<String>(), events)
        assertNull(feedback.seeked)
    }

    @Test
    fun `two taps far apart are no double tap`() {
        touch {
            tap(0.1f)
            advanceEventTime(100)
            tap(0.9f)
        }
        settle()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `a long press fast-forwards until the finger is gone`() {
        touch { down(at(0.5f)) }
        settle()
        assertEquals(listOf("fast true"), events)
        assertTrue(controller.state.isFastForward)
        touch {
            moveBy(Offset(0f, 200f))
            up()
        }
        settle()
        assertEquals(listOf("fast true", "fast false"), events)
        assertFalse(controller.state.isFastForward)
        assertFalse(controller.isShown)
    }

    @Test
    fun `a long press whose movement is taken over ends`() {
        touch { down(at(0.5f)) }
        settle()
        isTakenOver = true
        touch { moveBy(Offset(0f, 50f)) }
        settle()
        assertEquals(listOf("fast true", "fast false"), events)
    }

    @Test
    fun `a long press ends if gestures are turned off meanwhile`() {
        touch { down(at(0.5f)) }
        settle()
        controller.enable(false)
        settle()
        assertEquals(listOf("fast true", "fast false"), events)
    }

    @Test
    fun `fast-forwarding can be turned off`() {
        settings.longPressFastForwards = false
        touch { down(at(0.5f)) }
        settle()
        touch { up() }
        settle()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `the top is left to the system in landscape only`() {
        touch { tap(0.5f, 0.05f) }
        settle()
        assertTrue(controller.isShown)
        controller.hide()
        settings.isLandscape = true
        touch { tap(0.5f, 0.05f) }
        settle()
        assertFalse(controller.isShown)
    }

    @Test
    fun `a locked video only shows its lock`() {
        fullscreen()
        controller.toggleLock()
        touch {
            tap(0.9f, 0.6f)
            advanceEventTime(100)
            tap(0.9f, 0.6f)
        }
        settle()
        swipe(0.8f, 120f)
        pinch(100f, 200f)
        touch { down(at(0.5f)) }
        settle()
        touch { up() }
        assertEquals(emptyList<String>(), events)
        assertEquals(0.5f, volume)
        assertTrue(controller.isShown)
    }

    @Test
    fun `nothing is detected in the mini player and in picture-in-picture`() {
        controller.enable(false)
        settle()
        touch {
            tap(0.9f)
            advanceEventTime(100)
            tap(0.9f)
        }
        settle()
        fullscreen()
        swipe(0.8f, 120f)
        assertEquals(emptyList<String>(), events)
        assertEquals(0.5f, volume)
        assertFalse(controller.isShown)
    }

    @Test
    fun `a button isn't a tap on the video`() {
        controller.showPermanently()
        settle()
        compose.onNodeWithContentDescription("Queue").performClick()
        settle()
        assertEquals(listOf("QUEUE"), events)
        assertTrue(controller.isShown)
    }

    @Test
    fun `holding a button doesn't fast-forward`() {
        controller.showPermanently()
        settle()
        compose.onNodeWithContentDescription("Queue").performTouchInput { down(center) }
        settle()
        compose.onNodeWithContentDescription("Queue").performTouchInput { up() }
        settle()
        assertFalse("fast true" in events)
    }

    @Test
    fun `a screen reader can show the controls, which it can't tap`() {
        compose.onNode(hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertTrue(controller.isShown)
        controller.enable(false)
        settle()
        compose.onNode(hasClickAction()).assertDoesNotExist()
    }
}
