package com.github.libretube.shared.ui.miniplayer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates

/** What is dragged moves along, so only the window tells how far the finger got. */
internal class Place {
    private var coordinates: LayoutCoordinates? = null

    fun update(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }

    fun inRoot(offset: Offset): Float =
        coordinates?.takeIf { it.isAttached }?.localToRoot(offset)?.y ?: offset.y

    fun travel(miniHeight: Float, bottom: Float): Float {
        val window = coordinates?.takeIf { it.isAttached }?.findRootCoordinates()?.size?.height
        return ((window ?: 0) - miniHeight - bottom).coerceAtLeast(1f)
    }
}
