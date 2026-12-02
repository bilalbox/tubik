package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.util.AccessControl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SettingsActivityTest {
    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
    }

    @After
    fun clear() {
        // a frame that is still awaited would keep every later test in this process from getting
        // one
        shadowOf(Looper.getMainLooper()).idle()
        PreferenceHelper.authStore.clear()
        PreferenceHelper.settingsStore.clear()
    }

    private fun lock() {
        AccessControl.instance.setPin("1234")
        PreferenceHelper.putBoolean(PreferenceKeys.SETTINGS_PIN_LOCK_ENABLED, true)
    }

    // Not resumed: that loads subscriptions from the real database.
    private fun create(redirect: String? = null, state: Bundle? = null) =
        Robolectric.buildActivity(
                SettingsActivity::class.java,
                Intent().putExtra(SettingsActivity.REDIRECT_KEY, redirect),
            )
            .create(state)

    @Test
    fun `Settings opens directly while it is not locked`() {
        assertTrue(create().get().unlocked)
    }

    @Test
    fun `locked Settings stays closed until the PIN is verified`() {
        lock()
        val activity = create().get()
        assertFalse(activity.unlocked)
        activity.controllers.pin.submit("0000")
        assertFalse(activity.unlocked)
        activity.controllers.pin.submit("1234")
        assertTrue(activity.unlocked)
    }

    @Test
    fun `dismissing the PIN dialog leaves Settings`() {
        lock()
        val activity = create().get()
        activity.controllers.pin.dismiss()
        assertTrue(activity.isFinishing)
        assertFalse(activity.unlocked)
    }

    @Test
    fun `an update redirect does not bypass the lock`() {
        lock()
        val controller = create(SettingsActivity.REDIRECT_TO_UPDATE_SETTINGS)
        controller.newIntent(
            Intent()
                .putExtra(
                    SettingsActivity.REDIRECT_KEY,
                    SettingsActivity.REDIRECT_TO_UPDATE_SETTINGS,
                ),
        )
        assertFalse(controller.get().unlocked)
        assertNull(controller.get().dialogs.current)
    }

    @Test
    fun `an update redirect opens the update dialog once Settings is open`() {
        val activity = create(SettingsActivity.REDIRECT_TO_UPDATE_SETTINGS).get()
        assertTrue(activity.dialogs.current is ActivityDialog.Update)
    }

    @Test
    fun `recreation keeps the page and the unlocked state, but never unlocks`() {
        val unlockedState = Bundle()
        create(SettingsActivity.REDIRECT_TO_INTENT_SETTINGS).saveInstanceState(unlockedState)
        lock()
        val restored = create(state = unlockedState).get()
        assertTrue(restored.unlocked)
        assertEquals(SettingsDestination.HISTORY, restored.destination)

        val lockedState = Bundle()
        create().saveInstanceState(lockedState)
        assertFalse(create(state = lockedState).get().unlocked)
    }

    @Test
    fun `back returns to the main page before leaving`() {
        val activity = create(SettingsActivity.REDIRECT_TO_INTENT_SETTINGS).start().get()
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(SettingsDestination.MAIN, activity.destination)
        assertFalse(activity.isFinishing)
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)
    }
}
