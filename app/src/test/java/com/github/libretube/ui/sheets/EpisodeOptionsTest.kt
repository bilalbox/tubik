package com.github.libretube.ui.sheets

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.github.libretube.R
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.helpers.PreferenceHelper
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EpisodeOptionsTest {
    class HostActivity : AppCompatActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
        }
    }

    class HostFragment : Fragment() {
        override fun onCreateView(
            inflater: LayoutInflater,
            container: ViewGroup?,
            savedInstanceState: Bundle?,
        ) = View(inflater.context)
    }

    @Before fun setUp() = PreferenceHelper.initialize(RuntimeEnvironment.getApplication())

    @Test
    fun `a watched change in the options is reported`() {
        val activity =
            Robolectric.buildActivity(HostActivity::class.java).create().start().resume().get()
        val fragment = HostFragment()
        activity.supportFragmentManager
            .beginTransaction()
            .add(android.R.id.content, fragment)
            .commitNow()
        val episode = StreamItem(url = "/watch?v=episode", title = "Episode")
        var changes = 0

        fragment.showEpisodeOptions(episode) { changes++ }

        activity.supportFragmentManager.setFragmentResult(
            VideoOptionsBottomSheet.VIDEO_OPTIONS_SHEET_REQUEST_KEY,
            Bundle(),
        )
        assertEquals(1, changes)
    }
}
