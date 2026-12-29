package com.github.libretube.shared.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.browse.DragHandle
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.RowDrag
import com.github.libretube.shared.ui.browse.SwipeToRemove
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.browse.rowMoves
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.addToPlaylist
import com.github.libretube.shared.ui.resources.creation_date
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_eye
import com.github.libretube.shared.ui.resources.ic_playlist_add
import com.github.libretube.shared.ui.resources.ic_repeat
import com.github.libretube.shared.ui.resources.ic_repeat_one
import com.github.libretube.shared.ui.resources.ic_sort
import com.github.libretube.shared.ui.resources.mark_as_unwatched
import com.github.libretube.shared.ui.resources.mark_as_watched
import com.github.libretube.shared.ui.resources.most_views
import com.github.libretube.shared.ui.resources.queue
import com.github.libretube.shared.ui.resources.remove_watched_videos
import com.github.libretube.shared.ui.resources.shuffle
import com.github.libretube.shared.ui.resources.tooltip_clear_queue
import com.github.libretube.shared.ui.resources.tooltip_repeat
import com.github.libretube.shared.ui.resources.tooltip_reverse
import com.github.libretube.shared.ui.resources.tooltip_sort
import com.github.libretube.shared.ui.resources.tooltip_watch_position
import com.github.libretube.shared.ui.resources.uploader_name
import com.github.libretube.shared.ui.theme.TubikAlphas
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val OffAlpha = TubikAlphas.Disabled

private val QueueOrder.title: StringResource
    get() =
        when (this) {
            QueueOrder.CREATION_DATE -> Res.string.creation_date
            QueueOrder.MOST_VIEWS -> Res.string.most_views
            QueueOrder.UPLOADER_NAME -> Res.string.uploader_name
            QueueOrder.SHUFFLE -> Res.string.shuffle
            QueueOrder.REVERSE -> Res.string.tooltip_reverse
        }

private enum class QueueMenu {
    SORT,
    WATCHED,
}

@Composable
@NonRestartableComposable
fun QueuePanel(
    controller: QueueController,
    images: MediaImages?,
    actions: QueueActions,
    modifier: Modifier = Modifier,
    showTitle: Boolean = false,
) {
    QueueSheetContent(controller, images, actions, modifier, showTitle)
}

@Composable
internal fun QueueSheetContent(
    controller: QueueController,
    images: MediaImages?,
    actions: QueueActions,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    var confirmsClear by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        if (showTitle) SheetTitle(Res.string.queue)
        QueueButtons(controller, actions.addToPlaylist) { confirmsClear = true }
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
    if (confirmsClear) {
        ConfirmDialog(
            stringResource(Res.string.tooltip_clear_queue),
            {
                confirmsClear = false
                controller.clear()
            },
            { confirmsClear = false },
        )
    }
}

class QueueActions(val play: (videoId: String) -> Unit, val addToPlaylist: () -> Unit)

@Composable
private fun QueueButtons(
    controller: QueueController,
    onAddToPlaylist: () -> Unit,
    onClear: () -> Unit,
) {
    var openMenu by remember { mutableStateOf<QueueMenu?>(null) }
    FlowRow(Modifier.padding(horizontal = 12.dp)) {
        RepeatButton(controller.state.repeatMode, controller::switchRepeatMode)
        QueueButton(Res.drawable.ic_playlist_add, Res.string.addToPlaylist, onAddToPlaylist)
        SortMenuButton(
            controller = controller,
            expanded = openMenu == QueueMenu.SORT,
            onOpen = { openMenu = QueueMenu.SORT },
            onDismiss = { openMenu = null },
        )
        WatchedMenuButton(
            controller = controller,
            expanded = openMenu == QueueMenu.WATCHED,
            onOpen = { openMenu = QueueMenu.WATCHED },
            onDismiss = { openMenu = null },
        )
        QueueButton(Res.drawable.ic_delete, Res.string.tooltip_clear_queue, onClear)
    }
}

@Composable
private fun SortMenuButton(
    controller: QueueController,
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box {
        QueueButton(Res.drawable.ic_sort, Res.string.tooltip_sort, onOpen)
        DropdownMenu(expanded, onDismiss) {
            QueueOrder.entries.forEach { order ->
                DropdownMenuItem(
                    text = { Text(stringResource(order.title)) },
                    onClick = {
                        onDismiss()
                        controller.sort(order)
                    },
                )
            }
        }
    }
}

@Composable
private fun WatchedMenuButton(
    controller: QueueController,
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box {
        QueueButton(Res.drawable.ic_eye, Res.string.tooltip_watch_position, onOpen)
        DropdownMenu(expanded, onDismiss) {
            listOf(
                    Res.string.mark_as_watched to controller.watched::markWatched,
                    Res.string.mark_as_unwatched to controller.watched::markUnwatched,
                    Res.string.remove_watched_videos to controller.watched::removeWatched,
                )
                .forEach { (label, action) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        onClick = {
                            onDismiss()
                            action()
                        },
                    )
                }
        }
    }
}

@Composable
internal fun RepeatButton(mode: Int, onClick: () -> Unit) {
    val label = stringResource(RepeatModes.first { it.first == mode }.second)
    QueueButton(
        if (mode == PlaybackQueue.REPEAT_MODE_ONE) Res.drawable.ic_repeat_one
        else Res.drawable.ic_repeat,
        Res.string.tooltip_repeat,
        onClick,
        modifier = Modifier.semantics { stateDescription = label },
        isOff = mode == PlaybackQueue.REPEAT_MODE_OFF,
    )
}

@Composable
private fun QueueButton(
    icon: DrawableResource,
    title: StringResource,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isOff: Boolean = false,
) {
    IconButton(onClick, modifier) {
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
    val drag = remember(listState) { RowDrag(listState) }
    LazyColumn(modifier.fillMaxWidth(), listState) {
        itemsIndexed(
            state.items,
            key = { _, item -> item.videoId },
            contentType = { _, _ -> "queue_item" },
        ) { index, item ->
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
                        rowMoves(previous, next) { actions.move(item, it) },
                    ) {
                        DragHandle(
                            item.videoId,
                            drag,
                            { target ->
                                shown.items
                                    .firstOrNull { it.videoId == target }
                                    ?.let { actions.move(item, it) }
                            },
                        )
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
