package com.github.libretube.desktop.player

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.browse.TubikIcon
import com.github.libretube.shared.ui.browse.TubikIconKey
import com.github.libretube.shared.ui.controls.VideoControlsUi
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.player.ChapterList
import com.github.libretube.shared.ui.player.ChaptersContent
import com.github.libretube.shared.ui.player.QueueActions
import com.github.libretube.shared.ui.player.QueuePanel
import com.github.libretube.shared.ui.video.CommentsContent
import com.github.libretube.shared.ui.video.CompactRelatedColumn
import com.github.libretube.shared.ui.video.VideoPage

private const val VideoRatio = 16f / 9f
private val WideWatchBreakpoint = 900.dp
private val RightPanelWidth = 380.dp
private val WatchTopBarHeight = 48.dp

private enum class WatchTab {
    UP_NEXT,
    QUEUE,
    COMMENTS,
    CHAPTERS,
}

@Composable
internal fun DesktopWatchLayout(layer: DesktopPlayerLayer, ui: VideoControlsUi) {
    if (layer.isFullscreen) {
        SurfaceWithControls(layer, ui)
        return
    }
    var selectedTab by remember { mutableStateOf(WatchTab.UP_NEXT) }
    var narrowCommentsOpen by remember { mutableStateOf(false) }
    var handledCommentsSignal by remember { mutableIntStateOf(0) }
    if (layer.commentsTabSignal != handledCommentsSignal) {
        handledCommentsSignal = layer.commentsTabSignal
        selectedTab = WatchTab.COMMENTS
        narrowCommentsOpen = true
    }
    val session = layer.videoSession
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val isWide = maxWidth >= WideWatchBreakpoint
        val viewportHeight = maxHeight
        Column(Modifier.fillMaxSize()) {
            WatchTopBar(
                title = layer.player.currentItem?.title.orEmpty(),
                isWide = isWide,
                isTheater = layer.isTheater,
                onMinimize = layer::minimize,
                onToggleTheater = layer::toggleTheater,
                onPip = layer::togglePictureInPicture,
                onClose = layer::close,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (isWide) {
                    WideWatchBody(layer, ui, selectedTab, { selectedTab = it }, viewportHeight)
                } else {
                    NarrowWatchBody(layer, ui, viewportHeight, narrowCommentsOpen) {
                        narrowCommentsOpen = false
                    }
                }
            }
        }
        ParentPinDialog(session.pin)
    }
}

@Composable
private fun WatchTopBar(
    title: String,
    isWide: Boolean,
    isTheater: Boolean,
    onMinimize: () -> Unit,
    onToggleTheater: () -> Unit,
    onPip: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().height(WatchTopBarHeight),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onMinimize) { TubikIcon(TubikIconKey.BACK, "Minimize player") }
            Text(
                title,
                Modifier.weight(1f).padding(horizontal = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            if (isWide) {
                IconButton(onToggleTheater) {
                    TubikIcon(
                        if (isTheater) TubikIconKey.THEATER_OFF else TubikIconKey.THEATER_ON,
                        if (isTheater) "Default view" else "Theater view",
                    )
                }
            }
            IconButton(onPip) { TubikIcon(TubikIconKey.OPEN_IN_WINDOW, "Picture-in-picture") }
            IconButton(onClose) { TubikIcon(TubikIconKey.CLOSE, "Close player") }
        }
    }
}

@Composable
private fun WideWatchBody(
    layer: DesktopPlayerLayer,
    ui: VideoControlsUi,
    selectedTab: WatchTab,
    onSelectTab: (WatchTab) -> Unit,
    viewportHeight: Dp,
) {
    if (layer.isTheater) {
        Column(Modifier.fillMaxSize()) {
            val videoHeight = (viewportHeight * 0.65f).coerceIn(260.dp, 620.dp)
            Box(Modifier.fillMaxWidth().height(videoHeight).background(Color.Black)) {
                SurfaceWithControls(layer, ui)
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                LeftMetadataColumn(layer, Modifier.weight(1f).fillMaxHeight())
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                RightTabPanel(layer, selectedTab, onSelectTab, Modifier.width(RightPanelWidth))
            }
        }
    } else {
        Row(Modifier.fillMaxSize()) {
            val leftScroll = rememberScrollState()
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().verticalScroll(leftScroll)) {
                    val maxVideoHeight = (viewportHeight * 0.65f).coerceAtLeast(280.dp)
                    Box(Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp)) {
                        Surface(
                            Modifier.fillMaxWidth()
                                .heightIn(max = maxVideoHeight)
                                .aspectRatio(VideoRatio),
                            shape = MaterialTheme.shapes.medium,
                            color = Color.Black,
                        ) {
                            SurfaceWithControls(layer, ui)
                        }
                    }
                    WatchMetadata(layer)
                }
                VerticalScrollbar(
                    rememberScrollbarAdapter(leftScroll),
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp),
                )
            }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            RightTabPanel(layer, selectedTab, onSelectTab, Modifier.width(RightPanelWidth))
        }
    }
}

@Composable
private fun LeftMetadataColumn(layer: DesktopPlayerLayer, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) { WatchMetadata(layer) }
}

@Composable
private fun WatchMetadata(layer: DesktopPlayerLayer) {
    val session = layer.videoSession
    if (session.details.state.video != null) {
        VideoPage(session.pageHost, showsRelated = false)
    } else {
        Text(
            layer.player.currentItem?.title.orEmpty(),
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NarrowWatchBody(
    layer: DesktopPlayerLayer,
    ui: VideoControlsUi,
    viewportHeight: Dp,
    commentsOpen: Boolean,
    onCloseComments: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val maxVideoHeight = (viewportHeight * 0.5f).coerceAtLeast(220.dp)
            Box(
                Modifier.fillMaxWidth()
                    .heightIn(max = maxVideoHeight)
                    .aspectRatio(VideoRatio)
                    .background(Color.Black),
            ) {
                SurfaceWithControls(layer, ui)
            }
            if (layer.videoSession.details.state.video != null) {
                VideoPage(layer.videoSession.pageHost, showsRelated = true)
            } else {
                WatchMetadata(layer)
            }
        }
        if (commentsOpen && layer.videoSession.details.state.canComment) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                CommentsContent(
                    layer.videoSession.commentsHost.copyWithClose(onCloseComments),
                    Modifier.fillMaxSize(),
                    showCloseButton = true,
                )
            }
        }
    }
}

private fun com.github.libretube.shared.ui.video.CommentsHost.copyWithClose(
    onClose: () -> Unit,
) =
    com.github.libretube.shared.ui.video.CommentsHost(
        controller = controller,
        video = video,
        images = images,
        creatorAvatar = creatorAvatar,
        close = onClose,
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RightTabPanel(
    layer: DesktopPlayerLayer,
    selectedTab: WatchTab,
    onSelectTab: (WatchTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val session = layer.videoSession
    val tabs = buildList {
        add(WatchTab.UP_NEXT)
        add(WatchTab.QUEUE)
        if (session.details.state.canComment) add(WatchTab.COMMENTS)
        if (session.chapters.isNotEmpty()) add(WatchTab.CHAPTERS)
    }
    val active = if (selectedTab in tabs) selectedTab else WatchTab.UP_NEXT
    Column(modifier.fillMaxHeight()) {
        PrimaryTabRow(tabs.indexOf(active)) {
            tabs.forEach { tab ->
                Tab(
                    selected = tab == active,
                    onClick = { onSelectTab(tab) },
                    text = {
                        Text(
                            tabTitle(tab, layer.queue.state.items.size),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { RightTabContent(layer, active) }
    }
}

@Composable
private fun RightTabContent(layer: DesktopPlayerLayer, active: WatchTab) {
    val session = layer.videoSession
    when (active) {
        WatchTab.UP_NEXT -> CompactRelatedColumn(session.pageHost, Modifier.fillMaxSize())
        WatchTab.QUEUE -> {
            DisposableEffect(layer.queue) {
                layer.queue.open()
                onDispose { layer.queue.close() }
            }
            QueuePanel(
                layer.queue,
                session.pageHost.images,
                QueueActions(
                    play = { layer.play(PlayRequest(it, keepQueue = true)) },
                    addToPlaylist = layer.sheetHost.addQueueToPlaylist,
                ),
                Modifier.fillMaxSize(),
                showTitle = false,
            )
        }
        WatchTab.COMMENTS ->
            CommentsContent(
                session.commentsHost,
                Modifier.fillMaxSize(),
                showCloseButton = false,
            )
        WatchTab.CHAPTERS -> {
            val positionSec = layer.player.positionMs / 1_000L
            val currentIdx = currentChapterIndex(session.chapters, positionSec)
            val durationSec = layer.player.durationMs / 1_000L
            ChaptersContent(
                ChapterList(session.chapters, currentIdx, durationSec),
                session.pageHost.images,
                onSeek = layer::seekAsync,
                modifier = Modifier.fillMaxSize(),
                showTitle = false,
            )
        }
    }
}

private fun tabTitle(tab: WatchTab, queueSize: Int): String =
    when (tab) {
        WatchTab.UP_NEXT -> "Up Next"
        WatchTab.QUEUE -> if (queueSize > 0) "Queue ($queueSize)" else "Queue"
        WatchTab.COMMENTS -> "Comments"
        WatchTab.CHAPTERS -> "Chapters"
    }

private fun currentChapterIndex(chapters: List<ChapterSegment>, positionSec: Long): Int =
    chapters.indexOfLast {
        !it.isHighlight && it.start <= positionSec
    }
