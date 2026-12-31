package com.github.libretube.shared.ui.settings

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.domain.settings.BooleanSetting
import com.github.libretube.domain.settings.StringSetting
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.ProtectedAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllersTest {
    private val storage = InMemoryAccessControlStorage()
    private val accessControl = AccessControl(storage)
    private val pin = ParentPinController(accessControl)
    private val safety = SafetyController(accessControl, pin)
    private val store = InMemorySettingsStore()
    private val effects = mutableListOf<SettingsEffect>()
    private val settings = SettingsController(store) { effects += it }

    @Test
    fun `weakening a safety switch changes nothing until the PIN is verified`() {
        val toggles =
            listOf(
                safety::setAllowlist to { storage.allowlistEnabled },
                safety::setMusicRemoval to { storage.musicRemovalEnabled },
                safety::setScreenPin to { storage.screenPinEnabled },
                safety::setSettingsLock to { storage.settingsPinLockEnabled },
            )
        accessControl.setPin("1234")
        for ((set, isOn) in toggles) {
            set(true)
            assertNull(pin.state)
            assertTrue(isOn())

            set(false)
            assertNotNull(pin.state)
            assertTrue(isOn())
            pin.dismiss()
            assertTrue(isOn())

            set(false)
            pin.submit("0000")
            assertTrue(isOn())
            pin.submit("1234")
            assertFalse(isOn())
        }
        assertFalse(safety.policy.allowlistEnabled || safety.policy.settingsPinLockEnabled)
    }

    @Test
    fun `locking Settings without a PIN sets one up first`() {
        safety.setSettingsLock(true)
        pin.dismiss()
        assertFalse(storage.settingsPinLockEnabled)

        safety.setSettingsLock(true)
        pin.submit(new = "1234", confirm = "1234")
        assertTrue(safety.policy.settingsPinLockEnabled)
    }

    @Test
    fun `the first PIN also locks the Settings, and a later one leaves that alone`() {
        safety.editPin()
        pin.dismiss()
        assertFalse(storage.settingsPinLockEnabled)

        safety.editPin()
        pin.submit(new = "1234", confirm = "1234")
        assertTrue(safety.policy.settingsPinLockEnabled)

        safety.setSettingsLock(false)
        pin.submit("1234")
        safety.editPin()
        pin.submit("1234", new = "5678", confirm = "5678")
        assertTrue(accessControl.checkPin("5678"))
        assertFalse(safety.policy.settingsPinLockEnabled)
    }

    @Test
    fun `reset and backup wait for the PIN`() {
        accessControl.setPin("1234")
        var ran = 0
        for (action in listOf(ProtectedAction.ResetSettings, ProtectedAction.BackupOrRestore)) {
            safety.runProtected(action) { ran++ }
            pin.dismiss()
        }
        assertEquals(0, ran)
        safety.runProtected(ProtectedAction.ResetSettings) { ran++ }
        pin.submit("1234")
        assertEquals(1, ran)
    }

    @Test
    fun `policy keys cannot be written as ordinary settings`() {
        val allowlist = BooleanSetting(PreferenceKeys.ALLOWLIST_ENABLED, false)
        assertThrows(IllegalArgumentException::class.java) { settings.write(allowlist, false) }
        assertTrue(store.getAll().isEmpty())
    }

    @Test
    fun `settings report the effects the host must run`() {
        settings.write(StringSetting(PreferenceKeys.THEME_MODE, "A"), "D")
        settings.write(StringSetting(PreferenceKeys.REQUIRED_NETWORK, "all"), "wifi")
        val history = BooleanSetting(PreferenceKeys.SEARCH_HISTORY_TOGGLE, true)
        settings.write(history, true)
        settings.write(history, false)
        settings.write(BooleanSetting("double_tap_seek", true), false)

        assertEquals(
            listOf(
                SettingsEffect.RESTART,
                SettingsEffect.RESCHEDULE_NOTIFICATIONS,
                SettingsEffect.CLEAR_SEARCH_HISTORY,
            ),
            effects,
        )
        assertFalse(settings.read(history))
    }

    private fun ruleSet(vararg ids: String): ChannelSettingSet {
        var stored = ids.joinToString(",")
        return ChannelSettingSet({ stored }, { stored = it })
    }

    @Test
    fun `channel rules gate adding an opt-out and clear without one`() {
        storage.musicRemovalDisabledChannels = setOf("UC_GONE")
        val rules = ChannelRuleSets(ruleSet("UC_A"), ruleSet(), ruleSet("UC_GONE"))
        val channels =
            ChannelRulesController(accessControl, pin, rules) {
                storage.musicRemovalDisabledChannels
            }
        channels.load(listOf(LocalSubscription("UC_A", name = "A")))
        accessControl.setPin("1234")
        val subscribed = channels.summary.subscribedWithRules.single()

        channels.setOptOut(subscribed, true)
        pin.dismiss()
        assertEquals(1, channels.summary.optOutCount)
        assertFalse(accessControl.isMusicRemovalDisabledForChannel("UC_A"))

        channels.setOptOut(subscribed, true)
        pin.submit("1234")
        assertEquals(2, channels.summary.optOutCount)
        assertTrue(accessControl.isMusicRemovalDisabledForChannel("UC_A"))

        channels.clear(channels.summary.orphanedWithRules.single())
        assertNull(pin.state)
        assertFalse(accessControl.isMusicRemovalDisabledForChannel("UC_GONE"))
        assertTrue(rules.muted.channelIds().isEmpty())
        assertTrue(channels.summary.orphanedWithRules.isEmpty())

        channels.setAudioOnly(subscribed, false)
        channels.setSeriesOnly(subscribed, true)
        assertEquals(setOf("UC_A"), rules.seriesOnly.channelIds())
        assertTrue(rules.audioOnly.channelIds().isEmpty())
        assertEquals(1, channels.summary.subscribedWithRules.size)
    }
}
