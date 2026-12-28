package com.github.libretube.ui.video

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.ThemeHelper
import com.github.libretube.helpers.value
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.extensions.toggleSystemBars
import com.github.libretube.ui.models.CommonPlayerViewModel

/** Full screen in the window of the activity, and how that is rotated. */
internal class VideoWindow(
    private val activity: BaseActivity,
    private val model: CommonPlayerViewModel,
) {
    var isFullscreen by mutableStateOf(false)
        private set

    private val window
        get() = activity.window

    /** The cutout mode before full screen. */
    private var cutoutMode: Int? = null

    /** @param isShort whether the video is higher than wide, or null if that isn't known */
    fun enter(isShort: Boolean?) {
        if (!isFullscreen) {
            isFullscreen = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val attributes = window.attributes
                cutoutMode = attributes.layoutInDisplayCutoutMode
                attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = attributes
            }
            window.toggleSystemBars(WindowInsetsCompat.Type.systemBars(), showBars = false)
            setLightStatusBar(false)
        }
        model.isFullscreen.value = true
        if (!AppSettings.AutoFullscreen.value && isShort != null) {
            activity.requestedOrientation = PlayerHelper.getFullscreenOrientation(isShort)
        }
    }

    /** The window is as it was before, and the rest of the app depends on that. */
    fun leave() {
        if (isFullscreen) {
            isFullscreen = false
            cutoutMode?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val attributes = window.attributes
                    attributes.layoutInDisplayCutoutMode = it
                    window.attributes = attributes
                }
            }
            cutoutMode = null
            window.toggleSystemBars(WindowInsetsCompat.Type.systemBars(), showBars = true)
            setLightStatusBar(!ThemeHelper.isDarkMode(activity))
        }
        model.isFullscreen.value = false
        if (!AppSettings.AutoFullscreen.value) {
            activity.requestedOrientation = activity.screenOrientationPref
        }
    }

    private fun setLightStatusBar(isLight: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars =
            isLight
    }

    /** The full player follows the sensor if that leads to full screen. */
    fun followSensor() {
        activity.requestedOrientation =
            if (AppSettings.AutoFullscreen.value) ActivityInfo.SCREEN_ORIENTATION_SENSOR
            else activity.screenOrientationPref
    }

    /** @return whether full screen has to be entered or left, or null if neither */
    fun fullscreenFor(configuration: Configuration): Boolean? =
        if (AppSettings.AutoFullscreen.value) {
            configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        } else {
            null
        }
}
