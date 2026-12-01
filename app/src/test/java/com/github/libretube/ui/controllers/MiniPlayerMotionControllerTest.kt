package com.github.libretube.ui.controllers

import android.os.Bundle
import androidx.activity.BackEventCompat
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.lifecycle.MutableLiveData
import com.github.libretube.R
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.browse.BrowseHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MiniPlayerMotionControllerTest {
    class HostActivity : AbstractPlayerHostActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
        }

        override val browse: BrowseHost
            get() = error("no screens in this test")

        override fun minimizePlayerContainerLayout() = record("minimize container")

        override fun maximizePlayerContainerLayout() = record("maximize container")

        override fun setPlayerContainerProgress(progress: Float) = record("progress $progress")

        override fun requestOrientationChange() = record("orientation")

        override fun clearSearchViewFocus() = true
    }

    class RecordingMotionLayout(context: android.content.Context) : MotionLayout(context) {
        override fun transitionToEnd() = record("to mini")

        override fun transitionToStart() = record("to full")

        override fun setProgress(pos: Float) = record("layout progress $pos")
    }

    private class Host : MiniPlayerMotionController.Host {
        override var isActive = true
        var usesBackPress = false

        override fun onBackPressed() = usesBackPress

        override fun onMinimizeRequested() = record("minimize requested")

        override fun onMoving() = record("moving")

        override fun onMaximized() = record("maximized")

        override fun onMinimized() = record("minimized")

        override fun onSettled() = record("settled")
    }

    private val host = Host()
    private val isMini = MutableLiveData(false)
    private lateinit var activity: HostActivity
    private lateinit var controller: MiniPlayerMotionController

    @Before
    fun setUp() {
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
        TubikCoreBootstrap.initialize(RuntimeEnvironment.getApplication())
        activity =
            Robolectric.buildActivity(HostActivity::class.java).create().start().resume().get()
        controller =
            MiniPlayerMotionController(RecordingMotionLayout(activity), isMini, activity, host)
        controller.attachBackCallback(activity)
        events.clear()
    }

    private fun pressBack() = activity.onBackPressedDispatcher.onBackPressed()

    @Test
    fun `back minimizes the full player`() {
        pressBack()
        assertEquals(
            listOf("minimize requested", "to mini", "minimize container", "orientation"),
            events,
        )
    }

    @Test
    fun `a host that uses the back press keeps the player as it is`() {
        host.usesBackPress = true
        pressBack()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `back isn't handled while minimized and is again afterwards`() {
        isMini.value = true
        assertFalse(controller.backCallback.isEnabled)
        isMini.value = false
        assertTrue(controller.backCallback.isEnabled)
        pressBack()
        assertTrue("to mini" in events)
    }

    @Test
    fun `reopening the player puts its callback in front again`() {
        activity.onBackPressedDispatcher.addCallback(
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = record("other")
            },
        )
        pressBack()
        assertEquals(listOf("other"), events)
        events.clear()
        isMini.value = true
        isMini.value = false
        pressBack()
        assertTrue("to mini" in events)
        assertFalse("other" in events)
    }

    @Test
    fun `the predictive back gesture moves the player and can be cancelled`() {
        val event = BackEventCompat(0f, 0f, 0.4f, BackEventCompat.EDGE_LEFT)
        controller.backCallback.handleOnBackProgressed(event)
        controller.backCallback.handleOnBackCancelled()
        assertEquals(listOf("layout progress 0.4", "to full"), events)
    }

    @Test
    fun `swiping reports moving, then the size it settled on`() {
        controller.transitionListener.onTransitionChange(null, FULL, MINI, -0.5f)
        controller.transitionListener.onTransitionCompleted(null, MINI)
        assertEquals(listOf("progress 0.5", "moving", "minimized", "settled"), events)
        assertEquals(true, isMini.value)

        events.clear()
        controller.transitionListener.onTransitionCompleted(null, FULL)
        assertEquals(listOf("maximized", "settled"), events)
        assertEquals(false, isMini.value)
    }

    @Test
    fun `another state settles without changing the size`() {
        controller.transitionListener.onTransitionChange(null, FULL, MINI, 0f)
        events.clear()
        controller.transitionListener.onTransitionCompleted(null, 99)
        assertEquals(listOf("settled"), events)
        assertEquals(false, isMini.value)
    }

    @Test
    fun `nothing happens once the view is gone`() {
        controller.transitionListener.onTransitionChange(null, FULL, MINI, 0f)
        events.clear()
        host.isActive = false
        controller.transitionListener.onTransitionChange(null, FULL, MINI, 1f)
        controller.transitionListener.onTransitionCompleted(null, MINI)
        assertEquals(emptyList<String>(), events)
        assertEquals(false, isMini.value)
    }

    private companion object {
        const val FULL = 1
        const val MINI = 2
        val events = mutableListOf<String>()

        fun record(event: String) {
            events += event
        }
    }
}
