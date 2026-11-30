package com.github.libretube.shared.ui.channel

import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.settle
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.util.ChannelSettingSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelRulesTest {
    private val fixture = BrowseFixture()
    private val access = fixture.accessControl
    private val pin = ParentPinController(access)
    private val scope = CoroutineScope(SupervisorJob())
    private var mutedIds = ""
    private var notificationsOn = true
    private val changes = mutableListOf<Boolean>()
    private val rules =
        ChannelRules(scope, access, pin, ChannelSettingSet({ mutedIds }, { mutedIds = it })) {
            notificationsOn
        }

    @After fun tearDown() = fixture.close()

    private fun toggle() = rules.toggleMusicRemoval(AllowedChannel) { changes += it }

    private fun optOuts() = fixture.storage.musicRemovalDisabledChannels

    @Test
    fun `adding a Channel Opt-Out needs the Parent PIN`() {
        access.setPin("1234")
        toggle()
        assertNotNull(pin.state)
        pin.submit("0000")
        assertEquals(true, rules.removesMusic(AllowedChannel))
        assertEquals(emptySet<String>(), optOuts())
        pin.submit("1234")
        assertEquals(false, rules.removesMusic(AllowedChannel))
        assertEquals(setOf(AllowedChannel), optOuts())
        assertEquals(listOf(false), changes)
    }

    @Test
    fun `cancelling the Parent PIN leaves Music Removal on`() {
        access.setPin("1234")
        toggle()
        pin.dismiss()
        assertEquals(true, rules.removesMusic(AllowedChannel))
        assertEquals(emptySet<String>(), optOuts())
        assertEquals(emptyList<Boolean>(), changes)
    }

    @Test
    fun `removing a Channel Opt-Out needs no Parent PIN`() {
        access.setPin("1234")
        fixture.storage.musicRemovalDisabledChannels = setOf(AllowedChannel)
        toggle()
        assertNull(pin.state)
        assertEquals(emptySet<String>(), optOuts())
        assertEquals(listOf(true), changes)
    }

    @Test
    fun `there is no opt-out while Music Removal is off for all channels`() {
        fixture.storage.musicRemovalEnabled = false
        assertNull(rules.removesMusic(AllowedChannel))
        toggle()
        assertEquals(emptySet<String>(), optOuts())
    }

    @Test
    fun `unsubscribing drops the opt-out and undoing that doesn't bring it back`() {
        access.setPin("1234")
        val store =
            object : SubscriptionStore {
                override suspend fun isSubscribed(channelId: String) =
                    fixture.userData.isSubscribed(channelId)

                override suspend fun subscribe(channel: ChannelInfo) =
                    fixture.userData.subscribe(channel.id, channel.name, null, false)

                override suspend fun unsubscribe(channelId: String) =
                    fixture.userData.unsubscribe(channelId)
            }
        val channel = ChannelInfo(AllowedChannel, "Name")
        val subscriptions = CoroutineScope(SupervisorJob())
        val subscribe = SubscribeController(subscriptions, access, pin, store)
        runBlocking { subscribe.load(AllowedChannel) }
        subscribe.toggle(channel)
        subscriptions.settle()
        toggle()
        pin.submit("1234")
        assertEquals(false, rules.removesMusic(AllowedChannel))

        subscribe.toggle(channel)
        assertEquals(false, rules.removesMusic(AllowedChannel))
        pin.submit("1234")
        subscriptions.settle()
        assertEquals(true, rules.removesMusic(AllowedChannel))

        subscribe.undo()
        subscriptions.settle()
        assertEquals(true, rules.removesMusic(AllowedChannel))
        assertEquals(emptySet<String>(), optOuts())
    }

    @Test
    fun `notifications are muted without the Parent PIN`() {
        access.setPin("1234")
        assertEquals(true, rules.notifies(AllowedChannel))
        rules.toggleNotifications(AllowedChannel)
        assertEquals(false, rules.notifies(AllowedChannel))
        assertEquals(AllowedChannel, mutedIds)
        rules.toggleNotifications(AllowedChannel)
        assertEquals("", mutedIds)
        assertNull(pin.state)
        notificationsOn = false
        assertNull(rules.notifies(AllowedChannel))
    }
}
