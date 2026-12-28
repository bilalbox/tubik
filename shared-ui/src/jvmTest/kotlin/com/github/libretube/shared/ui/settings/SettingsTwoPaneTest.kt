package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SettingsTwoPaneTest {
    @get:Rule val compose = createComposeRule()

    private var destination by mutableStateOf(SettingsDestination.MAIN)
    private var closed = false
    private val accessControl = AccessControl(InMemoryAccessControlStorage())
    private val pin = ParentPinController(accessControl)
    private val none = ChannelSettingSet({ "" }, {})
    private val controllers =
        SettingsControllers(
            SettingsController(InMemorySettingsStore()) {},
            SafetyController(accessControl, pin),
            ChannelRulesController(accessControl, pin, ChannelRuleSets(none, none, none)) {
                emptySet()
            },
            pin,
        )
    private val host =
        object : SettingsHost {
            override val updateSummary = "v1"
            override val showCrashLog = false
            override val supportedSettings = AppSettings.OnAndroid
            override val platformDefaults = PlatformDefaults("portrait", "1", "2")

            override fun options(row: ChoiceRow): List<Option>? = null

            override fun onAction(row: SettingsAction) = Unit

            override fun onBackup(request: BackupRequest) = Unit

            override fun onAutoUpdateChange(enabled: Boolean) = Unit
        }

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    @Test
    fun `two pane switches detail on category click and closes on back`() {
        compose.setContent {
            TubikTheme(darkTheme = false) {
                Box(Modifier.size(1000.dp, 700.dp)) {
                    SettingsScreen(
                        destination,
                        controllers,
                        host,
                        onNavigate = { destination = it },
                        onBack = {},
                        twoPane = true,
                        onClose = { closed = true },
                    )
                }
            }
        }
        compose.onNodeWithText("Appearance").performClick()
        assertEquals(SettingsDestination.APPEARANCE, destination)
        compose.onNodeWithText("Theme").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        assertTrue(closed)
    }
}
