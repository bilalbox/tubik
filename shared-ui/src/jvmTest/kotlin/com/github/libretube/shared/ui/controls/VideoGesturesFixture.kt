package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import kotlin.time.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Before
import org.junit.Rule

class Settings : GestureSettings {
    override var doubleTapSeeks = true
    override var swipesChangeLevels = true
    override var swipesChangeFullscreen = true
    override var pinches = true
    override var longPressFastForwards = true
    override var isLandscape = false
}

/** A video that can be touched. */
@OptIn(ExperimentalCoroutinesApi::class)
open class VideoGesturesFixture {
    @get:Rule val compose = createComposeRule()

    protected val scope = TestScope(StandardTestDispatcher())
    protected val events = mutableListOf<String>()
    protected val controller = VideoControlsController(scope)
    protected var volume = 0.5f
    protected val brightness =
        object : Brightness {
            override var value = 0.5f

            override fun reset() = Unit
        }
    protected val feedback =
        GestureFeedback(
            scope,
            VolumeSwipe({ true }, { volume }, { volume = it }),
            BrightnessSwipe(brightness) { 3f },
        )
    protected val settings = Settings()
    protected val host =
        object : VideoGestureHost {
            override fun togglePlaying() = add("toggle")

            override fun seek(forward: Boolean) = add(if (forward) "forward" else "rewind")

            override fun toggleFullscreen() {
                controller.update { copy(isFullscreen = !isFullscreen) }
                add("fullscreen")
            }

            override fun zoom(fills: Boolean) = add("zoom $fills")

            override fun fastForward(isOn: Boolean) = add("fast $isOn")
        }
    protected val time = TestTimeSource()
    protected val gestures = VideoGestures(controller, feedback, settings, host, time)
    protected val controlsHost =
        object : VideoControlsHost {
            override fun run(action: VideoAction) = add(action.name)

            override fun seekTo(positionMillis: Long) = Unit

            override suspend fun preview(positionMillis: Long): ImageBitmap? = null
        }

    /** Whether what the video is in takes the gesture over. */
    protected var isTakenOver by mutableStateOf(false)
    protected var movesClaimed = 0

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        controller.enable(true)
        compose.setContent {
            TubikTheme(true) {
                Box(
                    Modifier.size(1000.dp, 600.dp).testTag("video").pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val initial = awaitPointerEvent(PointerEventPass.Initial)
                                if (isTakenOver) initial.changes.forEach { it.consume() }
                                val main = awaitPointerEvent(PointerEventPass.Final)
                                movesClaimed += main.changes.count { it.isConsumed && !isTakenOver }
                            }
                        }
                    },
                ) {
                    VideoControls(
                        VideoControlsUi(controller, feedback, gestures, controlsHost) { 10 },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun add(event: String) {
        events += event
    }

    protected fun touch(action: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("video").performTouchInput(action)
        compose.waitForIdle()
    }

    protected fun settle(millis: Long = 1000) {
        compose.mainClock.advanceTimeBy(millis)
        compose.waitForIdle()
    }

    protected fun TouchInjectionScope.at(x: Float, y: Float = 0.5f) = Offset(width * x, height * y)

    protected fun TouchInjectionScope.tap(x: Float, y: Float = 0.5f) {
        down(at(x, y))
        up()
    }

    protected fun swipe(x: Float, pixels: Float, y: Float = 0.5f, release: Boolean = true) = touch {
        down(at(x, y))
        repeat(20) { moveBy(Offset(0f, pixels / 20)) }
        if (release) up()
    }

    protected fun fullscreen() = controller.update { copy(isFullscreen = true) }

    protected fun pinch(from: Float, to: Float) {
        touch {
            down(0, center - Offset(from, 0f))
            down(1, center + Offset(from, 0f))
            val step = (to - from) / 10
            for (i in 1..10) {
                updatePointerTo(0, center - Offset(from + step * i, 0f))
                updatePointerTo(1, center + Offset(from + step * i, 0f))
                move()
            }
            up(0)
            up(1)
        }
        settle()
    }
}
