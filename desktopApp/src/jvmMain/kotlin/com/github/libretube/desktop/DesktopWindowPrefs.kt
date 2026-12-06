package com.github.libretube.desktop

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.github.libretube.data.settings.SettingsStore
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

internal data class SavedWindowBounds(
    val width: Int,
    val height: Int,
    val x: Int?,
    val y: Int?,
    val maximized: Boolean,
)

/** Persists desktop window size, position, and maximized state in [SettingsStore]. */
internal object DesktopWindowPrefs {
    const val DefaultWidth = 1100
    const val DefaultHeight = 760
    const val MinWidth = 680
    const val MinHeight = 500

    private const val KeyWidth = "desktop_window_width"
    private const val KeyHeight = "desktop_window_height"
    private const val KeyX = "desktop_window_x"
    private const val KeyY = "desktop_window_y"
    private const val KeyMaximized = "desktop_window_maximized"
    private const val UnsetCoord = Int.MIN_VALUE

    fun load(settings: SettingsStore): SavedWindowBounds {
        val rawWidth = settings.getInt(KeyWidth, DefaultWidth)
        val rawHeight = settings.getInt(KeyHeight, DefaultHeight)
        val rawX = settings.getInt(KeyX, UnsetCoord).takeIf { it != UnsetCoord }
        val rawY = settings.getInt(KeyY, UnsetCoord).takeIf { it != UnsetCoord }
        val maximized = settings.getBoolean(KeyMaximized, false)
        return clampWindowBounds(
            SavedWindowBounds(rawWidth, rawHeight, rawX, rawY, maximized),
            screenBounds(),
        )
    }

    fun save(settings: SettingsStore, state: WindowState) {
        val isMaximized = state.placement == WindowPlacement.Maximized
        settings.putBoolean(KeyMaximized, isMaximized)
        if (state.placement == WindowPlacement.Floating) {
            settings.putInt(KeyWidth, state.size.width.value.toInt().coerceAtLeast(MinWidth))
            settings.putInt(KeyHeight, state.size.height.value.toInt().coerceAtLeast(MinHeight))
            val pos = state.position
            if (pos is WindowPosition.Absolute) {
                settings.putInt(KeyX, pos.x.value.toInt())
                settings.putInt(KeyY, pos.y.value.toInt())
            }
        }
    }

    fun toWindowState(bounds: SavedWindowBounds): WindowState =
        WindowState(
            placement =
                if (bounds.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position =
                if (bounds.x != null && bounds.y != null) {
                    WindowPosition.Absolute(bounds.x.dp, bounds.y.dp)
                } else {
                    WindowPosition.Aligned(Alignment.Center)
                },
            size = DpSize(bounds.width.dp, bounds.height.dp),
        )

    internal fun clampWindowBounds(
        raw: SavedWindowBounds,
        screens: List<Rectangle>,
    ): SavedWindowBounds {
        val safeW = raw.width.coerceAtLeast(MinWidth)
        val safeH = raw.height.coerceAtLeast(MinHeight)
        if (raw.x == null || raw.y == null || screens.isEmpty()) {
            return SavedWindowBounds(safeW, safeH, null, null, raw.maximized)
        }
        val windowRect = Rectangle(raw.x, raw.y, safeW, safeH)
        val visibleOnAnyScreen = screens.any { screen ->
            val intersection = screen.intersection(windowRect)
            !intersection.isEmpty && intersection.width >= 100 && intersection.height >= 100
        }
        return if (visibleOnAnyScreen) {
            SavedWindowBounds(safeW, safeH, raw.x, raw.y, raw.maximized)
        } else {
            SavedWindowBounds(DefaultWidth, DefaultHeight, null, null, raw.maximized)
        }
    }

    private fun screenBounds(): List<Rectangle> = runCatching {
        if (GraphicsEnvironment.isHeadless()) return emptyList()
        GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map {
            it.defaultConfiguration.bounds
        }
    }
        .getOrDefault(emptyList())
}
