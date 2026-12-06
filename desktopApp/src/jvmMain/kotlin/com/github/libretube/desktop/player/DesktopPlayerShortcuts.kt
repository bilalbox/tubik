package com.github.libretube.desktop.player

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.github.libretube.shared.ui.player.SpeedState

/** Keyboard actions for the desktop player (plan 034 step 8). */
sealed interface PlayerShortcut {
    data object TogglePlay : PlayerShortcut

    data object SeekBack : PlayerShortcut

    data object SeekForward : PlayerShortcut

    data object VolumeUp : PlayerShortcut

    data object VolumeDown : PlayerShortcut

    data object ToggleFullscreen : PlayerShortcut

    data object ToggleMute : PlayerShortcut

    data object SpeedUp : PlayerShortcut

    data object SpeedDown : PlayerShortcut

    data object ExitOverlay : PlayerShortcut

    data object TogglePictureInPicture : PlayerShortcut

    data object ToggleTheater : PlayerShortcut

    data class SeekPercent(val digit: Int) : PlayerShortcut
}

/**
 * Maps key events to [PlayerShortcut]. `<`/`>` (and `,`/`.`) change Preferred Speed in steps so the
 * Music Removal cap still applies when the controller calls [choosePreferredSpeed].
 *
 * OS media keys are deferred: no maintained JVM library covers Windows/Linux/macOS cheaply.
 */
object DesktopPlayerShortcuts {
    const val SpeedStep = 0.25f
    const val VolumeStep = 0.05f

    private val ByKey =
        mapOf(
            Key.Spacebar to PlayerShortcut.TogglePlay,
            Key.K to PlayerShortcut.TogglePlay,
            Key.DirectionLeft to PlayerShortcut.SeekBack,
            Key.J to PlayerShortcut.SeekBack,
            Key.DirectionRight to PlayerShortcut.SeekForward,
            Key.L to PlayerShortcut.SeekForward,
            Key.DirectionUp to PlayerShortcut.VolumeUp,
            Key.DirectionDown to PlayerShortcut.VolumeDown,
            Key.F to PlayerShortcut.ToggleFullscreen,
            Key.F11 to PlayerShortcut.ToggleFullscreen,
            Key.T to PlayerShortcut.ToggleTheater,
            Key.M to PlayerShortcut.ToggleMute,
            Key.P to PlayerShortcut.TogglePictureInPicture,
            Key.Escape to PlayerShortcut.ExitOverlay,
            Key.Comma to PlayerShortcut.SpeedDown, // `,` and Shift+`,` (`<`)
            Key.Period to PlayerShortcut.SpeedUp, // `.` and Shift+`.` (`>`)
            Key.Zero to PlayerShortcut.SeekPercent(0),
            Key.One to PlayerShortcut.SeekPercent(1),
            Key.Two to PlayerShortcut.SeekPercent(2),
            Key.Three to PlayerShortcut.SeekPercent(3),
            Key.Four to PlayerShortcut.SeekPercent(4),
            Key.Five to PlayerShortcut.SeekPercent(5),
            Key.Six to PlayerShortcut.SeekPercent(6),
            Key.Seven to PlayerShortcut.SeekPercent(7),
            Key.Eight to PlayerShortcut.SeekPercent(8),
            Key.Nine to PlayerShortcut.SeekPercent(9),
        )

    fun parse(event: KeyEvent): PlayerShortcut? {
        if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isMetaPressed) {
            return null
        }
        return ByKey[event.key]
    }

    /** Next Preferred Speed after one step up/down, clamped to what Music Removal allows. */
    fun steppedSpeed(currentPreferred: Float, up: Boolean, removesMusic: Boolean): Float {
        val max = SpeedState(removesMusic = removesMusic).max
        val stepped = if (up) currentPreferred + SpeedStep else currentPreferred - SpeedStep
        return stepped.coerceIn(SpeedState.MinSpeed, max)
    }
}
