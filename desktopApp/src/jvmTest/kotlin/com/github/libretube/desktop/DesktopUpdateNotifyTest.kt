package com.github.libretube.desktop

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopUpdateNotifyTest {
    @Test
    fun `notifications stay off when the setting is disabled or the version was already shown`() {
        val settings = InMemorySettingsStore()
        assertTrue(shouldNotifyDesktopUpdate(settings, "0.6.0"))

        markDesktopUpdateNotified(settings, "0.6.0")
        assertFalse(shouldNotifyDesktopUpdate(settings, "0.6.0"))
        assertTrue(shouldNotifyDesktopUpdate(settings, "0.6.1"))

        settings.putBoolean(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, false)
        assertFalse(shouldNotifyDesktopUpdate(settings, "0.6.1"))
    }
}
