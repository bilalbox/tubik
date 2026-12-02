package com.github.libretube.ui.base

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import android.view.ContextThemeWrapper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.text.parseAsHtml
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.helpers.NavBarHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.dialogs.LinkApp
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.ui.activities.AboutActivity
import com.github.libretube.ui.activities.SettingsActivity
import com.github.libretube.ui.activities.toTextWithoutLinks
import com.github.libretube.util.AccessControl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

private const val LINK = "https://a.example"
private const val PIN = "1234"

@RunWith(RobolectricTestRunner::class)
class ActivityDialogsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val controller by lazy { Robolectric.buildActivity(ThemedActivity::class.java).setup() }
    private val activity
        get() = controller.get()

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
        PreferenceHelper.putBoolean(PreferenceKeys.ALLOWLIST_ENABLED, true)
        AccessControl.instance.setPin(PIN)
    }

    @After
    fun tearDown() {
        PreferenceHelper.settingsStore.clear()
        PreferenceHelper.authStore.clear()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun open(from: Context = activity) {
        IntentHelper.openLinkFromHref(from, LINK)
        idle()
    }

    private val opened
        get() = shadowOf(context).nextStartedActivity?.dataString

    private fun addBrowser() {
        val browser = ComponentName("a.browser", "Browser")
        val filter = IntentFilter(Intent.ACTION_VIEW)
        filter.addCategory(Intent.CATEGORY_DEFAULT)
        filter.addDataScheme("https")
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(browser)
        packages.addIntentFilterForActivity(browser, filter)
    }

    @Test
    fun `a link is opened once the PIN is right`() {
        open()
        assertNull(opened)
        activity.pin.submit("0000")
        assertNull(opened)
        compose.onNodeWithText("Cancel", ignoreCase = true).assertExists()
        activity.pin.submit(PIN)
        idle()
        assertEquals(LINK, opened)
        assertNull(activity.pin.state)
    }

    @Test
    fun `a link isn't opened once the PIN is cancelled`() {
        open()
        compose.onNodeWithText("Cancel", ignoreCase = true).performClick()
        idle()
        assertNull(activity.pin.state)
        activity.pin.submit(PIN)
        assertNull(opened)
    }

    @Test
    fun `only an activity can ask, and nothing is allowed without one`() {
        open(ContextThemeWrapper(activity, 0))
        assertNotNull(activity.pin.state)
        activity.pin.dismiss()
        open(context)
        assertNull(activity.pin.state)
        controller.pause().stop().destroy()
        open(activity)
        assertNull(activity.pin.state)
        assertNull(opened)
    }

    @Test
    fun `what the PIN was asked for is forgotten with the activity`() {
        open()
        val old = activity
        controller.recreate()
        idle()
        assertNull(old.pin.state)
        assertNull(activity.pin.state)
        old.pin.submit(PIN)
        activity.pin.submit(PIN)
        idle()
        assertNull(opened)
    }

    @Test
    fun `apps are only offered once the PIN is right, and not again later`() {
        addBrowser()
        open()
        assertNull(activity.dialogs.current)
        activity.pin.submit(PIN)
        idle()
        assertEquals(ActivityDialog.LinkChooser(LINK), activity.dialogs.current)
        assertNull(opened)
        controller.recreate()
        idle()
        assertNull(activity.dialogs.current)
    }

    @Test
    fun `the chosen app opens the link`() {
        activity.dialogs.show(ActivityDialog.LinkChooser(LINK))
        activity.dialogs.openWith(LinkApp("a.browser", "A browser", null), LINK)
        val intent = shadowOf(context).nextStartedActivity
        assertEquals("a.browser", intent.`package`)
        assertEquals(LINK, intent.dataString)
        assertNull(activity.dialogs.current)
    }

    @Test
    fun `the error is told once, also if the activity is recreated`() {
        PreferenceHelper.saveErrorLog("stack trace")
        activity.dialogs.showErrorLog()
        idle()
        assertEquals("", PreferenceHelper.getErrorLog())
        controller.recreate()
        idle()
        assertEquals(ActivityDialog.ErrorLog("stack trace"), activity.dialogs.current)
        compose.onNodeWithText("stack trace").assertExists()
    }

    @Test
    fun `saving the tabs writes them and asks to restart`() {
        PreferenceHelper.putString(PreferenceKeys.NAVBAR_ITEMS, "1,0,-3,2")
        PreferenceHelper.putInt(PreferenceKeys.START_FRAGMENT, 1)
        activity.dialogs.show(ActivityDialog.Tabs)
        idle()
        compose.onNodeWithText("OK", ignoreCase = true).performClick()
        idle()
        assertEquals("1,0,-3,2", PreferenceHelper.getString(PreferenceKeys.NAVBAR_ITEMS, ""))
        assertEquals(1, PreferenceHelper.getInt(PreferenceKeys.START_FRAGMENT, -1))
        assertEquals(ActivityDialog.Restart, activity.dialogs.current)
        NavBarHelper.save(NavBarHelper.tabs().copy(start = TubikTab.DOWNLOADS))
        assertEquals(3, PreferenceHelper.getInt(PreferenceKeys.START_FRAGMENT, -1))
    }

    @Test
    fun `the settings have one PIN for everything`() {
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).create().get()
        assertSame(settings.pin, settings.controllers.pin)
        assertSame(settings.pin, settings.dialogs.pin)
    }

    @Test
    fun `About leads out of the app only with the PIN`() {
        val about = Robolectric.buildActivity(AboutActivity::class.java).setup().get()
        about.host.openLink(LINK)
        idle()
        assertNotNull(about.pin.state)
        about.pin.dismiss()
        about.host.share(LINK)
        idle()
        assertNotNull(about.pin.state)
        about.pin.dismiss()
        about.host.copyLink(LINK)
        idle()
        assertNotNull(about.pin.state)
        about.pin.dismiss()
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        assertNull(clipboard.primaryClip)
        idle()
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test
    fun `the license has no links that could be opened without the PIN`() {
        val text = "<b>GNU</b> <a href=\"$LINK\">link</a>".parseAsHtml().toTextWithoutLinks()
        assertEquals("GNU link", text.text.trim())
        assertTrue(text.getLinkAnnotations(0, text.length).isEmpty())
        assertEquals(1, text.spanStyles.size)
        val about = Robolectric.buildActivity(AboutActivity::class.java).create().get()
        val license = about.host.license()
        assertTrue(license.length > 1000)
        assertTrue(license.getLinkAnnotations(0, license.length).isEmpty())
    }
}
