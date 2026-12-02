package com.github.libretube.ui.activities

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import coil3.ImageLoader
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.LinkOpener
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.WithoutNativeLibrary
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.ui.browse.DownloadsPage
import com.github.libretube.util.VideoLink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val previousDatabase = DomainRuntime.databaseProvider
    private val previousSettings = DomainRuntime.settingsProvider
    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
        ImageHelper.imageLoader = ImageLoader(context)
        DomainRuntime.databaseProvider = { error("no database in this test") }
        DomainRuntime.settingsProvider = { PreferenceHelper.settingsStore }
        PreferenceHelper.putBoolean(PreferenceKeys.SEARCH_HISTORY_TOGGLE, false)
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val internet = ShadowNetworkCapabilities.newInstance()
        shadowOf(internet).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, internet)
    }

    @After
    fun tearDown() {
        DomainRuntime.databaseProvider = previousDatabase
        DomainRuntime.settingsProvider = previousSettings
        PreferenceHelper.settingsStore.clear()
        PreferenceHelper.authStore.clear()
    }

    private fun start(intent: Intent = Intent()): ActivityController<MainActivity> {
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        compose.waitForIdle()
        assertFalse(controller.get().isFinishing)
        return controller
    }

    private val ActivityController<MainActivity>.shown
        get() = get().browse.navigator.current.destination

    private fun shownFor(intent: Intent): Destination {
        val controller = start(intent)
        return controller.shown.also { controller.pause().stop().destroy() }
    }

    @Test
    fun `intents lead to what they ask for`() {
        mapOf(
                Intent() to Destination.Search(),
                Intent().putExtra(IntentData.channelId, "UC1") to Destination.Channel("UC1"),
                Intent().putExtra(IntentData.channelName, "@a") to Destination.NamedChannel("@a"),
                Intent().putExtra(IntentData.playlistId, "PL") to
                    Destination.Playlist("PL", PlaylistType.PUBLIC),
                Intent().putExtra(IntentData.query, "planets") to
                    Destination.SearchResults("planets"),
                Intent().putExtra(IntentData.OPEN_DOWNLOADS, true) to Destination.Downloads,
                Intent().putExtra(IntentData.fragmentToOpen, "library") to Destination.Library,
                Intent().putExtra(IntentData.fragmentToOpen, "subscriptions") to
                    Destination.Subscriptions,
            )
            .forEach { (intent, expected) -> assertEquals(expected, shownFor(intent)) }
    }

    @Test
    fun `an intent is handled once, and a later one, too`() {
        val controller = start(Intent().putExtra(IntentData.channelId, "UC1"))
        controller.get().browse.navigator.back()
        controller.recreate()
        compose.waitForIdle()
        assertEquals(Destination.Search(), controller.shown)
        controller.newIntent(Intent().putExtra(IntentData.channelId, "UC2"))
        assertEquals(Destination.Channel("UC2"), controller.shown)
    }

    @Test
    fun `the user's tabs are shown, starting with the one they chose`() {
        PreferenceHelper.putString(PreferenceKeys.NAVBAR_ITEMS, "3,2,-1,-0")
        PreferenceHelper.putInt(PreferenceKeys.START_FRAGMENT, TubikTab.LIBRARY.ordinal)
        val controller = start()
        assertEquals(Destination.Library, controller.shown)
        compose.onNodeWithText("Subscriptions").assertDoesNotExist()
        compose.onNodeWithText("Downloads").performClick()
        compose.waitForIdle()
        assertEquals(Destination.Downloads, controller.shown)
    }

    @Test
    fun `entered links are opened, and nothing else is`() {
        val controller = start()
        val browse = controller.get().browse
        fun enter(text: String): Destination {
            browse.select(TubikTab.SEARCH)
            browse.search.search(text)
            return browse.navigator.current.destination
        }
        assertEquals(
            Destination.NamedChannel("@name"),
            enter("https://www.youtube.com/@name"),
        )
        // it isn't gone back to
        browse.navigator.back()
        assertEquals(Destination.Search(), browse.navigator.current.destination)
        assertEquals(
            Destination.Playlist("PL1", PlaylistType.PUBLIC),
            enter("https://www.youtube.com/playlist?list=PL1"),
        )
        assertEquals(Destination.SearchResults("youtube"), enter("youtube"))
    }

    @Test
    fun `links in descriptions lead to screens`() {
        val controller = start()
        val activity = controller.get()
        LinkOpener.open(activity, VideoLink.Channel("UC1"))
        assertEquals(Destination.Channel("UC1"), controller.shown)
        LinkOpener.open(activity, VideoLink.NamedChannel("@name"))
        assertEquals(Destination.NamedChannel("@name"), controller.shown)
        LinkOpener.open(activity, VideoLink.Playlist("PL1"))
        assertEquals(Destination.Playlist("PL1", PlaylistType.PUBLIC), controller.shown)
        NavigationHelper.navigatePlaylist(activity, "1", PlaylistType.PRIVATE)
        assertEquals(Destination.Playlist("1", PlaylistType.PRIVATE), controller.shown)
    }

    @Test
    fun `the player takes the cursor out of the search`() {
        val activity = start().get()
        activity.browse.openSearch()
        assertTrue(activity.browse.search.isFocused)
        activity.clearSearchViewFocus()
        assertFalse(activity.browse.search.isFocused)
    }

    @Test
    fun `without internet the other activity is shown`() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        shadowOf(manager)
            .setNetworkCapabilities(
                manager.activeNetwork,
                ShadowNetworkCapabilities.newInstance(),
            )
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertTrue(activity.isFinishing)
        assertEquals(
            NoInternetActivity::class.java.name,
            shadowOf(activity).nextStartedActivity.component?.className,
        )
    }

    @Test
    fun `without internet only the Downloads can be reached`() {
        val controller = Robolectric.buildActivity(NoInternetActivity::class.java).setup()
        val browse = controller.get().browse
        val dispatcher = controller.get().onBackPressedDispatcher
        compose.waitForIdle()
        assertTrue(browse.isLanding)
        assertFalse(dispatcher.hasEnabledCallbacks())
        // links, for example
        NavigationHelper.navigateChannel(controller.get(), "UC1")
        LinkOpener.open(controller.get(), VideoLink.Playlist("PL1"))
        assertEquals(Destination.Downloads, browse.navigator.current.destination)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        assertTrue(browse.search.isShown && !browse.isLanding)
        assertTrue(browse.currentPage is DownloadsPage)
        dispatcher.onBackPressed()
        assertFalse(browse.search.isShown || browse.isLanding)
        compose.waitForIdle()
        dispatcher.onBackPressed()
        compose.waitForIdle()
        assertTrue(browse.isLanding)
        assertFalse(dispatcher.hasEnabledCallbacks())
        val saved = Bundle()
        browse.isLanding = false
        controller.pause().stop().saveInstanceState(saved)
        val next = Robolectric.buildActivity(NoInternetActivity::class.java).create(saved).get()
        assertFalse(next.browse.isLanding)
    }

    companion object {
        // it starts a player screen, which reads the playback state
        @ClassRule @JvmField val withoutNativeLibrary = WithoutNativeLibrary()
    }
}
