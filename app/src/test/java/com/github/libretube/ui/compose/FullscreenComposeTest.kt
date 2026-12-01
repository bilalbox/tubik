package com.github.libretube.ui.compose

import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentDialog
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.browse.ComposeBrowseFragmentTest.HostActivity
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The video player moves into a dialog for full screen, and back. */
@RunWith(RobolectricTestRunner::class)
class FullscreenComposeTest {
    private var value by mutableIntStateOf(0)
    private var shown = -1

    @Before fun setUp() = PreferenceHelper.initialize(RuntimeEnvironment.getApplication())

    private fun change() {
        value++
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals(value, shown)
    }

    @Test
    fun `content goes on being updated in every window, however often it is moved`() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val view = ComposeView(activity)
        view.setContent {
            val current = value
            SideEffect { shown = current }
        }
        val dialog = ComponentDialog(activity)
        root.addView(view)
        change()
        repeat(3) {
            root.removeView(view)
            dialog.addContentView(view, ViewGroup.LayoutParams(100, 100))
            dialog.show()
            change()
            (view.parent as ViewGroup).removeView(view)
            root.addView(view)
            dialog.dismiss()
            change()
        }
    }
}
