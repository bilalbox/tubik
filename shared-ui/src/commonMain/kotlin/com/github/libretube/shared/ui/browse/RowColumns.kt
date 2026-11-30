package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val MinRowWidth = 300.dp

/**
 * As many equally wide columns as the user chose, but only as many as rows fit next to each other.
 * Larger text needs wider rows.
 */
data class RowColumns(val wanted: Int, val minWidth: Dp = MinRowWidth) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = count(availableSize.toDp(), fontScale)
        val width = (availableSize - spacing * (count - 1)) / count
        val rest = (availableSize - spacing * (count - 1)) % count
        return List(count) { width + if (it < rest) 1 else 0 }
    }

    internal fun count(available: Dp, fontScale: Float): Int =
        wanted.coerceIn(
            1,
            (available / (minWidth * maxOf(1f, fontScale))).toInt().coerceAtLeast(1),
        )
}
