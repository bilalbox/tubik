package com.github.libretube.ui.activities

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import coil3.ImageLoader
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.AppDatabase
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.WithoutNativeLibrary
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.util.AccessControl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

/** The lock of the Settings, in the real activity. */
@RunWith(RobolectricTestRunner::class)
class SettingsTabTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val previousDatabase = DomainRuntime.databaseProvider
    private val database by lazy {
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
        ImageHelper.imageLoader = ImageLoader(context)
        DomainRuntime.databaseProvider = { database }
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val internet = ShadowNetworkCapabilities.newInstance()
        shadowOf(internet).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, internet)
    }

    @After
    fun tearDown() {
        DomainRuntime.databaseProvider = previousDatabase
        PreferenceHelper.settingsStore.clear()
        PreferenceHelper.authStore.clear()
    }

    private fun lock() {
        AccessControl.instance.setPin("1234")
        PreferenceHelper.putBoolean(PreferenceKeys.SETTINGS_PIN_LOCK_ENABLED, true)
    }

    private fun start(intent: Intent = Intent()): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java, intent).setup().also {
            compose.waitForIdle()
        }

    private val ActivityController<MainActivity>.browse
        get() = get().browse

    private val ActivityController<MainActivity>.shown
        get() = browse.navigator.current.destination

    private fun ActivityController<MainActivity>.select(tab: TubikTab) {
        browse.select(tab)
        compose.waitForIdle()
    }

    private fun ActivityController<MainActivity>.back() {
        get().onBackPressedDispatcher.onBackPressed()
        compose.waitForIdle()
    }

    private fun assertLocked() {
        compose.onNodeWithText("Enter Parent PIN").assertExists()
        // the top bar may say which page it is
        listOf("Safety", "Allowlist", "Theme").forEach {
            compose.onNode(hasText(it) and hasClickAction()).assertDoesNotExist()
        }
    }

    private fun enterPin(controller: ActivityController<MainActivity>) {
        controller.browse.settingsPin.submit("1234")
        compose.waitForIdle()
    }

    @Test
    fun `the Settings open directly while they aren't locked`() {
        val controller = start()
        controller.select(TubikTab.SETTINGS)
        compose.onNodeWithText("Appearance").performClick()
        compose.waitForIdle()
        assertEquals(Destination.Settings(SettingsDestination.APPEARANCE), controller.shown)
        compose.onNodeWithText("Theme").assertExists()
        controller.back()
        assertEquals(Destination.Settings(), controller.shown)
        controller.back()
        assertEquals(Destination.Subscriptions, controller.shown)
    }

    @Test
    fun `locked Settings show nothing until the PIN is entered`() {
        lock()
        val controller = start()
        controller.select(TubikTab.SETTINGS)
        assertLocked()
        controller.browse.settingsPin.submit("0000")
        compose.waitForIdle()
        assertLocked()
        enterPin(controller)
        compose.onNodeWithText("Safety").assertExists()
    }

    @Test
    fun `without the PIN the user is back where they were`() {
        lock()
        val controller = start()
        controller.select(TubikTab.LIBRARY)
        controller.select(TubikTab.SETTINGS)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(Destination.Library, controller.shown)
    }

    @Test
    fun `every page is locked, however it is reached`() {
        lock()
        val controller = start()
        SettingsDestination.entries.forEach {
            controller.browse.open(Destination.Settings(it))
            compose.waitForIdle()
            assertLocked()
            compose.onNodeWithText("Cancel").performClick()
            compose.waitForIdle()
            assertEquals(Destination.Subscriptions, controller.shown)
        }
    }

    @Test
    fun `leaving the tab locks it again, also with a page still open in it`() {
        lock()
        val controller = start()
        controller.select(TubikTab.SETTINGS)
        enterPin(controller)
        controller.browse.open(Destination.Settings(SettingsDestination.APPEARANCE))
        compose.waitForIdle()
        compose.onNodeWithText("Theme").assertExists()
        controller.select(TubikTab.LIBRARY)
        controller.select(TubikTab.SETTINGS)
        assertEquals(Destination.Settings(SettingsDestination.APPEARANCE), controller.shown)
        assertLocked()
    }

    @Test
    fun `another screen above the Settings locks them, too`() {
        lock()
        val controller = start()
        controller.select(TubikTab.SETTINGS)
        enterPin(controller)
        controller.newIntent(Intent().putExtra(IntentData.channelId, "UC1"))
        compose.waitForIdle()
        controller.back()
        assertEquals(Destination.Settings(), controller.shown)
        assertLocked()
    }

    @Test
    fun `being recreated keeps the page and never unlocks`() {
        val controller = start()
        controller.browse.select(TubikTab.SETTINGS)
        controller.browse.open(Destination.Settings(SettingsDestination.APPEARANCE))
        compose.waitForIdle()
        lock()
        controller.recreate()
        compose.waitForIdle()
        assertEquals(Destination.Settings(SettingsDestination.APPEARANCE), controller.shown)
        compose.onNodeWithText("Theme").assertExists()

        controller.select(TubikTab.LIBRARY)
        controller.select(TubikTab.SETTINGS)
        val saved = Bundle()
        controller.pause().stop().saveInstanceState(saved).destroy()
        Robolectric.buildActivity(MainActivity::class.java).setup(saved)
        compose.waitForIdle()
        assertLocked()
    }

    private val update = Intent().putExtra(IntentData.OPEN_UPDATE, true)

    @Test
    fun `the update notification doesn't bypass the lock`() {
        lock()
        val controller = start(update)
        assertLocked()
        controller.newIntent(update)
        compose.waitForIdle()
        assertLocked()
        assertNull(controller.get().dialogs.current)
        enterPin(controller)
        assertEquals(Destination.Settings(SettingsDestination.UPDATES), controller.shown)
        assertTrue(controller.get().dialogs.current is ActivityDialog.Update)
    }

    @Test
    fun `the update notification offers the update`() {
        val controller = start()
        controller.newIntent(update)
        compose.waitForIdle()
        assertEquals(Destination.Settings(SettingsDestination.UPDATES), controller.shown)
        assertTrue(controller.get().dialogs.current is ActivityDialog.Update)
    }

    companion object {
        // it starts a player screen, which reads the playback state
        @ClassRule @JvmField val withoutNativeLibrary = WithoutNativeLibrary()
    }
}
