package com.github.libretube.ui.browse

import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.fragment.app.Fragment
import coil3.ImageLoader
import com.github.libretube.R
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.WithoutNativeLibrary
import com.github.libretube.shared.ui.app.BrowsePage
import com.github.libretube.shared.ui.app.PageEnv
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TabBarTag
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.playlist.PlaylistStore
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.base.PlaylistDialogs
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.sheets.PlaylistActions
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.isActive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController

private const val ITEMS = 200
private val Playlist = Destination.Playlist("PL1", PlaylistType.PUBLIC)

@RunWith(RobolectricTestRunner::class)
class BrowseHostTest {
    class HostActivity : AbstractPlayerHostActivity() {
        override val browse by lazy {
            createBrowse(
                TubikTab.SUBSCRIPTIONS,
                object : SearchBarHost {
                    override fun openLink(query: String) = false

                    override fun remember(query: String) = Unit
                },
            )
        }
        val shownPin
            get() = screenPin

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
            setBrowseContent {
                AppTheme(this) {
                    val bar = TabBar(browse.navigator.tab, onSelect = browse::select)
                    BrowseRoot(
                        browse,
                        browseBack,
                        BrowseFrame(bar, screenPin, topBarActions, false, videoPlayer, audioPlayer),
                    )
                }
            }
            attachBrowse(savedInstanceState)
        }
    }

    class Player : Fragment()

    class CountingPage(env: PageEnv) : BrowsePage(env) {
        var shown = 0
        var hidden = 0
        val counts
            get() = shown to hidden

        @Composable
        override fun Screen(layout: BrowseLayout) =
            LazyVerticalGrid(GridCells.Fixed(1), state = gridState) {
                items(ITEMS) { Text("Item $it") }
            }

        override fun onShown() {
            shown++
        }

        override fun onHidden() {
            hidden++
        }
    }

    @get:Rule val compose = createEmptyComposeRule()

    private val previousDatabase = DomainRuntime.databaseProvider
    private val previousSettings = DomainRuntime.settingsProvider
    private lateinit var controller: ActivityController<HostActivity>
    private val activity
        get() = controller.get()

    private val browse
        get() = activity.browse

    private val page
        get() = browse.currentPage

    private val shown
        get() = browse.navigator.current.destination

    private val handlesBack
        get() = activity.onBackPressedDispatcher.hasEnabledCallbacks()

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
        ImageHelper.imageLoader = ImageLoader(context)
        DomainRuntime.databaseProvider = { error("no database in this test") }
        DomainRuntime.settingsProvider = { PreferenceHelper.settingsStore }
        controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        DomainRuntime.databaseProvider = previousDatabase
        DomainRuntime.settingsProvider = previousSettings
        PreferenceHelper.settingsStore.clear()
        PreferenceHelper.authStore.clear()
    }

    private fun open(destination: Destination): BrowsePage {
        browse.open(destination)
        compose.waitForIdle()
        return checkNotNull(page)
    }

    private fun back() {
        activity.onBackPressedDispatcher.onBackPressed()
        compose.waitForIdle()
    }

    /** Even without a working database every screen is shown, and survives being stopped. */
    @Test
    fun `every screen is hosted`() {
        val screens =
            listOf(
                Destination.Search("a"),
                Destination.SearchResults("planets"),
                Destination.Subscriptions,
                Destination.Library,
                Destination.Downloads,
                Destination.WatchHistory,
                Destination.Channel("UC"),
                Destination.NamedChannel("@name"),
            ) + PlaylistType.entries.map { Destination.Playlist("1", it) }
        val pages = screens.map { open(it) }
        assertEquals(screens.size, pages.distinct().size)
        assertEquals(listOf(pages.last()), pages.filter { it.isShown })
        controller.pause().stop()
        assertEquals(emptyList<BrowsePage>(), pages.filter { it.isShown })
        controller.start().resume()
        compose.waitForIdle()
        assertEquals(listOf(pages.last()), pages.filter { it.isShown })
    }

    @Test
    fun `the top bar offers what the shown screen can do`() {
        fun offered() = browse.topBar.actions.map { it.title.key }
        assertEquals(listOf("channels", "tooltip_filter"), offered())
        compose.onNodeWithText("Episodes").performClick()
        compose.waitForIdle()
        assertEquals(listOf("channels"), offered())
        open(Destination.Library)
        assertEquals(emptyList<String>(), offered())
    }

    @Test
    fun `the screen follows a swipe back, and stays if that is cancelled`() {
        fun event(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
        val dispatcher = activity.onBackPressedDispatcher
        open(Destination.Library)
        val channel = open(Destination.Channel("UC1"))
        dispatcher.dispatchOnBackStarted(event(0f))
        dispatcher.dispatchOnBackProgressed(event(0.5f))
        assertEquals(0.5f, browse.backProgress)
        dispatcher.dispatchOnBackCancelled()
        assertEquals(0f, browse.backProgress)
        assertSame(channel, page)
        dispatcher.dispatchOnBackStarted(event(0f))
        dispatcher.dispatchOnBackProgressed(event(0.9f))
        back()
        assertEquals(0f, browse.backProgress)
        assertEquals(Destination.Library, shown)
    }

    @Test
    fun `a screen is kept until it can't be gone back to`() {
        val library = open(Destination.Library)
        val channel = open(Destination.Channel("UC1"))
        assertFalse(library.isShown)
        assertTrue(library.scope.isActive && channel.isShown)
        back()
        assertSame(library, page)
        assertTrue(library.isShown)
        assertFalse(channel.scope.isActive)
        controller.pause().stop().destroy()
        assertFalse(library.scope.isActive)
    }

    @Test
    fun `the Allowlist is applied again whenever a screen is shown`() {
        val counting = CountingPage(checkNotNull(page).env)
        counting.open()
        assertEquals(1 to 0, counting.counts)
        // such as for the settings
        controller.pause().stop()
        assertEquals(1 to 1, counting.counts)
        controller.start().resume()
        assertEquals(2 to 1, counting.counts)
        counting.close()
        assertEquals(2 to 2, counting.counts)
        counting.open()
        assertEquals(3 to 2, counting.counts)
        counting.close()
        controller.pause().stop().start().resume()
        assertEquals(3 to 3, counting.counts)
    }

    @Test
    fun `selecting the shown tab scrolls to the top`() {
        val page = CountingPage(checkNotNull(this.page).env)
        page.open()
        val view = ComposeView(activity)
        activity.setContentView(view)
        view.setContent { page.Content(BrowseLayout(), false) }
        compose.runOnIdle { page.gridState.requestScrollToItem(ITEMS / 2) }
        compose.waitForIdle()
        assertEquals(ITEMS / 2, page.gridState.firstVisibleItemIndex)
        page.scrollsToTop = true
        compose.waitForIdle()
        assertEquals(0, page.gridState.firstVisibleItemIndex)
        assertFalse(page.scrollsToTop)
    }

    @Test
    fun `only a tab that already shows its first screen is scrolled`() {
        val first = checkNotNull(page)
        open(Destination.Library)
        browse.select(TubikTab.SUBSCRIPTIONS)
        assertFalse(first.scrollsToTop)
        compose.waitForIdle()
        browse.select(TubikTab.SUBSCRIPTIONS)
        assertTrue(first.scrollsToTop)
    }

    @Test
    fun `leaving the app is left to Android, so that the Screen Pin can refuse it`() {
        assertFalse(handlesBack)
        open(Destination.Library)
        assertTrue(handlesBack)
        back()
        assertFalse(handlesBack)
        back()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `Back closes one thing after the other`() {
        open(Playlist)
        browse.openSearch()
        browse.search.type("filter")
        compose.waitForIdle()
        val player =
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    isEnabled = false
                }
            }
        activity.onBackPressedDispatcher.addCallback(activity, player)
        back()
        assertFalse(player.isEnabled)
        assertEquals("filter", browse.search.text)
        back()
        assertFalse(browse.search.isShown)
        assertEquals(Playlist, shown)
        back()
        assertEquals(Destination.Subscriptions, shown)
        assertFalse(handlesBack || activity.isFinishing)
    }

    @Test
    fun `the arrow of the search leaves the results`() {
        open(Destination.Library)
        browse.search.search("planets")
        compose.waitForIdle()
        browse.closeSearch()
        assertEquals(Destination.Library, shown)
    }

    @Test
    fun `the Screen Pin is only offered while it is on, also after the settings`() {
        assertFalse(activity.shownPin.isEnabled)
        controller.pause()
        PreferenceHelper.putBoolean(PreferenceKeys.SCREEN_PIN_ENABLED, true)
        controller.resume()
        assertTrue(activity.shownPin.isEnabled)
    }

    @Test
    fun `the player and the screens survive that the activity is recreated`() {
        activity.supportFragmentManager.beginTransaction().add(R.id.browse, Player()).commitNow()
        open(Playlist)
        browse.openSearch()
        browse.search.type("filter")
        compose.waitForIdle()
        val old = checkNotNull(page)
        controller.recreate()
        compose.waitForIdle()
        assertFalse(old.scope.isActive)
        assertEquals(Playlist, shown)
        assertEquals("filter", browse.search.text)
        assertTrue(checkNotNull(page).isShown)
        assertNotNull(activity.supportFragmentManager.findFragmentById(R.id.browse))
        back()
        back()
        assertFalse(handlesBack)
    }

    /** Its fragments don't exist anymore, so the app couldn't be started. */
    @Test
    fun `the state of an older version is dropped`() {
        activity.supportFragmentManager.beginTransaction().add(R.id.browse, Player()).commitNow()
        val saved = Bundle()
        controller.pause().stop().saveInstanceState(saved)
        saved.remove("video")
        val next = Robolectric.buildActivity(HostActivity::class.java).create(saved).get()
        assertNull(next.supportFragmentManager.findFragmentById(R.id.browse))
        assertEquals(Destination.Subscriptions, next.browse.navigator.current.destination)
    }

    private val noStore =
        object : PlaylistStore {
            override suspend fun playlists() = emptyList<Playlists>()

            override suspend fun create(name: String) = "7"

            override suspend fun clone(id: String) = null

            override suspend fun rename(id: String, name: String) = true

            override suspend fun describe(id: String, description: String) = true

            override suspend fun delete(id: String) = true

            override suspend fun add(id: String, videos: List<StreamItem>) = Unit

            override suspend fun import(name: String, videoIds: List<String>) = Unit
        }

    @Test
    fun `only deleting the playlist that is shown leaves it`() {
        val editor = PlaylistDialogs(activity, activity.dialogs, noStore, MainScope()).editor
        open(Playlist)
        editor.create("New")
        editor.delete("other")
        Thread.sleep(200)
        compose.waitForIdle()
        assertEquals(Playlist, shown)
        editor.delete(Playlist.id)
        Thread.sleep(200)
        compose.waitForIdle()
        assertEquals(Destination.Subscriptions, shown)
    }

    @Test
    fun `a deleted playlist is left, but nothing else is`() {
        val deleted = Bundle().apply { putBoolean(IntentData.playlistTask, true) }
        fun delete() {
            activity.supportFragmentManager.setFragmentResult(
                PlaylistActions.PLAYLIST_OPTIONS_REQUEST_KEY,
                deleted,
            )
            compose.waitForIdle()
        }
        open(Playlist)
        delete()
        assertEquals(Destination.Subscriptions, shown)
        open(Destination.Channel("UC1"))
        delete()
        assertEquals(Destination.Channel("UC1"), shown)
    }

    @Test
    fun `the baseline profile generator finds the tabs`() {
        assertEquals("bottomNav", TabBarTag)
        val tabs = compose.onNodeWithTag(TabBarTag).fetchSemanticsNode()
        val root = activity.findViewById<ViewGroup>(R.id.browse).getChildAt(0)
        val info = root.accessibilityNodeProvider.createAccessibilityNodeInfo(tabs.id)
        assertEquals("bottomNav", info?.viewIdResourceName)
    }

    companion object {
        // it starts a player screen, which reads the playback state
        @ClassRule @JvmField val withoutNativeLibrary = WithoutNativeLibrary()
    }
}
