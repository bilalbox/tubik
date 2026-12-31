package com.github.libretube.ui.compose

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.settings.StringSetting
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.settings.ChoiceRow
import com.github.libretube.shared.ui.settings.Option
import com.github.libretube.shared.ui.settings.Options
import com.github.libretube.shared.ui.settings.SettingsAction
import com.github.libretube.shared.ui.settings.SettingsEffect
import com.github.libretube.shared.ui.theme.resolveAccentColorScheme
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.ThemedActivity
import org.jetbrains.compose.resources.InternalResourceApi
import org.jetbrains.compose.resources.StringResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class AndroidSettingsHostTest {
    @Before fun setUp() = PreferenceHelper.initialize(RuntimeEnvironment.getApplication())

    private val activity by lazy {
        Robolectric.buildActivity(ThemedActivity::class.java).create().get()
    }
    private val host by lazy { AndroidSettingsHost(activity) }

    @OptIn(InternalResourceApi::class)
    private val title = StringResource("string:title", "title", emptySet())

    private fun row(key: String) =
        ChoiceRow(title, StringSetting(key, ""), Options.Fixed(Option("my")))

    @Test
    fun `device defaults match the values the old screens used`() {
        assertEquals("portrait", host.platformDefaults.orientation)
        assertEquals("1", host.platformDefaults.gridColumns)
        assertEquals("2", host.platformDefaults.gridColumnsLandscape)
    }

    @Test
    fun `subtitle languages start with none and have unique values`() {
        val options = host.options(row(PreferenceKeys.DEFAULT_SUBTITLE)).orEmpty()
        assertEquals("", options.first().value)
        assertTrue(options.size > 10)
        assertEquals(options.size, options.distinctBy { it.value }.size)
        assertNull(host.options(row("theme_toggle")))
    }

    @Test
    fun `languages are managed by Android where it supports that`() {
        assertEquals(emptyList<Option>(), host.options(row(PreferenceKeys.LANGUAGE)))
        host.onAction(SettingsAction(PreferenceKeys.CAPTION_SETTINGS))
        assertEquals(
            android.provider.Settings.ACTION_CAPTIONING_SETTINGS,
            shadowOf(activity).nextStartedActivity.action,
        )
    }

    @Test
    @Config(sdk = [30])
    fun `older Android gets a language list without Material You`() {
        val languages = host.options(row(PreferenceKeys.LANGUAGE)).orEmpty()
        assertEquals("sys", languages.first().value)
        assertEquals(languages.size, languages.distinctBy { it.value }.size)
        assertEquals(emptyList<Option>(), host.options(row(PreferenceKeys.ACCENT_COLOR)))
    }

    @Test
    fun `the tabs, the error and the restart are dialogs of the activity`() {
        host.onAction(SettingsAction(PreferenceKeys.NAVBAR_ITEMS))
        assertEquals(ActivityDialog.Tabs, activity.dialogs.current)
        host.onEffect(SettingsEffect.RESTART)
        assertEquals(ActivityDialog.Restart, activity.dialogs.current)
        PreferenceHelper.saveErrorLog("log")
        host.onAction(SettingsAction("crashlog"))
        assertEquals(ActivityDialog.ErrorLog("log"), activity.dialogs.current)
    }

    @Test
    fun `reset clears preferences`() {
        PreferenceHelper.putString("some_key", "x")
        host.onAction(SettingsAction(PreferenceKeys.RESET_SETTINGS))
        assertEquals("", PreferenceHelper.getString("some_key", ""))
    }

    @Test
    fun `colors are the shared ones for every accent`() {
        for (accent in listOf("tubik", "red", "blue", "yellow", "green", "purple", "violet")) {
            for (isPure in listOf(false, true)) {
                PreferenceHelper.putString(PreferenceKeys.ACCENT_COLOR, accent)
                PreferenceHelper.putBoolean(PreferenceKeys.PURE_THEME, isPure)
                for (dark in listOf(false, true)) {
                    val expected = resolveAccentColorScheme(accent, dark, isPure)
                    // schemes have no equals, but print all of their colors
                    assertEquals(
                        "$expected",
                        "${appColorScheme(activity, dark)}",
                    )
                }
            }
        }
    }
}
