package com.github.libretube.shared.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ProtectedAction

private const val UNLOCKED = "unlocked"
private const val UPDATE = "update"

/**
 * Whether the Settings may be seen. They lock as soon as another screen is shown, but stay open
 * while the window or activity is recreated.
 */
class SettingsLock(private val accessControl: AccessControl = AccessControl.instance) {
    /** Only for the Settings, which show it. */
    val pin = ParentPinController(accessControl)

    var isUnlocked by mutableStateOf(false)
        private set

    /** Whether an update is offered once the Settings are open. */
    private var offersUpdate = false

    /** Asks for the Parent PIN if it is needed. Does nothing while it is already asked for. */
    fun request(onCancelled: () -> Unit) {
        if (isUnlocked || pin.state != null) return
        accessControl.authorize(ProtectedAction.OpenSettings, pin, onCancelled) {
            isUnlocked = true
        }
    }

    fun lock() {
        isUnlocked = false
        offersUpdate = false
        pin.dismiss()
    }

    fun offerUpdate() {
        offersUpdate = true
    }

    /** @return whether to offer the update now, which is only done once */
    fun takeUpdate(): Boolean = (isUnlocked && offersUpdate).also { if (it) offersUpdate = false }

    fun save(): List<String> =
        listOfNotNull(UNLOCKED.takeIf { isUnlocked }, UPDATE.takeIf { offersUpdate })

    fun restore(saved: List<String>) {
        isUnlocked = UNLOCKED in saved
        offersUpdate = UPDATE in saved
    }
}
