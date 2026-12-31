package com.github.libretube.desktop

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.createInMemoryJvmAppDatabase
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.settings.ChannelRuleSets
import com.github.libretube.shared.ui.settings.ChannelRulesController
import com.github.libretube.shared.ui.settings.SafetyController
import com.github.libretube.shared.ui.settings.SettingsController
import com.github.libretube.shared.ui.settings.SettingsControllers
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.shared.ui.settings.SettingsNavigation
import com.github.libretube.shared.ui.settings.SettingsScreen
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Rule
import org.junit.Test

class DesktopSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `desktop Settings offer the safety switches but not Screen Pin`() {
        show(SettingsDestination.SAFETY)

        assertShown("Allowlist", "Music Removal")
        assertHidden("Screen Pin")
    }

    @Test
    fun `settings that do nothing on desktop aren't offered`() {
        show(SettingsDestination.AUDIO_VIDEO)

        assertShown("Video resolution")
        assertHidden("Mobile data", "Wi-Fi")
    }

    private fun assertShown(vararg texts: String) = texts.forEach {
        compose.onNodeWithText(it).assertExists()
    }

    private fun assertHidden(vararg texts: String) = texts.forEach {
        compose.onNodeWithText(it).assertDoesNotExist()
    }

    private fun show(destination: SettingsDestination) {
        Locale.setDefault(Locale.ENGLISH)
        val store = InMemorySettingsStore()
        val accessControl = AccessControl(InMemoryAccessControlStorage())
        val pin = ParentPinController(accessControl)
        val none = ChannelSettingSet({ "" }, {})
        val scope = CoroutineScope(Job())
        val host =
            DesktopSettingsHost(
                settings = store,
                database = { createInMemoryJvmAppDatabase() },
                scope = scope,
                updateChecker = DesktopUpdateChecker(store, scope, onAvailable = {}),
            )
        val controllers =
            SettingsControllers(
                SettingsController(store, host::onEffect),
                SafetyController(accessControl, pin),
                ChannelRulesController(accessControl, pin, ChannelRuleSets(none, none, none)) {
                    emptySet()
                },
                pin,
            )
        compose.setContent {
            TubikTheme(darkTheme = false) {
                SettingsScreen(
                    destination,
                    controllers,
                    host,
                    DesktopAboutHost(DesktopOutside {}),
                    SettingsNavigation({}, {}),
                )
            }
        }
    }
}
