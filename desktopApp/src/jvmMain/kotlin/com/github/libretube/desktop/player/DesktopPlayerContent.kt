package com.github.libretube.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.controls.Brightness
import com.github.libretube.shared.ui.controls.BrightnessSwipe
import com.github.libretube.shared.ui.controls.GestureFeedback
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.controls.VideoControls
import com.github.libretube.shared.ui.controls.VideoControlsUi
import com.github.libretube.shared.ui.player.PlayerSheets
import com.github.libretube.shared.ui.theme.TubikScrims
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

private const val ControlsTickMs = 250L
private const val MsPerSecond = 1_000L
private const val HalfLevel = 0.5f

@Composable
internal fun DesktopPlayerContent(layer: DesktopPlayerLayer, bottom: Dp) {
    if (!layer.isOpen) return
    val scope = rememberCoroutineScope()
    val ui = remember(layer) { controlsUi(layer, scope) }
    LaunchedEffect(layer.player, layer.isOpen, layer.player.isPlaying) {
        layer.syncControls()
        if (layer.isOpen && !layer.position.isMini && !layer.isPictureInPicture) {
            layer.controls.setKeepShown(!layer.player.isPlaying)
        }
        while (layer.isOpen && layer.player.isPlaying) {
            delay(ControlsTickMs)
            layer.syncControls()
        }
    }
    Box(Modifier.fillMaxSize()) {
        when {
            layer.position.isMini -> DesktopMiniPlayer(layer, bottom)
            !layer.isPictureInPicture -> DesktopWatchLayout(layer, ui)
        }
        layer.sheet?.let { open ->
            PlayerSheets(
                open,
                layer.sheetHost,
                onOpen = { layer.sheet = it },
                onDismiss = { layer.sheet = null },
            )
        }
        layer.videoSession.relatedMenuTarget?.let { item ->
            RelatedItemDialog(item, layer) { layer.videoSession.relatedMenuTarget = null }
        }
    }
}

@Composable
internal fun SurfaceWithControls(layer: DesktopPlayerLayer, ui: VideoControlsUi) {
    val hoverModifier =
        if (layer.controls.isEnabled) {
            Modifier.pointerInput(layer) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Enter,
                            PointerEventType.Move -> layer.controls.show()
                            PointerEventType.Exit ->
                                layer.controls.setKeepShown(!layer.player.isPlaying)
                            PointerEventType.Scroll -> {
                                val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if (deltaY != 0f) {
                                    val step =
                                        if (deltaY < 0f) DesktopPlayerShortcuts.VolumeStep
                                        else -DesktopPlayerShortcuts.VolumeStep
                                    layer.player.setVolume(layer.player.volume + step)
                                    layer.controls.show()
                                    layer.syncControls()
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Modifier
        }
    val clickModifier =
        if (layer.controls.isEnabled) {
            Modifier.combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onDoubleClick = { layer.toggleFullscreen() },
                onClick = {
                    layer.controlsHost.run(VideoAction.TOGGLE_PLAYING)
                    layer.controls.show()
                },
            )
        } else {
            Modifier
        }
    Box(Modifier.fillMaxSize().background(Color.Black).then(hoverModifier)) {
        VideoSurface(
            frameProvider = { layer.player.frame },
            frameWidth = layer.player.frameWidth,
            frameHeight = layer.player.frameHeight,
            modifier = Modifier.fillMaxSize().then(clickModifier),
            resizeMode = layer.options.resizeMode,
        )
        CaptionOverlay(layer.captions.cueText, controlsShown = layer.controls.isShown)
        VideoControls(ui, Modifier.fillMaxSize())
    }
}

@Composable
private fun CaptionOverlay(text: String?, controlsShown: Boolean) {
    if (text.isNullOrBlank()) return
    val bottomPadding = if (controlsShown) 76.dp else 28.dp
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Text(
            text,
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = bottomPadding)
                .widthIn(max = 680.dp)
                .background(TubikScrims.Caption, RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            color = Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun RelatedItemDialog(
    item: StreamItem,
    layer: DesktopPlayerLayer,
    onDismiss: () -> Unit,
) {
    val videoId = item.url.orEmpty().toID()
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            Modifier.widthIn(min = 280.dp, max = 380.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(vertical = 12.dp)) {
                Text(
                    item.title.orEmpty(),
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                RelatedDialogRow("Play next") {
                    PlaybackQueue.instance.addAsNext(item)
                    onDismiss()
                }
                RelatedDialogRow("Add to queue") {
                    PlaybackQueue.instance.add(listOf(item))
                    onDismiss()
                }
                item.uploaderUrl
                    ?.takeIf { it.isNotBlank() }
                    ?.let { channelUrl ->
                        RelatedDialogRow("Open channel") {
                            onDismiss()
                            layer.videoSession.pageHost.video.openChannel(channelUrl)
                        }
                    }
                if (videoId.isNotBlank()) {
                    RelatedDialogRow("Copy video link") {
                        layer.videoSession.pageHost.video.copy(
                            "https://www.youtube.com/watch?v=$videoId",
                        )
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun RelatedDialogRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

private fun controlsUi(layer: DesktopPlayerLayer, scope: CoroutineScope): VideoControlsUi {
    val volume = VolumeSwipe({ true }, { HalfLevel }, {})
    val brightness =
        BrightnessSwipe(
            object : Brightness {
                override var value = HalfLevel

                override fun reset() {
                    value = HalfLevel
                }
            },
        ) {
            1f
        }
    return VideoControlsUi(
        layer.controls,
        GestureFeedback(scope, volume, brightness),
        gestures = null,
        layer.controlsHost,
    ) {
        layer.controlsHost.seekMillis() / MsPerSecond
    }
}
