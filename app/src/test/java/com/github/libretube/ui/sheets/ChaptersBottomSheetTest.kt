package com.github.libretube.ui.sheets

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.children
import coil3.ImageLoader
import com.github.libretube.R
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.browse.ComposeBrowseFragmentTest.HostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ChaptersBottomSheetTest {
    @Before
    fun setUp() {
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
        ImageHelper.imageLoader = ImageLoader(RuntimeEnvironment.getApplication())
    }

    private fun hasCompose(view: View): Boolean =
        view is ComposeView || view is ViewGroup && view.children.any(::hasCompose)

    private fun show(sheet: ChaptersBottomSheet): HostActivity {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        sheet.show(activity.supportFragmentManager)
        shadowOf(Looper.getMainLooper()).idle()
        return activity
    }

    @Test
    fun `the shared chapters replace the list of the sheet`() {
        val sheet = ChaptersBottomSheet().apply { seekTo = {} }
        show(sheet)
        assertTrue(hasCompose(sheet.requireView()))
        assertEquals(null, sheet.requireView().findViewById<View>(R.id.options_recycler))
    }

    @Test
    fun `a sheet without a player closes`() {
        val activity = show(ChaptersBottomSheet())
        assertTrue(activity.supportFragmentManager.fragments.none { it is ChaptersBottomSheet })
    }
}
