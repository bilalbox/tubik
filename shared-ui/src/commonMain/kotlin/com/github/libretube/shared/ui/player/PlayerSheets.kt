package com.github.libretube.shared.ui.player

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import com.github.libretube.shared.ui.browse.AdaptiveSheet
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.rememberExpandedSheetState
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.audio_track
import com.github.libretube.shared.ui.resources.player_resize_mode
import com.github.libretube.shared.ui.resources.quality
import com.github.libretube.shared.ui.resources.repeat_mode

enum class PlayerSheet {
    MENU,
    REPEAT,
    RESIZE,
    PLAYBACK,
    SLEEP_TIMER,
    QUALITY,
    AUDIO_TRACK,
    CAPTIONS,
    TRANSCRIPT_EXPORT,
    STATS,
    QUEUE,
}

/** @property video null in the audio player, which doesn't open the sheets that need it */
class PlayerSheetHost(
    val controller: PlaybackController,
    val video: VideoOptions?,
    val timer: SleepTimerControl,
    val queue: QueueController,
    val images: MediaImages?,
    val addQueueToPlaylist: () -> Unit,
)

/** Opening one sheet from another replaces it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSheets(
    sheet: PlayerSheet,
    host: PlayerSheetHost,
    onOpen: (PlayerSheet) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    key(sheet) {
        val state = rememberExpandedSheetState()
        AdaptiveSheet(onDismiss, modifier, state) {
            if (sheet == PlayerSheet.QUEUE) {
                DisposableEffect(host.queue) {
                    host.queue.open()
                    onDispose { host.queue.close() }
                }
                QueueSheetContent(
                    host.queue,
                    host.images,
                    QueueActions(host.controller::play, host.addQueueToPlaylist),
                )
            } else {
                PlayerSheetContent(sheet, host, onOpen, onDismiss)
            }
        }
    }
}

@Composable
internal fun PlayerSheetContent(
    sheet: PlayerSheet,
    host: PlayerSheetHost,
    onOpen: (PlayerSheet) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (sheet) {
        PlayerSheet.PLAYBACK -> PlaybackOptionsContent(host.controller, modifier)
        PlayerSheet.SLEEP_TIMER -> SleepTimerContent(host.timer, modifier)
        PlayerSheet.REPEAT ->
            ChoicesContent(Res.string.repeat_mode, repeatChoices(host.queue), onDismiss, modifier)
        else -> host.video?.let { VideoSheetContent(sheet, host, it, onOpen, onDismiss, modifier) }
    }
}

@Composable
private fun VideoSheetContent(
    sheet: PlayerSheet,
    host: PlayerSheetHost,
    video: VideoOptions,
    onOpen: (PlayerSheet) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (sheet) {
        PlayerSheet.RESIZE ->
            ChoicesContent(
                Res.string.player_resize_mode,
                resizeChoices(video),
                onDismiss,
                modifier,
            )
        PlayerSheet.QUALITY ->
            ChoicesContent(Res.string.quality, video.qualities, onDismiss, modifier)
        PlayerSheet.AUDIO_TRACK ->
            ChoicesContent(Res.string.audio_track, video.audioTracks, onDismiss, modifier)
        PlayerSheet.CAPTIONS ->
            CaptionsSheetContent(
                video,
                onExportTranscript = { onOpen(PlayerSheet.TRANSCRIPT_EXPORT) },
                onDismiss = onDismiss,
                modifier = modifier,
            )
        PlayerSheet.TRANSCRIPT_EXPORT -> TranscriptExportContent(video, onDismiss, modifier)
        PlayerSheet.STATS -> StatsContent(video.stats, video::copy, modifier)
        else ->
            VideoMenuContent(
                host.controller,
                video,
                host.timer,
                host.queue.repeatMode,
                onOpen,
                modifier,
            )
    }
}
