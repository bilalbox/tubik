package com.github.libretube.shared.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.tooltip_close
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

private val HandleHeight = 36.dp
private val ClosingDrag = 80.dp

/**
 * Something over a part of the player, such as the comments or the chapters, which leaves the rest
 * of the player usable. Swiping its handle down closes it.
 */
@Composable
fun PlayerPanel(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var dragged by remember { mutableFloatStateOf(0f) }
    val closing = with(LocalDensity.current) { ClosingDrag.toPx() }
    val close = stringResource(Res.string.tooltip_close)
    Surface(
        modifier.offset { IntOffset(0, dragged.roundToInt()) },
        RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth()
                    .heightIn(min = HandleHeight)
                    .draggable(
                        rememberDraggableState { dragged = (dragged + it).coerceAtLeast(0f) },
                        Orientation.Vertical,
                        onDragStopped = {
                            if (dragged > closing) onClose()
                            dragged = 0f
                        },
                    )
                    .semantics {
                        customActions =
                            listOf(CustomAccessibilityAction(close) { true.also { onClose() } })
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(32.dp, 4.dp)
                        .background(
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            RoundedCornerShape(2.dp),
                        ),
                )
            }
            content()
        }
    }
}
