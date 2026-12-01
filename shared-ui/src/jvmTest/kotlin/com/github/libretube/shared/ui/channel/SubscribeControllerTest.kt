package com.github.libretube.shared.ui.channel

import com.github.libretube.shared.ui.browse.ChannelOption
import com.github.libretube.shared.ui.browse.ChannelOptionsState
import com.github.libretube.shared.ui.browse.channelOptions
import com.github.libretube.shared.ui.browse.uiScope
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscribeControllerTest {
    private val storage = InMemoryAccessControlStorage()
    private val access = AccessControl(storage, { emptySet() })
    private val pin = ParentPinController(access)
    private val scope = uiScope(Job())
    private val subscribed = mutableSetOf("a")
    private var fails = false
    private val store =
        object : SubscriptionStore {
            override suspend fun isSubscribed(channelId: String) = channelId in subscribed

            override suspend fun subscribe(channel: ChannelInfo) {
                check(!fails)
                subscribed += channel.id
            }

            override suspend fun unsubscribe(channelId: String) {
                check(!fails)
                subscribed -= channelId
            }
        }
    private val controller = SubscribeController(scope, access, pin, store)
    private val a = ChannelInfo("a", "A")
    private val b = ChannelInfo("b", "B")

    private fun settle() = runBlocking { scope.coroutineContext.job.children.forEach { it.join() } }

    private fun load() = runBlocking {
        controller.load("a")
        controller.load("b")
    }

    private fun toggle(channel: ChannelInfo) {
        controller.toggle(channel)
        settle()
    }

    @Test
    fun `unsubscribing needs the Parent PIN, subscribing doesn't`() {
        access.setPin("1234")
        load()
        toggle(b)
        assertNull(pin.state)
        assertTrue("b" in subscribed)

        toggle(a)
        assertNotNull(pin.state)
        assertTrue("a" in subscribed)
        assertEquals(true, controller.isSubscribed("a"))
        pin.submit("0000")
        settle()
        assertTrue("a" in subscribed)
        pin.submit("1234")
        settle()
        assertFalse("a" in subscribed)
        assertEquals(false, controller.isSubscribed("a"))
    }

    @Test
    fun `cancelling the Parent PIN changes nothing`() {
        access.setPin("1234")
        load()
        toggle(a)
        pin.dismiss()
        settle()
        assertTrue("a" in subscribed)
        assertNull(controller.undoable)
    }

    @Test
    fun `nothing can be changed while the Allowlist is on`() {
        load()
        storage.allowlistEnabled = true
        assertFalse(controller.canChange)
        toggle(a)
        toggle(b)
        assertEquals(setOf("a"), subscribed)
    }

    @Test
    fun `unsubscribing can be undone`() {
        load()
        toggle(a)
        assertFalse("a" in subscribed)
        assertEquals(a, controller.undoable)
        controller.undo()
        settle()
        assertTrue("a" in subscribed)
        assertNull(controller.undoable)
    }

    @Test
    fun `undo doesn't add an Allowed Channel after the Allowlist was turned on`() {
        load()
        toggle(a)
        storage.allowlistEnabled = true
        controller.undo()
        settle()
        assertFalse("a" in subscribed)
        assertNull(controller.undoable)
    }

    @Test
    fun `a failed change is taken back`() {
        load()
        fails = true
        toggle(a)
        assertEquals(true, controller.isSubscribed("a"))
        assertNull(controller.undoable)
    }

    @Test
    fun `nothing happens before it is known whether the channel is subscribed`() {
        toggle(a)
        assertEquals(setOf("a"), subscribed)
        assertNull(controller.isSubscribed("a"))
    }

    @Test
    fun `changes made elsewhere are noticed`() {
        load()
        subscribed -= "a"
        controller.onShown()
        settle()
        assertEquals(false, controller.isSubscribed("a"))
    }

    @Test
    fun `a dismissed snackbar ends only its own undo`() {
        load()
        toggle(b)
        toggle(a)
        toggle(b)
        controller.onUndoDismissed(a)
        assertEquals(b, controller.undoable)
        controller.onUndoDismissed(b)
        assertNull(controller.undoable)
    }

    @Test
    fun `groups and Feed Scope are only offered for subscriptions`() {
        val state = ChannelOptionsState(isSubscribed = true, isSeriesOnly = false, false)
        assertEquals(ChannelOption.entries, channelOptions(state))
        val others = channelOptions(state.copy(isSubscribed = false))
        assertFalse(ChannelOption.ADD_TO_GROUP in others)
        assertFalse(ChannelOption.FEED_SCOPE in others)
        assertTrue(ChannelOption.AUDIO_ONLY_DEFAULT in others)
    }
}
