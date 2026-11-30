package com.github.libretube.shared.ui.channel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.ProtectedAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class ChannelInfo(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val isVerified: Boolean = false,
)

interface SubscriptionStore {
    suspend fun isSubscribed(channelId: String): Boolean

    suspend fun subscribe(channel: ChannelInfo)

    suspend fun unsubscribe(channelId: String)
}

/**
 * Subscribing and unsubscribing. Subscriptions are the Allowed Channels, so they can't be changed
 * while the Allowlist is on, and unsubscribing needs the Parent PIN.
 */
class SubscribeController(
    private val scope: CoroutineScope,
    private val accessControl: AccessControl,
    private val pin: PinPromptAdapter,
    private val store: SubscriptionStore,
) {
    private val subscribed = mutableStateMapOf<String, Boolean>()

    /** The channel that was just unsubscribed and can be subscribed to again. */
    var undoable by mutableStateOf<ChannelInfo?>(null)
        private set

    val canChange: Boolean
        get() = accessControl.policy.canModifySubscriptions

    /** Whether the channel is subscribed, or null while that isn't known. */
    fun isSubscribed(channelId: String): Boolean? = subscribed[channelId]

    suspend fun load(channelId: String) {
        attempt { store.isSubscribed(channelId) }?.let { subscribed[channelId] = it }
    }

    /** Call whenever the screen is shown again: subscriptions may have changed elsewhere. */
    fun onShown() {
        subscribed.keys.toList().forEach { scope.launch { load(it) } }
    }

    fun toggle(channel: ChannelInfo) {
        val subscribe = !(subscribed[channel.id] ?: return)
        // the button may still be visible from before the Allowlist was turned on
        if (!canChange) return
        accessControl.authorize(ProtectedAction.ChangeSubscription(subscribe), pin) {
            change(channel, subscribe)
        }
    }

    private fun change(channel: ChannelInfo, subscribe: Boolean) {
        subscribed[channel.id] = subscribe
        undoable = channel.takeIf { !subscribe }
        scope.launch {
            val done = attempt {
                if (subscribe) store.subscribe(channel) else store.unsubscribe(channel.id)
            }
            if (done == null) {
                subscribed[channel.id] = !subscribe
                if (undoable == channel) undoable = null
            }
        }
    }

    fun undo() {
        val channel = undoable ?: return
        if (canChange) change(channel, subscribe = true)
        undoable = null
    }

    fun onUndoDismissed(channel: ChannelInfo) {
        if (undoable == channel) undoable = null
    }
}
