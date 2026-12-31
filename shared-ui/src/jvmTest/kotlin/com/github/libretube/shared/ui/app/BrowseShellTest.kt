package com.github.libretube.shared.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.about.NoAbout
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.navigation.BackAction
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.settings.BackupRequest
import com.github.libretube.shared.ui.settings.ChannelRuleSets
import com.github.libretube.shared.ui.settings.ChannelRulesController
import com.github.libretube.shared.ui.settings.ChoiceRow
import com.github.libretube.shared.ui.settings.PlatformDefaults
import com.github.libretube.shared.ui.settings.SafetyController
import com.github.libretube.shared.ui.settings.SettingsAction
import com.github.libretube.shared.ui.settings.SettingsController
import com.github.libretube.shared.ui.settings.SettingsControllers
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.shared.ui.settings.SettingsHost
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.shared.ui.video.VideoFormat
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The screens in the frame of the app, with Downloads as the only one that needs no data. */
@OptIn(ExperimentalCoroutinesApi::class)
class BrowseShellTest {
    @get:Rule val compose = createComposeRule()

    private val storage = InMemoryAccessControlStorage()
    private val accessControl = AccessControl(storage)
    private val dispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private val updates = mutableListOf<String>()
    private var retries = 0

    private val window =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        window.lifecycle.currentState = Lifecycle.State.RESUMED
    }

    @After fun tearDown() = scope.cancel()

    private fun usePin() {
        accessControl.setPin("1234")
        storage.settingsPinLockEnabled = true
    }

    private fun host(isOffline: Boolean = false): BrowseHost {
        val runtime =
            BrowseRuntime(
                NoPlatform,
                FeedSession(scope, dispatcher) { InMemorySettingsStore() },
                window.lifecycle,
                scope,
                settings(),
                ::FakeDownloads,
            )
        return BrowseHost(runtime, TubikTab.DOWNLOADS, NoSearchHost, isOffline)
    }

    private fun settings(): SettingsParts {
        val lock = SettingsLock(accessControl)
        val none = ChannelSettingSet({ "" }, {})
        val controllers =
            SettingsControllers(
                SettingsController(InMemorySettingsStore()) {},
                SafetyController(accessControl, lock.pin),
                ChannelRulesController(accessControl, lock.pin, ChannelRuleSets(none, none, none)) {
                    emptySet()
                },
                lock.pin,
            )
        val subscriptions = listOf(LocalSubscription("UC_A", name = "Alpha"))
        return SettingsParts(controllers, UpdateHost(updates), NoAbout, lock) { subscriptions }
    }

    private fun show(browse: BrowseHost) {
        val frame = Frame { retries++ }
        compose.setContent {
            TubikTheme(darkTheme = false) {
                Box(Modifier.requiredSize(400.dp, 700.dp)) {
                    BrowseShell(browse, frame, BrowseLayout())
                }
            }
        }
    }

    private fun submitPin(browse: BrowseHost, pin: String) {
        compose.runOnIdle { browse.settingsPin.submit(pin) }
        compose.waitForIdle()
    }

    @Test
    fun `Settings open as a screen, and their pages lead back`() {
        val browse = host()
        show(browse)
        compose.onNodeWithText("1 download").assertIsDisplayed()
        compose.runOnIdle { browse.openSettings() }
        compose.onNodeWithText("Appearance").performClick()
        compose.onNodeWithText("Theme").assertIsDisplayed()
        assertTrue(browse.topBar.isOpened)
        assertFalse(browse.topBar.hasSearch)
        compose.runOnIdle { assertTrue(browse.perform(BackAction.GO_BACK)) }
        compose.onNodeWithText("Theme").assertDoesNotExist()
        compose.onNodeWithText("Safety").assertIsDisplayed()
        compose.runOnIdle { assertFalse(browse.perform(BackAction.LEAVE_APP)) }
    }

    @Test
    fun `locked Settings show nothing before the PIN, and lock again when they are left`() {
        usePin()
        val browse = host()
        show(browse)
        compose.runOnIdle { browse.openSettings() }
        compose.onNodeWithText("Safety").assertDoesNotExist()
        submitPin(browse, "0000")
        compose.onNodeWithText("Safety").assertDoesNotExist()
        submitPin(browse, "1234")
        compose.onNodeWithText("Safety").assertIsDisplayed()
        compose.runOnIdle { browse.goBack() }
        compose.onNodeWithText("1 download").assertIsDisplayed()
        compose.runOnIdle { browse.openSettings() }
        compose.onNodeWithText("Safety").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertExists()
    }

    @Test
    fun `without the PIN one is back where one was`() {
        usePin()
        val browse = host()
        show(browse)
        compose.runOnIdle { browse.openSettings() }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("1 download").assertIsDisplayed()
        assertNull(browse.settingsPin.state)
    }

    @Test
    fun `an update is offered once the Settings are unlocked`() {
        usePin()
        val browse = host()
        show(browse)
        compose.runOnIdle { browse.openUpdate() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), updates)
        submitPin(browse, "1234")
        assertEquals(listOf(SettingsHost.UPDATE_CHECK), updates)
        val shown = browse.navigator.current.destination as Destination.Settings
        assertEquals(SettingsDestination.UPDATES, shown.page)
    }

    @Test
    fun `without internet the first screen leads to the downloads and the Settings only`() {
        val browse = host(isOffline = true)
        show(browse)
        compose.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
        assertNull(browse.topBar.title)
        compose.runOnIdle {
            browse.openChannel("UC1")
            browse.openPlaylist("PL1", PlaylistType.PUBLIC)
        }
        assertTrue(browse.isLanding)
        compose.onNodeWithText("Downloads").performClick()
        compose.onNodeWithText("1 download").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.runOnIdle { browse.goBack() }
        assertTrue(browse.isLanding)
    }

    @Test
    fun `being recreated keeps the screen and the unlocked Settings`() {
        usePin()
        val before = host()
        show(before)
        compose.runOnIdle { before.openSettings() }
        submitPin(before, "1234")
        val after = host().apply { restore(before.save()) }
        assertEquals(before.navigator.current.destination, after.navigator.current.destination)
        assertEquals(before.save(), after.save())
        assertFalse(host().save() == after.save())
    }

    @Test
    fun `a screen that can't be gone back to is given up, and one that can is hidden`() {
        val browse = host()
        show(browse)
        compose.waitForIdle()
        val downloads = browse.currentPage as FakeDownloads
        assertTrue(downloads.isShown)
        compose.runOnIdle { browse.openSettings() }
        compose.waitForIdle()
        assertFalse(downloads.isShown)
        compose.runOnIdle { browse.goBack() }
        compose.waitForIdle()
        assertEquals(downloads, browse.currentPage)
        assertEquals(2, downloads.timesShown)
        // Back closes what is open in the screen first
        downloads.isPlaylistOpen = true
        assertTrue(browse.layers.hasOpenDownloadedPlaylist)
        assertTrue(browse.perform(BackAction.CLOSE_DOWNLOADED_PLAYLIST))
        assertFalse(downloads.isPlaylistOpen)
    }
}

private class FakeDownloads(env: PageEnv) : BrowsePage(env), ShowsPlaylist {
    var timesShown = 0
    override var isPlaylistOpen = false

    override fun closePlaylist() {
        isPlaylistOpen = false
    }

    @Composable override fun Screen(layout: BrowseLayout) = Text("1 download")

    override fun onShown() {
        timesShown++
    }
}

private class Frame(override val onRetry: () -> Unit) : ShellFrame {
    override val bar = TabBar(TubikTab.DOWNLOADS) {}
    override val pin = ScreenPinState()
    override val actions = TopBarActions({}, {}, {})
    override val isMiniPlayerVisible = false

    override fun playerProgress() = 1f

    override fun playerFills() = false

    @Composable override fun Players(bottom: Dp) = Unit
}

private class UpdateHost(private val actions: MutableList<String>) : SettingsHost {
    override val updateSummary = "v1"
    override val showCrashLog = false
    override val supportedSettings = AppSettings.OnAndroid
    override val platformDefaults = PlatformDefaults("portrait", "1", "2")

    override fun options(row: ChoiceRow) = null

    override fun onAction(row: SettingsAction) {
        actions += row.key
    }

    override fun onBackup(request: BackupRequest) = Unit

    override fun onAutoUpdateChange(enabled: Boolean) = Unit
}

private object NoSearchHost : SearchBarHost {
    override fun openLink(query: String) = false

    override fun remember(query: String) = Unit
}

/** The screens shown here ask nothing of the platform. */
private object NoPlatform : TubikPlatform {
    override val settings = InMemorySettingsStore()
    override val format: VideoFormat
        get() = error("not used")

    override val actions: ItemActions
        get() = error("not used")

    override val text: PlatformText
        get() = error("not used")

    override val outside: Outside
        get() = error("not used")

    override fun play(request: PlayRequest) = Unit

    override suspend fun videoLabel(videoId: String) = null
}
