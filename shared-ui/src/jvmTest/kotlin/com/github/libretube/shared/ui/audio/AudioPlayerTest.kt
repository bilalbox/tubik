package com.github.libretube.shared.ui.audio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val OverloadText = "Audio muted: device is too slow for Music Removal"

class AudioPlayerTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val controller = AudioPlayerController()
    private var isSwipeOn = true
    private var deviceVolume = 0.5f
    private val volume = VolumeSwipe({ isSwipeOn }, { deviceVolume }, { deviceVolume = it })
    private val host =
        object : AudioPlayerHost {
            override fun togglePlaying() = add("toggle")

            override fun seekTo(positionMillis: Long) = add("seek $positionMillis")

            override fun seek(forward: Boolean) = add(if (forward) "forward" else "rewind")

            override fun skip(next: Boolean) = add(if (next) "next" else "previous")

            override fun changePlaysNext(playsNext: Boolean) = add("autoplay $playsNext")

            override fun open(destination: AudioPlayerDestination) = add(destination.name)

            override fun copy(text: String) = add("copy $text")
        }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun add(event: String) {
        events += event
    }

    private fun show(state: AudioPlayerState = Playing) {
        controller.update { state }
        compose.setContent {
            TubikTheme(false) { AudioPlayer(AudioPlayerUi(controller, volume, host), false) }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private fun slider() =
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

    @Test
    fun `every button does what it says`() {
        show()
        listOf("Minimize", "Queue", "Chapters", "Playback speed", "Sleep timer", "Video", "Options")
            .forEach { compose.onNodeWithContentDescription(it).performClick() }
        listOf("Previous video", "Rewind", "Pause", "Forward", "Next video").forEach {
            compose.onNodeWithContentDescription(it).performClick()
        }
        compose.onNodeWithText("Autoplay").assertIsNotSelected().performClick()
        compose.onNodeWithText("Uploader").performClick()
        compose.onNodeWithText("Title").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(
            listOf(
                "MINI_PLAYER",
                "QUEUE",
                "CHAPTERS",
                "SPEED",
                "SLEEP_TIMER",
                "VIDEO",
                "OPTIONS",
                "previous",
                "rewind",
                "toggle",
                "forward",
                "next",
                "autoplay true",
                "CHANNEL",
                "copy Title",
            ),
            events,
        )
    }

    @Test
    fun `an Overload Mute is shown as long as there is one`() {
        show()
        assertEquals(0, count(OverloadText))
        controller.update { copy(isMuted = true) }
        compose.waitForIdle()
        assertEquals(1, count(OverloadText))
        controller.update { copy(isMuted = false) }
        compose.waitForIdle()
        assertEquals(0, count(OverloadText))
    }

    @Test
    fun `chapters can only be opened if there are some`() {
        show(Playing.copy(hasChapters = false))
        compose.onNodeWithContentDescription("Chapters").assertDoesNotExist()
    }

    @Test
    fun `the player is sought once, when dragging ends`() {
        show()
        slider().performSemanticsAction(SemanticsActions.SetProgress) {
            it(50_000f)
        }
        compose.waitForIdle()
        assertEquals(listOf("seek 50000"), events)
        assertEquals(50_000L, controller.shownPosition)
    }

    @Test
    fun `playback doesn't move what is being dragged`() {
        controller.update { Playing }
        controller.drag(30_000)
        controller.drag(40_000)
        controller.update { copy(positionMillis = 11_000) }
        assertEquals(40_000L, controller.shownPosition)
        assertEquals(emptyList<String>(), events)
        controller.endDrag(host::seekTo)
        assertEquals(listOf("seek 40000"), events)
        // and it doesn't jump back until the player got there
        assertEquals(40_000L, controller.shownPosition)
        controller.update { copy(positionMillis = 41_000) }
        assertEquals(41_000L, controller.shownPosition)
    }

    @Test
    fun `dragging can't leave the video or reach the next one`() {
        controller.update { Playing }
        controller.drag(500_000)
        controller.endDrag(host::seekTo)
        controller.drag(-5)
        controller.endDrag(host::seekTo)
        assertEquals(listOf("seek 100000", "seek 0"), events)
        controller.drag(50_000)
        controller.update { copy(durationMillis = 20_000, positionMillis = 0) }
        assertNull(controller.dragged)
        controller.endDrag(host::seekTo)
        assertEquals(2, events.size)
    }

    @Test
    fun `without a duration there is nothing to seek`() {
        show(Playing.copy(durationMillis = 0))
        val range = SemanticsProperties.ProgressBarRangeInfo
        val info: ProgressBarRangeInfo = slider().fetchSemanticsNode().config[range]
        assertEquals(0f, info.current)
        assertEquals(0, count("0:10") + count("0:00"))
        controller.drag(5)
        controller.endDrag(host::seekTo)
        assertEquals(emptyList<String>(), events)
    }

    /** In the middle of the picture. */
    private fun touch(action: androidx.compose.ui.test.TouchInjectionScope.(Offset) -> Unit) {
        compose.onRoot().performTouchInput { action(Offset(width / 2f, height / 4f)) }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
    }

    @Test
    fun `a tap on the picture plays or pauses and a long press shows options`() {
        show()
        touch {
            down(it)
            up()
        }
        assertEquals(listOf("toggle"), events)
        touch { longClick(it) }
        assertEquals(listOf("toggle", "OPTIONS"), events)
    }

    @Test
    fun `swiping the picture changes the volume only`() {
        show()
        touch {
            down(it)
            repeat(10) { moveBy(Offset(0f, -10f)) }
        }
        assertEquals(volume.shown!! / 100f, deviceVolume)
        assertEquals(true, deviceVolume > 0.6f)
        touch { up() }
        assertNull(volume.shown)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `the volume follows the finger and stays in its range`() {
        volume.swipe(7f)
        assertEquals(52, volume.shown)
        // what was too little for a step isn't lost
        volume.swipe(2f)
        assertEquals(53, volume.shown)
        volume.swipe(-1000f)
        assertEquals(0f, deviceVolume)
        volume.swipe(5000f)
        assertEquals(1f, deviceVolume)
        volume.end()
        deviceVolume = 0.2f
        volume.swipe(0f)
        assertEquals(20, volume.shown)
    }

    @Test
    fun `the volume isn't changed if that is turned off`() {
        isSwipeOn = false
        volume.swipe(300f)
        assertNull(volume.shown)
        assertEquals(0.5f, deviceVolume)
    }

    private companion object {
        val Playing =
            AudioPlayerState(
                title = "Title",
                uploader = "Uploader",
                playAction = PlayAction.PAUSE,
                positionMillis = 10_000,
                durationMillis = 100_000,
                hasChapters = true,
            )
    }
}
