package com.github.libretube.shared.ui.browse

import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/** A list row that is removed by swiping it to either side. */
@Composable
fun SwipeToRemove(
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    // not saveable: a row that comes back, e.g. by Undo, must not still be swiped away
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
    SwipeToDismissBox(
        state,
        backgroundContent = {},
        modifier = modifier,
        onDismiss = { if (it != SwipeToDismissBoxValue.Settled) onRemove() },
    ) {
        content()
    }
}
