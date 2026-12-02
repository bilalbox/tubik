package com.github.libretube.ui.views

import android.app.Activity
import android.view.View
import com.github.libretube.helpers.AudioHelper
import com.github.libretube.helpers.BrightnessHelper
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.controls.Brightness
import com.github.libretube.shared.ui.controls.BrightnessSwipe
import com.github.libretube.shared.ui.controls.GestureFeedback
import kotlinx.coroutines.CoroutineScope

private const val SwipeHeight = 0.7f
private const val Percent = 100

/** The volume and brightness that swipes over [view] change, and how that is shown. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlayerLevels(
    scope: CoroutineScope,
    private val view: View,
    activity: () -> Activity,
) {
    private val audio = AudioHelper(view.context)
    val brightness by lazy { BrightnessHelper(activity()) }

    val feedback =
        GestureFeedback(
            scope,
            VolumeSwipe(
                { true },
                { audio.deviceVolume },
                { audio.deviceVolume = it },
                ::pixelsPerPercent,
            ),
            BrightnessSwipe(
                object : Brightness {
                    override var value
                        get() = brightness.savedWindowBrightness
                        set(value) {
                            brightness.windowBrightness = value
                        }

                    override fun reset() = brightness.resetToSystemBrightness()
                },
                ::pixelsPerPercent,
            ),
        )

    // the whole range takes most of the height
    private fun pixelsPerPercent() = (view.height * SwipeHeight / Percent).coerceAtLeast(1f)
}
