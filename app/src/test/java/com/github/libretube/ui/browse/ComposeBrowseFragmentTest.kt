package com.github.libretube.ui.browse

import android.os.Bundle
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import coil3.ImageLoader
import com.github.libretube.R
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.base.BaseActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
class ComposeBrowseFragmentTest {
    class HostActivity : BaseActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
        }
    }

    private val previousDatabase = DomainRuntime.databaseProvider
    private val previousSettings = DomainRuntime.settingsProvider

    @Before
    fun setUp() {
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
        ImageHelper.imageLoader = ImageLoader(RuntimeEnvironment.getApplication())
        DomainRuntime.databaseProvider = { error("no database in this test") }
        DomainRuntime.settingsProvider = { PreferenceHelper.settingsStore }
    }

    @After
    fun tearDown() {
        DomainRuntime.databaseProvider = previousDatabase
        DomainRuntime.settingsProvider = previousSettings
    }

    /** Even without a working database the screen is shown, and survives being stopped. */
    private fun assertHosts(fragment: Fragment) {
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        val activity: AppCompatActivity = controller.get()
        activity.supportFragmentManager
            .beginTransaction()
            .add(android.R.id.content, fragment)
            .commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val view = fragment.requireView()
        assertTrue(view is ComposeView && view.childCount == 1)
        fragment.scrollToTop()
        controller.pause().stop().start().resume()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(fragment.isVisible)
        controller.pause().stop().destroy()
    }

    @Test fun `the Library is hosted`() = assertHosts(LibraryFragment())

    @Test fun `the Watch History is hosted`() = assertHosts(WatchHistoryFragment())

    @Test fun `the Subscriptions are hosted`() = assertHosts(SubscriptionsFragment())

    @Test fun `the search suggestions are hosted`() = assertHosts(SearchSuggestionsFragment())

    @Test
    fun `the search results are hosted`() =
        assertHosts(
            SearchResultFragment().apply {
                arguments = SearchResultFragmentArgs(query = "planets").toBundle()
            },
        )

    @Test
    fun `a channel is hosted`() =
        assertHosts(
            ChannelFragment().apply {
                arguments = ChannelFragmentArgs(channelId = "UC", channelName = null).toBundle()
            },
        )

    @Test
    fun `playlists and Series are hosted`() =
        PlaylistType.entries.forEach { type ->
            assertHosts(
                PlaylistFragment().apply {
                    arguments = PlaylistFragmentArgs("1", type).toBundle()
                },
            )
        }

    @Test fun `Downloads are hosted`() = assertHosts(DownloadsFragment())

    private fun assertDestinationsExist(graph: Int, count: Int) {
        val parser = RuntimeEnvironment.getApplication().resources.getXml(graph)
        val names = mutableListOf<String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "fragment") {
                names +=
                    parser.getAttributeValue("http://schemas.android.com/apk/res/android", "name")
            }
        }
        assertEquals(count, names.size)
        names.forEach { assertTrue(it, Fragment::class.java.isAssignableFrom(Class.forName(it))) }
    }

    @Test
    fun `every destination exists, also without internet`() {
        assertDestinationsExist(R.navigation.nav, count = 8)
        assertDestinationsExist(R.navigation.nav_nointernet, count = 2)
    }
}
