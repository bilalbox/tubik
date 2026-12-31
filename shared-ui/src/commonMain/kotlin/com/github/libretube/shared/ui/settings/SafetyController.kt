package com.github.libretube.shared.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PolicyChange
import com.github.libretube.util.ProtectedAction

/** Safety switches. [policy] only ever shows what [AccessControl] actually applied. */
class SafetyController(
    private val accessControl: AccessControl,
    private val pin: ParentPinController,
) {
    var policy by mutableStateOf(accessControl.policy)
        private set

    fun refresh() {
        policy = accessControl.policy
    }

    fun setAllowlist(enabled: Boolean) = apply(PolicyChange.SetAllowlist(enabled))

    fun setMusicRemoval(enabled: Boolean) = apply(PolicyChange.SetMusicRemoval(enabled))

    fun setScreenPin(enabled: Boolean) = apply(PolicyChange.SetScreenPin(enabled))

    /** Locking Settings is meaningless without a PIN, so one is set up first. */
    fun setSettingsLock(enabled: Boolean) {
        if (enabled && !accessControl.policy.isPinSet) {
            pin.requestSetup { apply(PolicyChange.SetSettingsPinLock(true)) }
        } else {
            apply(PolicyChange.SetSettingsPinLock(enabled))
        }
    }

    /**
     * A new PIN also locks the Settings, which are only a tap away. That can be turned off again.
     */
    fun editPin() {
        if (accessControl.policy.isPinSet) pin.requestChange(::refresh)
        else pin.requestSetup { apply(PolicyChange.SetSettingsPinLock(true)) }
    }

    fun runProtected(action: ProtectedAction, onAuthorized: () -> Unit) =
        accessControl.authorize(action, pin, onAuthorized = onAuthorized)

    private fun apply(change: PolicyChange) =
        accessControl.apply(change, pin, onCancelled = ::refresh) { policy = it }
}
