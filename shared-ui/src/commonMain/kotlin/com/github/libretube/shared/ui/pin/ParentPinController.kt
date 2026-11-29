package com.github.libretube.shared.ui.pin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.data.pin.PinVerificationResult
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PinPromptAdapter

enum class PinDialogMode {
    VERIFY,
    SETUP,
    CHANGE,
}

sealed interface PinError {
    data object Empty : PinError

    data object Mismatch : PinError

    data object Incorrect : PinError

    data class LockedOut(val seconds: Long) : PinError
}

data class PinDialogState(val mode: PinDialogMode, val error: PinError? = null)

/**
 * Drives the Parent PIN dialog. [state] is null while no dialog is open. A pending action runs only
 * after the PIN is verified (or set up); dismissing cancels it.
 */
class ParentPinController(private val accessControl: AccessControl) : PinPromptAdapter {
    var state by mutableStateOf<PinDialogState?>(null)
        private set

    private var onDone: () -> Unit = {}
    private var onDismissed: () -> Unit = {}

    override fun requestPinVerification(onVerified: () -> Unit, onCancelled: () -> Unit) =
        open(PinDialogMode.VERIFY, onVerified, onCancelled)

    fun requestSetup(onPinSet: () -> Unit = {}) = open(PinDialogMode.SETUP, onPinSet) {}

    fun requestChange(onChanged: () -> Unit = {}) = open(PinDialogMode.CHANGE, onChanged) {}

    /** [current] is ignored for setup; [new] and [confirm] are ignored for verification. */
    fun submit(current: String = "", new: String = "", confirm: String = "") {
        val mode = state?.mode ?: return
        val error =
            when (mode) {
                PinDialogMode.VERIFY -> verify(current)
                PinDialogMode.SETUP -> checkNew(new, confirm)
                // Validated first, so a typo in the new PIN does not cost a verification attempt.
                PinDialogMode.CHANGE -> checkNew(new, confirm) ?: verify(current)
            }
        val saved =
            error == null && (mode == PinDialogMode.VERIFY || accessControl.setPin(new.trim()))
        if (saved) close(onDone) else state = PinDialogState(mode, error ?: PinError.Empty)
    }

    fun dismiss() {
        if (state != null) close(onDismissed)
    }

    private fun open(mode: PinDialogMode, onDone: () -> Unit, onDismissed: () -> Unit) {
        // A second request must not leave the first one's action pending.
        dismiss()
        this.onDone = onDone
        this.onDismissed = onDismissed
        state = PinDialogState(mode)
    }

    private fun close(callback: () -> Unit) {
        state = null
        onDone = {}
        onDismissed = {}
        callback()
    }

    private fun checkNew(new: String, confirm: String): PinError? =
        when {
            new.isBlank() -> PinError.Empty
            new.trim() != confirm.trim() -> PinError.Mismatch
            else -> null
        }

    private fun verify(pin: String): PinError? =
        when (val result = accessControl.verifyPin(pin.trim())) {
            PinVerificationResult.Verified -> null
            is PinVerificationResult.Incorrect -> PinError.Incorrect
            is PinVerificationResult.LockedOut ->
                PinError.LockedOut(
                    ((result.remainingMillis + MillisPerSecond - 1) / MillisPerSecond)
                        .coerceAtLeast(1),
                )
        }

    private companion object {
        const val MillisPerSecond = 1000L
    }
}
