package com.github.libretube.ui.compose

import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.graphics.Color
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.settings.ChoiceRow
import com.github.libretube.shared.ui.settings.Option
import com.github.libretube.shared.ui.settings.Options
import com.github.libretube.shared.ui.settings.SettingsAction
import com.github.libretube.shared.ui.settings.StringSetting
import com.github.libretube.ui.dialogs.NavBarOptionsDialog
import com.github.libretube.ui.dialogs.RequireRestartDialog
import org.jetbrains.compose.resources.InternalResourceApi
import org.jetbrains.compose.resources.StringResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    class ThemedActivity : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
        }
    }

    @Before fun setUp() = PreferenceHelper.initialize(RuntimeEnvironment.getApplication())

    private val activity by lazy {
        Robolectric.buildActivity(ThemedActivity::class.java).create().get()
    }
    private val host by lazy { AndroidSettingsHost(activity) { _, _ -> } }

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
    fun `saving the navigation bar works without a parent fragment`() {
        val controller = Robolectric.buildActivity(ThemedActivity::class.java).create()
        val fragments = controller.get().supportFragmentManager
        val host = AndroidSettingsHost(controller.get()) { _, _ -> }
        controller.start().resume().visible()
        host.onAction(SettingsAction(PreferenceKeys.NAVBAR_ITEMS))
        fragments.executePendingTransactions()
        val dialog = fragments.fragments.filterIsInstance<NavBarOptionsDialog>().single()

        (dialog.requireDialog() as AlertDialog)
            .getButton(AlertDialog.BUTTON_POSITIVE)
            .performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(fragments.fragments.any { it is RequireRestartDialog })
    }

    @Test
    fun `reset clears preferences`() {
        PreferenceHelper.putString("some_key", "x")
        host.onAction(SettingsAction(PreferenceKeys.RESET_SETTINGS))
        assertEquals("", PreferenceHelper.getString("some_key", ""))
    }

    @Test
    fun `theme colors come from the Views theme`() {
        val expected = activity.getColor(R.color.red_md_theme_light_primary)
        val scheme = viewColorScheme(activity, dark = false)
        assertEquals(Color(expected), scheme.primary)
        listOf(scheme.surface, scheme.onSurface, scheme.surfaceContainerHigh, scheme.outline)
            .forEach { assertNotEquals(Color.Transparent, it) }
    }
}
