package com.github.libretube.shared.ui.channel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The Channel Opt-Out, which needs the Parent PIN, and the notifications of a channel. */
class ChannelRules(
    scope: CoroutineScope,
    private val accessControl: AccessControl,
    private val pin: PinPromptAdapter,
    private val muted: ChannelSettingSet,
    private val areNotificationsOn: () -> Boolean,
) {
    /** Rules are read from where they are stored, so that no change elsewhere is missed. */
    private var changes by mutableIntStateOf(0)

    init {
        // unsubscribing drops the opt-out
        scope.launch { accessControl.musicRemovalRevision.collect { changes++ } }
    }

    fun onShown() {
        changes++
    }

    /** Whether music is removed, or null while Music Removal is off for all channels. */
    fun removesMusic(channelId: String): Boolean? {
        changes
        if (!accessControl.policy.musicRemovalEnabled) return null
        return accessControl.isMusicRemovalEnabledForChannel(channelId)
    }

    /** [onChanged] tells whether music is removed now; it isn't called if the PIN is cancelled. */
    fun toggleMusicRemoval(channelId: String, onChanged: (Boolean) -> Unit) {
        // the button may still be visible from before Music Removal was turned off
        val enable = !(removesMusic(channelId) ?: return onShown())
        accessControl.apply(PolicyChange.SetChannelMusicRemoval(channelId, enable), pin) {
            changes++
            onChanged(enable)
        }
    }

    /** Whether the user is notified of new videos, or null if notifications are off altogether. */
    fun notifies(channelId: String): Boolean? {
        changes
        return if (areNotificationsOn()) !muted.isEnabled(channelId) else null
    }

    fun toggleNotifications(channelId: String) {
        muted.set(channelId, !muted.isEnabled(channelId))
        changes++
    }
}
