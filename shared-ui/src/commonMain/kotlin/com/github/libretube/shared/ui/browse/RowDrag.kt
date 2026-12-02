package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_drag_handle
import com.github.libretube.shared.ui.resources.move_down
import com.github.libretube.shared.ui.resources.move_up
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Dragging a row over the middle of another one moves it there. */
internal class RowDrag(private val list: LazyListState) {
    var draggedId by mutableStateOf<String?>(null)
        private set

    /** How far the row is from its place in the list. */
    var offset by mutableFloatStateOf(0f)
        private set

    private var movedFrom: Int? = null

    private val rows
        get() = list.layoutInfo.visibleItemsInfo

    fun start(id: String) {
        draggedId = id
        offset = 0f
        movedFrom = null
    }

    fun stop() {
        draggedId = null
        offset = 0f
    }

    fun by(amount: Float, onMove: (String) -> Unit) {
        val own = rows.firstOrNull { it.key == draggedId } ?: return
        offset += amount
        // not again before the list has placed the row where it was moved to
        if (own.index != movedFrom) follow(own, amount, onMove)
    }

    private fun follow(own: LazyListItemInfo, amount: Float, onMove: (String) -> Unit) {
        movedFrom = null
        offset += scrollAtEdge(own.offset + offset, own.size, amount)

        val middle = own.offset + offset + own.size / 2f
        rows
            .firstOrNull { it.key != own.key && it.isPassedBy(middle, own) }
            ?.let { moveTo(it, own, onMove) }
    }

    private fun moveTo(target: LazyListItemInfo, own: LazyListItemInfo, onMove: (String) -> Unit) {
        val isDown = target.index > own.index
        // rows between the two make room, however high they are
        val newPlace = if (isDown) target.offset + target.size - own.size else target.offset
        offset += own.offset - newPlace
        movedFrom = own.index
        // otherwise the list would follow the row at its top to its new place
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        onMove(target.key as String)
    }

    private fun LazyListItemInfo.isPassedBy(middle: Float, own: LazyListItemInfo): Boolean {
        val center = offset + size / 2f
        val end = offset + size
        return if (index > own.index) middle > center && middle <= end
        else middle < center && middle >= offset
    }

    /** @return how far the list moved under the row */
    private fun scrollAtEdge(top: Float, height: Int, amount: Float): Float {
        val view = list.layoutInfo
        val isPastEdge =
            if (amount > 0) top + height > view.viewportEndOffset
            else top < view.viewportStartOffset
        return if (isPastEdge) list.dispatchRawDelta(amount) else 0f
    }
}

/** Where a row is dragged by. */
@Composable
internal fun DragHandle(
    id: String,
    drag: RowDrag,
    onMove: (targetId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val move by rememberUpdatedState(onMove)
    Icon(
        painterResource(Res.drawable.ic_drag_handle),
        contentDescription = null,
        modifier
            .pointerInput(id) {
                detectDragGestures(
                    onDragStart = { drag.start(id) },
                    onDragEnd = drag::stop,
                    onDragCancel = drag::stop,
                ) { change, amount ->
                    change.consume()
                    drag.by(amount.y) { move(it) }
                }
            }
            .padding(8.dp),
    )
}

/** Moving a row for those who can't drag it. */
@Composable
internal fun <T : Any> rowMoves(
    previous: T?,
    next: T?,
    onMove: (T) -> Unit,
): List<CustomAccessibilityAction> {
    val up = stringResource(Res.string.move_up)
    val down = stringResource(Res.string.move_down)
    return listOf(up to previous, down to next).mapNotNull { (label, target) ->
        target?.let {
            CustomAccessibilityAction(label) {
                onMove(it)
                true
            }
        }
    }
}
