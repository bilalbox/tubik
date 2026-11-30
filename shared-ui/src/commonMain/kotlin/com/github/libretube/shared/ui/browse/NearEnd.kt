package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

private const val PrefetchDistance = 10

/** Calls [loadMore] when the list is scrolled close to its end or is too short to scroll. */
@Composable
internal fun OnNearEnd(gridState: LazyGridState, rows: () -> Any, loadMore: () -> Unit) {
    val currentRows by rememberUpdatedState(rows)
    val currentLoadMore by rememberUpdatedState(loadMore)
    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            (last + PrefetchDistance >= info.totalItemsCount) to currentRows()
        }
            .collect { (isNearEnd, _) -> if (isNearEnd) currentLoadMore() }
    }
}
