package com.github.libretube.shared.ui.app

import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLockTest {
    private val storage = InMemoryAccessControlStorage()
    private val accessControl = AccessControl(storage)
    private val lock = SettingsLock(accessControl)
    private var cancelled = 0

    private fun usePin() {
        accessControl.setPin("1234")
        storage.settingsPinLockEnabled = true
    }

    private fun request() = lock.request { cancelled++ }

    @Test
    fun `the Settings open directly while they aren't locked`() {
        request()
        assertTrue(lock.isUnlocked)
        assertNull(lock.pin.state)
    }

    @Test
    fun `only the right PIN opens them`() {
        usePin()
        request()
        // such as when the app comes back to the front
        request()
        assertEquals(0, cancelled)
        lock.pin.submit("0000")
        assertFalse(lock.isUnlocked)
        lock.pin.submit("1234")
        assertTrue(lock.isUnlocked)
        lock.lock()
        assertFalse(lock.isUnlocked)
    }

    @Test
    fun `without the PIN they stay closed`() {
        usePin()
        request()
        lock.pin.dismiss()
        assertFalse(lock.isUnlocked)
        assertEquals(1, cancelled)
    }

    @Test
    fun `an update is offered once, and only when they are open`() {
        usePin()
        lock.offerUpdate()
        assertFalse(lock.takeUpdate())
        request()
        assertFalse(lock.takeUpdate())
        lock.pin.submit("1234")
        assertTrue(lock.takeUpdate())
        assertFalse(lock.takeUpdate())
        lock.offerUpdate()
        lock.lock()
        request()
        lock.pin.submit("1234")
        assertFalse(lock.takeUpdate())
    }

    @Test
    fun `being recreated keeps them open or closed`() {
        fun restored() = SettingsLock(accessControl).apply { restore(lock.save()) }
        usePin()
        lock.offerUpdate()
        assertFalse(restored().isUnlocked)
        request()
        lock.pin.submit("1234")
        assertTrue(restored().isUnlocked)
        assertTrue(restored().takeUpdate())
        lock.restore(emptyList())
        assertFalse(lock.isUnlocked)
    }
}
