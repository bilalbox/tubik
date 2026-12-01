package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSwipesTest : VideoGesturesFixture() {
    @Test
    fun `double taps seek at the sides and play or pause in the center`() {
        listOf(0.34f, 0.36f, 0.64f, 0.66f).forEach {
            touch {
                tap(it)
                advanceEventTime(100)
                tap(it)
            }
            settle()
            time += 5000.milliseconds
        }
        assertEquals(listOf("rewind", "toggle", "toggle", "forward"), events)
        assertFalse(controller.isShown)
    }

    @Test
    fun `side swipes change the brightness and the volume in full screen only`() {
        swipe(0.2f, -120f)
        swipe(0.8f, 120f)
        assertEquals(0.5f, brightness.value)
        assertEquals(0.5f, volume)
        controller.update { copy(isFullscreen = true) }
        swipe(0.2f, -120f)
        swipe(0.8f, 120f)
        assertTrue(brightness.value > 0.6f)
        assertTrue(volume < 0.4f)
        assertNull(feedback.volume.shown)
        assertNull(feedback.brightness.shown)
    }

    @Test
    fun `swiping hides the controls`() {
        fullscreen()
        controller.showPermanently()
        swipe(0.2f, -120f, y = 0.3f)
        assertFalse(controller.isShown)
    }

    @Test
    fun `swiping up anywhere enters full screen and down in the center leaves it`() {
        gestures.fullscreen.threshold = 100f
        swipe(0.5f, 200f)
        assertEquals(emptyList<String>(), events)
        swipe(0.2f, -200f)
        assertEquals(listOf("fullscreen"), events)
        swipe(0.5f, -200f)
        assertEquals(1, events.size)
        swipe(0.5f, 200f)
        assertEquals(listOf("fullscreen", "fullscreen"), events)
        assertEquals(1f, gestures.fullscreen.scale)
    }

    @Test
    fun `the video grows meanwhile, and shrinks back if that was too little`() {
        gestures.fullscreen.threshold = 1000f
        swipe(0.5f, -200f, release = false)
        assertTrue(gestures.fullscreen.scale > 1f)
        touch { up() }
        assertEquals(1f, gestures.fullscreen.scale)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `without level swipes the sides leave full screen`() {
        fullscreen()
        gestures.fullscreen.threshold = 100f
        settings.swipesChangeLevels = false
        swipe(0.2f, 200f)
        assertEquals(listOf("fullscreen"), events)
        assertEquals(0.5f, brightness.value)
    }

    @Test
    fun `full screen swipes can be turned off`() {
        gestures.fullscreen.threshold = 100f
        settings.swipesChangeFullscreen = false
        swipe(0.5f, -200f)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `swipes from the border are for the system`() {
        fullscreen()
        touch {
            down(Offset(width - 80f, height / 2f))
            repeat(20) { moveBy(Offset(0f, 6f)) }
            up()
        }
        assertEquals(0.5f, volume)
    }

    @Test
    fun `horizontal swipes do nothing`() {
        fullscreen()
        touch {
            down(at(0.8f))
            repeat(20) { moveBy(Offset(-10f, 3f)) }
            up()
        }
        settle()
        assertEquals(0.5f, volume)
        assertFalse(controller.isShown)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `pinching fills the screen or not, and is nothing else`() {
        pinch(100f, 200f)
        pinch(200f, 100f)
        pinch(100f, 110f)
        assertEquals(listOf("zoom true", "zoom false"), events)
        assertFalse(controller.isShown)
        settings.pinches = false
        pinch(100f, 200f)
        assertEquals(2, events.size)
    }

    @Test
    fun `a pinch ends the swipe it began as`() {
        fullscreen()
        touch {
            down(0, at(0.8f))
            repeat(10) { moveBy(0, Offset(0f, 10f)) }
        }
        val before = volume
        assertTrue(before < 0.5f)
        touch { down(1, at(0.2f)) }
        assertNull(feedback.volume.shown)
        touch {
            repeat(5) { moveBy(0, Offset(0f, 20f)) }
            up(0)
            up(1)
        }
        assertEquals(before, volume)
    }

    @Test
    fun `a long press isn't a tap, nor does it swipe`() {
        touch { down(at(0.5f)) }
        settle()
        touch { up() }
        settle()
        assertFalse(controller.isShown)
        fullscreen()
        touch { down(at(0.8f)) }
        settle()
        touch {
            repeat(20) { moveBy(Offset(0f, 6f)) }
            up()
        }
        assertEquals(0.5f, volume)
        assertEquals(listOf("fast true", "fast false", "fast true", "fast false"), events)
    }

    @Test
    fun `swiping into full screen hides the controls`() {
        controller.showPermanently()
        gestures.fullscreen.threshold = 1000f
        swipe(0.4f, -100f, y = 0.7f)
        assertFalse(controller.isShown)
    }

    @Test
    fun `movements are never claimed, so that the player can be minimized`() {
        fullscreen()
        movesClaimed = 0
        swipe(0.5f, 200f)
        swipe(0.8f, 200f)
        pinch(100f, 200f)
        assertEquals(0, movesClaimed)
    }
}
