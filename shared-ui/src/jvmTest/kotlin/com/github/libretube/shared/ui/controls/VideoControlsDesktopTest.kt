package com.github.libretube.shared.ui.controls

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performMouseInput
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideoControlsDesktopTest {
    @get:Rule val compose = createComposeRule()

    private val scope = TestScope(StandardTestDispatcher())
    private val events = mutableListOf<String>()
    private val controller = VideoControlsController(scope)
    private val brightness =
        object : Brightness {
            override var value = 0.5f

            override fun reset() = Unit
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
        controller.update {
            VideoControlsState(
                title = "Title",
                playAction = PlayAction.PAUSE,
                positionMillis = 10_000,
                durationMillis = 100_000,
            )
        }
        controller.enable(true)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a mouse click on the time bar seeks`() {
        controller.showPermanently()
        compose.setContent {
            TubikTheme(true) {
                VideoControls(VideoControlsUi(controller, gestures, null, host) { 10 })
            }
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()

        compose
            .onNode(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
                useUnmergedTree = true,
            )
            .performMouseInput { click(Offset(width * 0.8f, height / 2f)) }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()

        assertEquals(1, events.size)
        assertEquals(80_000f, events.single().removePrefix("seek ").toFloat(), 2000f)
    }

    @Test
    fun `position updates do not mutate state and keepShown pauses auto-hide`() {
        val before = controller.state
        controller.update { copy(positionMillis = 42_000) }
        assertTrue(controller.state === before)
        assertEquals(42_000L, controller.positionMillis)

        controller.setKeepShown(true)
        controller.show()
        scope.advanceTimeBy(10_000)
        assertTrue(controller.isShown)
        controller.setKeepShown(false)
        scope.advanceTimeBy(2001)
        assertFalse(controller.isShown)
    }
}
