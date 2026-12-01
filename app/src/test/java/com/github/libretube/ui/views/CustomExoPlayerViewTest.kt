package com.github.libretube.ui.views

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.children
import com.github.libretube.R
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.WithoutNativeLibrary
import com.github.libretube.shared.ui.controls.ScreenPinState
import com.github.libretube.ui.browse.ComposeBrowseFragmentTest.HostActivity
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The real player view with its Compose controls, as the layout of the player has it. */
@RunWith(RobolectricTestRunner::class)
class CustomExoPlayerViewTest {
    companion object {
        @ClassRule @JvmField val withoutNativeLibrary = WithoutNativeLibrary()
    }

    private val settings = InMemorySettingsStore()
    private val oldSettings = DomainRuntime.settingsProvider

    @After
    fun tearDown() {
        DomainRuntime.settingsProvider = oldSettings
    }

    private lateinit var view: CustomExoPlayerView

    @Before
    fun setUp() {
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
        DomainRuntime.settingsProvider = { settings }
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        activity.layoutInflater.inflate(R.layout.fragment_player, root)
        view = root.findViewById(R.id.player)
        idle()
    }

    private fun idle(millis: Long = 100) =
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun screenPin(isOn: Boolean) =
        AccessControl.instance.apply(
            PolicyChange.SetScreenPin(isOn),
            PinPromptAdapter { onVerified, _ -> onVerified() },
        )

    /** In the upper middle, where there is no button. */
    private fun tap() {
        val start = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), it, 160f, 150f, 0)
            view.dispatchTouchEvent(event)
            idle(50)
        }
        idle(500)
    }

    /** @return whether that is for the video */
    private fun press(): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 160f, 150f, 0)
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 160f, 150f, 0)
        return view.dispatchTouchEvent(down).also { view.dispatchTouchEvent(cancel) }
    }

    private fun layout() {
        val width = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY)
        view.measure(width, height)
        view.layout(0, 0, 320, 400)
        idle()
    }

    @Test
    fun `the controls are on top of the video`() = assertTrue(view.children.last() is ComposeView)

    @Test
    fun `controls hide by themselves`() {
        view.controls.show()
        assertTrue(view.controls.isShown)
        idle(2500)
        assertFalse(view.controls.isShown)
    }

    @Test
    fun `nothing happens once the player is gone`() {
        var ended = false
        view.controls.countdown.start({}) { ended = true }
        view.controls.show()
        view.cancelPending()
        idle(10_000)
        assertFalse(ended)
        // the pending hide would change the bars of the system
        assertTrue(view.controls.isShown)
    }

    @Test
    fun `Screen Pin is checked every time the controls are shown`() {
        screenPin(true)
        view.controls.show()
        assertEquals(ScreenPinState.UNPINNED, view.controls.state.screenPin)
        screenPin(false)
        view.controls.show()
        assertEquals(ScreenPinState.HIDDEN, view.controls.state.screenPin)
    }

    @Test
    fun `a tap next to the buttons reaches the gestures`() {
        layout()
        tap()
        assertTrue(view.controls.isShown)
        tap()
        assertFalse(view.controls.isShown)
    }

    @Test
    fun `a locked player shows only its lock, whatever is tapped`() {
        layout()
        view.controls.toggleLock()
        assertFalse(press())
        repeat(2) {
            tap()
            assertTrue(view.controls.isShown)
        }
        assertTrue(view.controls.isLocked)
        view.controls.toggleLock()
        assertTrue(press())
    }

    @Test
    fun `nothing reacts in the mini player and in picture-in-picture`() {
        layout()
        assertTrue(press())
        view.controls.enable(false)
        // it is for what is around the video
        assertFalse(press())
        tap()
        assertFalse(view.controls.isShown)
    }
}
