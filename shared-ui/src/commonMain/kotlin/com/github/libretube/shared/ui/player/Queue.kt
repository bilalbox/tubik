package com.github.libretube.shared.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.OptionsSheet
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.browse.SwipeToRemove
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.addToPlaylist
import com.github.libretube.shared.ui.resources.creation_date
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_drag_handle
import com.github.libretube.shared.ui.resources.ic_eye
import com.github.libretube.shared.ui.resources.ic_playlist_add
import com.github.libretube.shared.ui.resources.ic_repeat
import com.github.libretube.shared.ui.resources.ic_repeat_one
import com.github.libretube.shared.ui.resources.ic_sort
import com.github.libretube.shared.ui.resources.mark_as_unwatched
import com.github.libretube.shared.ui.resources.mark_as_watched
import com.github.libretube.shared.ui.resources.most_views
import com.github.libretube.shared.ui.resources.move_down
import com.github.libretube.shared.ui.resources.move_up
import com.github.libretube.shared.ui.resources.queue
import com.github.libretube.shared.ui.resources.remove_watched_videos
import com.github.libretube.shared.ui.resources.shuffle
import com.github.libretube.shared.ui.resources.tooltip_clear_queue
import com.github.libretube.shared.ui.resources.tooltip_repeat
import com.github.libretube.shared.ui.resources.tooltip_reverse
import com.github.libretube.shared.ui.resources.tooltip_sort
import com.github.libretube.shared.ui.resources.tooltip_watch_position
import com.github.libretube.shared.ui.resources.uploader_name
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val OffAlpha = 0.5f

private val QueueOrder.title: StringResource
    get() =
        when (this) {
            QueueOrder.CREATION_DATE -> Res.string.creation_date
            QueueOrder.MOST_VIEWS -> Res.string.most_views
            QueueOrder.UPLOADER_NAME -> Res.string.uploader_name
            QueueOrder.SHUFFLE -> Res.string.shuffle
            QueueOrder.REVERSE -> Res.string.tooltip_reverse
        }

private enum class QueueDialog {
    CLEAR,
    SORT,
    WATCHED,
}

@Composable
internal fun QueueSheetContent(
    controller: QueueController,
    images: MediaImages?,
    actions: QueueActions,
    modifier: Modifier = Modifier,
) {
    var dialog by remember { mutableStateOf<QueueDialog?>(null) }
    val close = { dialog = null }
    Column(modifier.fillMaxWidth()) {
        SheetTitle(Res.string.queue)
        QueueButtons(controller, actions.addToPlaylist) { dialog = it }
        QueueList(
            controller.state,
            images,
            QueueRowActions(
                { if (controller.select(it)) actions.play(it.videoId) },
                controller::remove,
                controller::move,
            ),
        )
    }
    when (dialog) {
        QueueDialog.CLEAR ->
            ConfirmDialog(
                stringResource(Res.string.tooltip_clear_queue),
                { controller.clear() },
                close,
            )
        QueueDialog.SORT ->
            OptionsSheet(
                stringResource(Res.string.tooltip_sort),
                QueueOrder.entries.map { SheetItem(it.title) { controller.sort(it) } },
                close,
            )
        QueueDialog.WATCHED ->
            OptionsSheet(
                stringResource(Res.string.tooltip_watch_position),
                listOf(
                    SheetItem(Res.string.mark_as_watched) {
                        controller.watched.markWatched()
                    },
                    SheetItem(Res.string.mark_as_unwatched) {
                        controller.watched.markUnwatched()
                    },
                    SheetItem(Res.string.remove_watched_videos) {
                        controller.watched.removeWatched()
                    },
                ),
                close,
            )
        null -> Unit
    }
}

class QueueActions(val play: (videoId: String) -> Unit, val addToPlaylist: () -> Unit)

@Composable
private fun QueueButtons(
    controller: QueueController,
    onAddToPlaylist: () -> Unit,
    onOpen: (QueueDialog) -> Unit,
) {
    FlowRow(Modifier.padding(horizontal = 12.dp)) {
        val mode = controller.state.repeatMode
        val isOne = mode == PlayingQueue.REPEAT_MODE_ONE
        QueueButton(
            if (isOne) Res.drawable.ic_repeat_one else Res.drawable.ic_repeat,
            Res.string.tooltip_repeat,
            controller::switchRepeatMode,
            isOff = mode == PlayingQueue.REPEAT_MODE_OFF,
        )
        QueueButton(Res.drawable.ic_playlist_add, Res.string.addToPlaylist, onAddToPlaylist)
        QueueButton(Res.drawable.ic_sort, Res.string.tooltip_sort, { onOpen(QueueDialog.SORT) })
        QueueButton(
            Res.drawable.ic_eye,
            Res.string.tooltip_watch_position,
            { onOpen(QueueDialog.WATCHED) },
        )
        QueueButton(
            Res.drawable.ic_delete,
            Res.string.tooltip_clear_queue,
            { onOpen(QueueDialog.CLEAR) },
        )
    }
}

@Composable
private fun QueueButton(
    icon: DrawableResource,
    title: StringResource,
    onClick: () -> Unit,
    isOff: Boolean = false,
) {
    IconButton(onClick) {
        Icon(
            painterResource(icon),
            stringResource(title),
            Modifier.alpha(if (isOff) OffAlpha else 1f),
            LocalContentColor.current,
        )
    }
}

internal class QueueRowActions(
    val select: (StreamItem) -> Unit,
    val remove: (StreamItem) -> Unit,
    val move: (StreamItem, target: StreamItem) -> Unit,
)

@Composable
internal fun QueueList(
    state: QueueState,
    images: MediaImages?,
    actions: QueueRowActions,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val shown by rememberUpdatedState(state)
    var hasScrolled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (hasScrolled) return@LaunchedEffect
        // to the current video, once the queue is there
        val loaded = snapshotFlow { shown }.first { it.items.isNotEmpty() }
        val current = loaded.items.indexOfFirst { it.videoId == loaded.currentId }
        if (current > 0) listState.scrollToItem(current)
        hasScrolled = true
    }
    val drag = remember(listState) { QueueDrag(listState) }
    LazyColumn(modifier.fillMaxWidth(), listState) {
        itemsIndexed(state.items, { _, item -> item.videoId }) { index, item ->
            val isDragged = drag.draggedId == item.videoId
            val previous = state.items.getOrNull(index - 1)
            val next = state.items.getOrNull(index + 1)
            val isCurrent = item.videoId == state.currentId
            val row =
                @Composable {
                    QueueRow(
                        item,
                        isCurrent,
                        images,
                        { actions.select(item) },
                        rowMoves(item, previous, next, actions.move),
                    ) {
                        DragHandle(item, drag) { target ->
                            shown.items
                                .firstOrNull { it.videoId == target }
                                ?.let { actions.move(item, it) }
                        }
                    }
                }
            val place =
                if (isDragged) {
                    Modifier.zIndex(1f).graphicsLayer { translationY = drag.offset }
                } else {
                    Modifier.animateItem()
                }
            if (isCurrent) Column(place.swallowSwipes()) { row() }
            else SwipeToRemove({ actions.remove(item) }, place) { row() }
        }
    }
}

/** A swipe that can't remove the row would otherwise count as a click on it. */
@Composable
private fun Modifier.swallowSwipes(): Modifier =
    draggable(rememberDraggableState {}, Orientation.Horizontal)

/** Moving a row for those who can't drag it. */
@Composable
private fun rowMoves(
    item: StreamItem,
    previous: StreamItem?,
    next: StreamItem?,
    onMove: (StreamItem, StreamItem) -> Unit,
): List<CustomAccessibilityAction> {
    val up = stringResource(Res.string.move_up)
    val down = stringResource(Res.string.move_down)
    return listOf(up to previous, down to next).mapNotNull { (label, target) ->
        target?.let {
            CustomAccessibilityAction(label) {
                onMove(item, it)
                true
            }
        }
    }
}

@Composable
private fun QueueRow(
    item: StreamItem,
    isCurrent: Boolean,
    images: MediaImages?,
    onClick: () -> Unit,
    moves: List<CustomAccessibilityAction>,
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val duration = item.duration?.takeIf { it > 0 }?.let(::formatDuration)
    MediaRow(
        MediaRowContent(
            item.title.orEmpty(),
            listOf(item.uploaderName.orEmpty()),
            item.thumbnail,
            duration,
        ),
        images,
        onClick,
        {},
        Modifier.background(
                if (isCurrent) colors.secondaryContainer else colors.surfaceContainerLow,
            )
            .semantics {
                selected = isCurrent
                customActions = moves
            },
        trailing,
    )
}

@Composable
private fun DragHandle(item: StreamItem, drag: QueueDrag, onMove: (targetId: String) -> Unit) {
    val move by rememberUpdatedState(onMove)
    Icon(
        painterResource(Res.drawable.ic_drag_handle),
        contentDescription = null,
        Modifier.pointerInput(item.videoId) {
                detectDragGestures(
                    onDragStart = { drag.start(item.videoId) },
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

/** Dragging a row over the middle of another one moves it there. */
private class QueueDrag(private val list: LazyListState) {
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
