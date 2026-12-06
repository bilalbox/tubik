package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val OverloadText = "Audio muted: device is too slow for Music Removal"
private const val UnavailableText = "Audio muted: Music Removal could not start"

@OptIn(ExperimentalCoroutinesApi::class)
class VideoControlsTest {
    @get:Rule val compose = createComposeRule()

    private val scope = TestScope(StandardTestDispatcher())
    private val events = mutableListOf<String>()
    private val shown = mutableListOf<Boolean>()
    private val locked = mutableListOf<Boolean>()
    private val controller =
        VideoControlsController(scope, ControlsListener({ shown += it }, { locked += it }))
    private var isAutomatic = false
    private val brightness =
        object : Brightness {
            override var value = 0.5f
                set(value) {
                    field = value
                    isAutomatic = false
                }

            override fun reset() {
                isAutomatic = true
            }
        }
    private val gestures =
        GestureFeedback(
            scope,
            VolumeSwipe({ true }, { 0.5f }, {}),
            BrightnessSwipe(brightness) { 2f },
        )
    private val host =
        object : VideoControlsHost {
            override fun run(action: VideoAction) {
                events += action.name
            }

            override fun seekTo(positionMillis: Long) {
                events += "seek $positionMillis"
            }

            override suspend fun preview(positionMillis: Long): ImageBitmap? = null
        }

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        controller.update { Playing }
        controller.enable(true)
    }

    private fun display() {
        compose.setContent {
            TubikTheme(true) {
                Box(Modifier.fillMaxSize().clickable { events += "below" }) {
                    VideoControls(VideoControlsUi(controller, gestures, null, host) { 10 })
                }
            }
        }
        settle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
    }

    private fun has(text: String) =
        compose
            .onAllNodes(hasText(text) or hasContentDescription(text))
            .fetchSemanticsNodes()
            .isNotEmpty()

    private fun click(label: String) {
        compose.onNodeWithContentDescription(label).performClick()
        settle()
    }

    @Test
    fun `controls hide by themselves`() {
        controller.show()
        scope.advanceTimeBy(1999)
        assertTrue(controller.isShown)
        controller.onTouched()
        scope.advanceTimeBy(1999)
        assertTrue(controller.isShown)
        scope.advanceTimeBy(2)
        assertFalse(controller.isShown)
        assertEquals(listOf(false, true, false).drop(1), shown.takeLast(2))
    }

    @Test
    fun `at the end of the video they stay`() {
        controller.show()
        controller.showPermanently()
        scope.advanceTimeBy(60_000)
        assertTrue(controller.isShown)
    }

    @Test
    fun `they can't be shown in the mini player or in picture-in-picture`() {
        controller.show()
        controller.enable(false)
        assertFalse(controller.isShown)
        controller.show()
        controller.toggle()
        controller.showPermanently()
        assertFalse(controller.isShown)
        gestures.volume.swipe(0f)
        controller.update { copy(isFastForward = true) }
        display()
        assertFalse(has("Pause"))
        assertFalse(has("Volume"))
        controller.enable(true)
        settle()
        assertTrue(has("Volume"))
    }

    @Test
    fun `a tap shows and hides them`() {
        controller.toggle()
        assertTrue(controller.isShown)
        controller.toggle()
        assertFalse(controller.isShown)
    }

    @Test
    fun `dragging keeps them`() {
        controller.show()
        controller.startOrMoveDrag(5000)
        scope.advanceTimeBy(60_000)
        assertTrue(controller.isShown)
        controller.endDrag(true, host::seekTo)
        assertEquals(listOf("seek 5000"), events)
        scope.advanceTimeBy(2001)
        assertFalse(controller.isShown)
    }

    @Test
    fun `a drag seeks once, within the video, and can be taken back`() {
        controller.startOrMoveDrag(5000)
        controller.startOrMoveDrag(-1)
        controller.endDrag(true, host::seekTo)
        controller.startOrMoveDrag(999_999)
        controller.update { copy(positionMillis = 11_000) }
        controller.endDrag(true, host::seekTo)
        assertEquals(listOf("seek 0", "seek 100000"), events)
        controller.startOrMoveDrag(5000)
        controller.endDrag(false, host::seekTo)
        controller.endDrag(true, host::seekTo)
        assertEquals(2, events.size)
        controller.startOrMoveDrag(5000)
        controller.update { copy(durationMillis = 7000) }
        controller.endDrag(true, host::seekTo)
        assertEquals(2, events.size)
    }

    @Test
    fun `locking leaves only the lock, and a tap can't hide it`() {
        controller.showPermanently()
        display()
        click("Lock player")
        assertEquals(listOf(true), locked)
        listOf("Pause", "Close", "Queue", "Options", "Screen Pin", "Fullscreen", "Rewind", "1:40")
            .forEach { assertFalse(it, has(it)) }
        controller.toggle()
        assertTrue(controller.isShown)
        click("Unlock player")
        assertEquals(listOf(true, false), locked)
        assertTrue(has("Pause"))
    }

    @Test
    fun `every button does what it says`() {
        controller.showPermanently()
        display()
        listOf("Close", "Autoplay", "Toggle SponsorBlock", "Queue", "Screen Pin", "Options")
            .forEach(::click)
        listOf("Rewind", "Pause", "Forward", "Fullscreen").forEach(::click)
        compose.onNodeWithText("Chapter").performClick()
        compose.onNodeWithText("1:40 (1:30)").performClick()
        click("Skip segment")
        assertEquals(
            listOf(
                "CLOSE",
                "AUTOPLAY",
                "SPONSOR_BLOCK",
                "QUEUE",
                "SCREEN_PIN",
                "OPTIONS",
                "REWIND",
                "TOGGLE_PLAYING",
                "FORWARD",
                "FULLSCREEN",
                "CHAPTERS",
                "TIME_LEFT",
                "SKIP_SEGMENT",
            ),
            events,
        )
    }

    @Test
    fun `touches next to the buttons reach what is below`() {
        controller.showPermanently()
        display()
        compose.onRoot().performTouchInput {
            down(Offset(width / 2f, height / 4f))
            up()
        }
        settle()
        assertEquals(listOf("below"), events)
    }

    @Test
    fun `the Screen Pin button follows Screen Pin`() {
        controller.showPermanently()
        display()
        assertTrue(has("Screen Pin"))
        controller.update { copy(screenPin = ScreenPinState.PINNED) }
        settle()
        assertTrue(has("Screen Pinned"))
        controller.update { copy(screenPin = ScreenPinState.HIDDEN) }
        settle()
        assertFalse(has("Screen Pin"))
        assertFalse(has("Screen Pinned"))
    }

    @Test
    fun `an Overload Mute is shown even while the controls are hidden`() {
        controller.update { copy(isMuted = true) }
        display()
        assertFalse(controller.isShown)
        assertTrue(has(OverloadText))
        controller.showPermanently()
        controller.toggleLock()
        settle()
        assertTrue(has(OverloadText))
        controller.update { copy(isMini = true) }
        settle()
        assertFalse(has(OverloadText))
        controller.update { copy(isMini = false, isInPictureInPicture = true) }
        settle()
        assertFalse(has(OverloadText))
        controller.update { copy(isInPictureInPicture = false, isMuted = false) }
        settle()
        assertFalse(has(OverloadText))
    }

    @Test
    fun `a Music Removal that could not start says so instead of too slow`() {
        controller.update { copy(isMuted = true, isMusicRemovalUnavailable = true) }
        display()
        assertTrue(has(UnavailableText))
        assertFalse(has(OverloadText))
        controller.update { copy(isMusicRemovalUnavailable = false) }
        settle()
        assertTrue(has(OverloadText))
        assertFalse(has(UnavailableText))
    }

    @Test
    fun `an Overload Mute is shown while the next video is loaded`() {
        controller.update { copy(isMuted = true, isLoading = false) }
        controller.enable(false)
        display()
        assertTrue(has(OverloadText))
    }

    @Test
    fun `optional buttons are only there if they do something`() {
        controller.update {
            copy(seekSeconds = null, sponsorBlock = null, chapter = null, canSkipSegment = false)
        }
        controller.showPermanently()
        display()
        listOf("Rewind", "Forward", "Toggle SponsorBlock", "Chapter", "Skip segment").forEach {
            assertFalse(it, has(it))
        }
    }

    @Test
    fun `a live video shows what is left and can go to its edge`() {
        controller.update { copy(isLive = true) }
        controller.showPermanently()
        display()
        assertTrue(has("-1:30"))
        compose.onNodeWithText("Live").performClick()
        assertEquals(listOf("LIVE_EDGE"), events)
    }

    private fun bar() =
        compose.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            // what is below would be merged with it
            useUnmergedTree = true,
        )

    @Test
    fun `a tap on the time bar doesn't seek`() {
        controller.showPermanently()
        display()
        bar().performTouchInput {
            down(Offset(width * 0.8f, height / 2f))
            up()
        }
        settle()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `dragging along the time bar seeks and far above it doesn't`() {
        controller.showPermanently()
        display()
        bar().performTouchInput {
            down(Offset(width * 0.2f, height / 2f))
            moveTo(Offset(width * 0.4f, height / 2f))
            moveTo(Offset(width * 0.5f, height / 2f))
            up()
        }
        settle()
        assertEquals(1, events.size)
        assertEquals(50_000f, events.single().removePrefix("seek ").toFloat(), 1000f)
        bar().performTouchInput {
            down(Offset(width * 0.2f, height / 2f))
            moveTo(Offset(width * 0.4f, height / 2f))
            moveTo(Offset(width * 0.4f, -500f))
            up()
        }
        settle()
        assertEquals(1, events.size)
        assertNull(controller.drag.position)
    }

    @Test
    fun `there is one button to skip a segment, shown or hidden or locked`() {
        display()
        val skip = hasText("Skip segment") or hasContentDescription("Skip segment")
        fun count() = compose.onAllNodes(skip).fetchSemanticsNodes().size
        assertEquals(1, count())
        controller.showPermanently()
        settle()
        assertEquals(1, count())
        controller.toggleLock()
        settle()
        assertEquals(1, count())
    }

    @Test
    fun `the time bar stays where it is while it is dragged`() {
        controller.showPermanently()
        display()
        val before = bar().fetchSemanticsNode().boundsInRoot
        controller.startOrMoveDrag(50_000)
        settle()
        assertTrue(has("0:50"))
        assertEquals(before, bar().fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun `the countdown ends with the next video`() {
        var ended = 0
        var hidden = 0
        controller.countdown.start({ hidden++ }) { ended++ }
        scope.runCurrent()
        assertEquals(5, controller.countdown.seconds)
        scope.advanceTimeBy(4001)
        assertEquals(1, controller.countdown.seconds)
        scope.advanceTimeBy(1000)
        assertNull(controller.countdown.seconds)
        assertEquals(1 to 1, hidden to ended)
        controller.countdown.playNow()
        controller.countdown.cancel()
        assertEquals(1 to 1, hidden to ended)
    }

    @Test
    fun `the countdown can be cancelled or cut short`() {
        var ended = 0
        controller.countdown.start({}) { ended++ }
        controller.countdown.cancel()
        scope.advanceTimeBy(60_000)
        assertEquals(0, ended)
        controller.countdown.start({}) { ended++ }
        scope.runCurrent()
        controller.countdown.playNow()
        scope.advanceTimeBy(60_000)
        assertEquals(1, ended)
    }

    @Test
    fun `the countdown has no buttons in picture-in-picture and isn't in the mini player`() {
        controller.countdown.start({}) {}
        scope.runCurrent()
        display()
        assertTrue(has("Playing next in 5"))
        assertTrue(has("Cancel"))
        controller.update { copy(isInPictureInPicture = true) }
        settle()
        assertTrue(has("Playing next in 5"))
        assertFalse(has("Cancel"))
        controller.update { copy(isInPictureInPicture = false, isMini = true) }
        settle()
        assertFalse(has("Playing next in 5"))
    }

    @Test
    fun `the brightness follows the finger and is left to the system below 0`() {
        gestures.brightness.swipe(20f)
        assertEquals(60, gestures.brightness.shown)
        assertEquals(0.6f, brightness.value)
        gestures.brightness.swipe(-1000f)
        assertEquals(0, gestures.brightness.shown)
        assertFalse(isAutomatic)
        gestures.brightness.swipe(-1f)
        assertTrue(isAutomatic)
        assertTrue(gestures.brightness.isAutomatic)
        gestures.brightness.swipe(4f)
        assertFalse(isAutomatic)
        assertEquals(2, gestures.brightness.shown)
        gestures.endSwipe()
        assertNull(gestures.brightness.shown)
    }

    @Test
    fun `a seek is shown for a moment`() {
        gestures.showSeek(forward = true)
        scope.advanceTimeBy(500)
        gestures.showSeek(forward = false)
        scope.advanceTimeBy(500)
        assertEquals(false, gestures.seeked)
        scope.advanceTimeBy(300)
        assertNull(gestures.seeked)
    }

    private companion object {
        val Playing =
            VideoControlsState(
                title = "Title",
                playAction = PlayAction.PAUSE,
                positionMillis = 10_000,
                durationMillis = 100_000,
                shortenedMillis = 90_000,
                chapter = "Chapter",
                seekSeconds = 10,
                sponsorBlock = true,
                screenPin = ScreenPinState.UNPINNED,
                canSkipSegment = true,
            )
    }
}
