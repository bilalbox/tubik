package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.ImportFormat
import com.github.libretube.shared.ui.about.NoAbout
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val storage =
        InMemoryAccessControlStorage(
            allowlistEnabled = true,
            musicRemovalEnabled = true,
            musicRemovalDisabledChannels = setOf("UC_GONE"),
        )
    private val accessControl = AccessControl(storage)
    private val pin = ParentPinController(accessControl)
    private val safety = SafetyController(accessControl, pin)
    private val store = InMemorySettingsStore()
    private val actions = mutableListOf<String>()
    private val requests = mutableListOf<BackupRequest>()
    private var audioOnly = "UC_A"
    private var destination by mutableStateOf(SettingsDestination.MAIN)
    private val none = ChannelSettingSet({ "" }, {})
    private val channelRules =
        ChannelRulesController(
            accessControl,
            pin,
            ChannelRuleSets(ChannelSettingSet({ audioOnly }, { audioOnly = it }), none, none),
        ) {
            storage.musicRemovalDisabledChannels
        }
    private var supported = AppSettings.OnAndroid
    private val host =
        object : SettingsHost {
            override val updateSummary = "v1"
            override val showCrashLog = false
            override val supportedSettings
                get() = supported

            override val platformDefaults = PlatformDefaults("portrait", "1", "2")

            override fun options(row: ChoiceRow): List<Option>? = null

            override fun onAction(row: SettingsAction) {
                actions += row.key
            }

            override fun onBackup(request: BackupRequest) {
                requests += request
            }

            override fun onAutoUpdateChange(enabled: Boolean) {
                actions += "auto=$enabled"
            }
        }

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        channelRules.load(listOf(LocalSubscription("UC_A", name = "Alpha")))
    }

    private fun show(start: SettingsDestination) {
        destination = start
        val controllers =
            SettingsControllers(
                SettingsController(store) {},
                safety,
                channelRules,
                pin,
            )
        compose.setContent {
            TubikTheme(darkTheme = false) {
                Box(Modifier.requiredSize(400.dp, 700.dp)) {
                    SettingsScreen(
                        destination,
                        controllers,
                        host,
                        NoAbout,
                        SettingsNavigation({ destination = it }, {}),
                    )
                }
                ParentPinDialog(pin)
            }
        }
    }

    private fun row(text: String) = compose.run {
        onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        onAllNodes(hasText(text)).onFirst()
    }

    private fun toggle(text: String) = compose.run {
        onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        onNode(hasText(text) and isToggleable())
    }

    private fun press(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun `only supported settings are shown, and a section left on its own has no heading`() {
        val page = audioVideoPage()
        assertEquals(page, page.supportedBy(host))

        supported = setOf(AppSettings.AudioQuality)
        val section = page.supportedBy(host).sections.single()
        assertEquals(listOf(AppSettings.AudioQuality.key), section.rows.map { it.key })
        assertNull(section.title)
    }

    @Test
    fun `turning the Allowlist off shows the PIN dialog and only then changes`() {
        accessControl.setPin("1234")
        show(SettingsDestination.SAFETY)

        toggle("Allowlist").performClick()
        press("Cancel")
        toggle("Allowlist").assertIsOn()
        assertTrue(storage.allowlistEnabled)

        toggle("Allowlist").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("0000")
        press("OK")
        compose.onNodeWithText("Incorrect Parent PIN").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("1234")
        press("OK")
        toggle("Allowlist").assertIsOff()
        assertFalse(storage.allowlistEnabled)
    }

    @Test
    fun `setting up and changing the PIN`() {
        show(SettingsDestination.SAFETY)
        row("Set Parent PIN").performClick()
        press("OK")
        compose.onNodeWithText("Please enter a Parent PIN").assertExists()
        press("Cancel")
        row("Set Parent PIN").performClick()
        compose.onNode(hasSetTextAction() and hasText("Parent PIN")).performTextInput("1")
        compose.onNode(hasSetTextAction() and hasText("Confirm Parent PIN")).performTextInput("2")
        press("OK")
        compose.onNodeWithText("PINs do not match").assertExists()
        press("Cancel")
        accessControl.setPin("1234")
        pin.requestChange()
        compose.onNode(hasSetTextAction() and hasText("New Parent PIN")).assertExists()
    }

    @Test
    fun `backup waits for the PIN`() {
        accessControl.setPin("1234")
        show(SettingsDestination.BACKUP)
        row("Restore").performClick()
        assertTrue(requests.isEmpty())
        compose.onNode(hasSetTextAction()).performTextInput("1234")
        press("OK")
        compose.waitForIdle()
        assertEquals(listOf(BackupRequest(BackupAction.RESTORE)), requests)
    }

    @Test
    fun `export asks for a format and remembers the timestamp choice`() {
        show(SettingsDestination.BACKUP)
        row("Export subscriptions").performClick()
        press("FreeTube")
        compose.onNode(isToggleable()).performClick()
        press("Cancel")
        assertTrue(requests.isEmpty())

        row("Export subscriptions").performClick()
        press("FreeTube")
        press("OK")
        compose.waitForIdle()
        assertEquals(
            listOf(
                BackupRequest(
                    BackupAction.EXPORT_SUBSCRIPTIONS,
                    ImportFormat.FREETUBE,
                    includeTimestamp = true,
                ),
            ),
            requests,
        )
    }

    @Test
    fun `backup contains only the chosen sections`() {
        show(SettingsDestination.BACKUP)
        row("Backup").performClick()
        press("Preferences")
        press("OK")
        compose.waitForIdle()
        assertEquals(
            BackupSection.entries.toSet() - BackupSection.PREFERENCES,
            requests.single().sections,
        )
    }

    @Test
    fun `reset asks for confirmation, then the PIN`() {
        accessControl.setPin("1234")
        show(SettingsDestination.GENERAL)
        row("Restore defaults").performClick()
        press("OK")
        compose.onNodeWithText("Enter Parent PIN").assertExists()
        press("Cancel")
        assertTrue(actions.isEmpty())
    }

    @Test
    fun `editors store values and dependent rows follow their switch`() {
        show(SettingsDestination.PLAYER)
        row("Seek increment").performClick()
        press("OK")
        assertEquals("10.0", store.getString(PreferenceKeys.SEEK_INCREMENT, ""))

        row("Preloading").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("x")
        press("OK")
        compose.onNodeWithText("Invalid input").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("80")
        press("OK")
        assertEquals("80", store.getString(PreferenceKeys.BUFFERING_GOAL, ""))
    }

    @Test
    fun `choices and times`() {
        show(SettingsDestination.APPEARANCE)
        row("Theme").performClick()
        press("Dark")
        assertEquals("D", store.getString(PreferenceKeys.THEME_MODE, ""))

        store.putBoolean(PreferenceKeys.NOTIFICATION_TIME_ENABLED, true)
        destination = SettingsDestination.NOTIFICATIONS
        row("Start time").performClick()
        press("OK")
        assertEquals("12:00", store.getString(PreferenceKeys.NOTIFICATION_START_TIME, ""))
    }

    @Test
    fun `channel rules expand, toggle and clear`() {
        show(SettingsDestination.CHANNEL_RULES)
        row("Alpha").performClick()
        toggle("Play as audio by default").performClick()
        compose.waitForIdle()
        assertEquals("", audioOnly)
        row("Alpha").performClick()
        row("UC_GONE").performClick()
        row("Clear rules").performClick()
        compose.waitForIdle()
        assertTrue(storage.musicRemovalDisabledChannels.isEmpty())
    }

    @Test
    fun `every page opens`() {
        show(SettingsDestination.MAIN)
        for (page in SettingsDestination.entries) {
            destination = page
            compose.waitForIdle()
        }
        destination = SettingsDestination.UPDATES
        toggle("Check for updates automatically").performClick()
        toggle("Notify when updates are available").performClick()
        compose.waitForIdle()
        assertEquals(false, store.getBoolean(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, true))
        destination = SettingsDestination.SAFETY
        row("Channel rules").performClick()
        compose.waitForIdle()
        assertEquals(SettingsDestination.CHANNEL_RULES, destination)
        assertEquals(listOf("auto=false"), actions)
    }

    @Test
    fun `the first page lists all others and says what is on`() {
        show(SettingsDestination.MAIN)
        compose.onNodeWithText("On: Allowlist, Music Removal").assertExists()
        compose.onNodeWithText("v1").assertExists()
        row("About").performClick()
        assertEquals(SettingsDestination.ABOUT, destination)
        accessControl.setPin("1234")
        storage.allowlistEnabled = false
        storage.musicRemovalEnabled = false
        safety.refresh()
        destination = SettingsDestination.MAIN
        compose.onNodeWithText("Everything is off").assertExists()
    }

    @Test
    fun `times are stored as HH mm`() {
        assertEquals("08:05", formatTime(8, 5))
    }
}
