package com.github.libretube.shared.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.audio
import com.github.libretube.shared.ui.resources.audio_track
import com.github.libretube.shared.ui.resources.captions
import com.github.libretube.shared.ui.resources.copy_tooltip
import com.github.libretube.shared.ui.resources.disabled
import com.github.libretube.shared.ui.resources.export_transcript
import com.github.libretube.shared.ui.resources.ic_audio
import com.github.libretube.shared.ui.resources.ic_caption
import com.github.libretube.shared.ui.resources.ic_copy
import com.github.libretube.shared.ui.resources.ic_hd
import com.github.libretube.shared.ui.resources.ic_info
import com.github.libretube.shared.ui.resources.ic_repeat
import com.github.libretube.shared.ui.resources.ic_resize_mode_fill
import com.github.libretube.shared.ui.resources.ic_resize_mode_fit
import com.github.libretube.shared.ui.resources.ic_resize_mode_zoom
import com.github.libretube.shared.ui.resources.ic_share
import com.github.libretube.shared.ui.resources.ic_sleep
import com.github.libretube.shared.ui.resources.ic_speed
import com.github.libretube.shared.ui.resources.minutes_left
import com.github.libretube.shared.ui.resources.no_captions_available
import com.github.libretube.shared.ui.resources.none
import com.github.libretube.shared.ui.resources.playback_speed
import com.github.libretube.shared.ui.resources.player_resize_mode
import com.github.libretube.shared.ui.resources.quality
import com.github.libretube.shared.ui.resources.repeat_mode
import com.github.libretube.shared.ui.resources.repeat_mode_all
import com.github.libretube.shared.ui.resources.repeat_mode_current
import com.github.libretube.shared.ui.resources.repeat_mode_none
import com.github.libretube.shared.ui.resources.resize_mode_fill
import com.github.libretube.shared.ui.resources.resize_mode_fit
import com.github.libretube.shared.ui.resources.resize_mode_zoom
import com.github.libretube.shared.ui.resources.sleep_timer
import com.github.libretube.shared.ui.resources.stats_for_nerds
import com.github.libretube.shared.ui.resources.video
import com.github.libretube.shared.ui.resources.video_id
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

internal val RepeatModes =
    listOf(
        PlaybackQueue.REPEAT_MODE_OFF to Res.string.repeat_mode_none,
        PlaybackQueue.REPEAT_MODE_ONE to Res.string.repeat_mode_current,
        PlaybackQueue.REPEAT_MODE_ALL to Res.string.repeat_mode_all,
    )

private val ResizeMode.title: StringResource
    get() =
        when (this) {
            ResizeMode.FIT -> Res.string.resize_mode_fit
            ResizeMode.ZOOM -> Res.string.resize_mode_zoom
            ResizeMode.FILL -> Res.string.resize_mode_fill
        }

private val ResizeMode.icon: DrawableResource
    get() =
        when (this) {
            ResizeMode.FIT -> Res.drawable.ic_resize_mode_fit
            ResizeMode.ZOOM -> Res.drawable.ic_resize_mode_zoom
            ResizeMode.FILL -> Res.drawable.ic_resize_mode_fill
        }

/** The options of the video player with what is currently chosen. */
@Composable
internal fun VideoMenuContent(
    controller: PlaybackController,
    options: VideoOptions,
    timer: SleepTimerControl,
    repeatMode: Int,
    onOpen: (PlayerSheet) -> Unit,
    modifier: Modifier = Modifier,
) {
    val repeat = RepeatModes.first { it.first == repeatMode }.second
    val none = stringResource(Res.string.none)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        MenuRow(Res.string.repeat_mode, Res.drawable.ic_repeat, stringResource(repeat)) {
            onOpen(PlayerSheet.REPEAT)
        }
        val resize = options.resizeMode
        MenuRow(Res.string.player_resize_mode, resize.icon, stringResource(resize.title)) {
            onOpen(PlayerSheet.RESIZE)
        }
        val speed = formatSpeed(controller.speed.effective)
        MenuRow(Res.string.playback_speed, Res.drawable.ic_speed, speed) {
            onOpen(PlayerSheet.PLAYBACK)
        }
        MenuRow(Res.string.sleep_timer, Res.drawable.ic_sleep, timerStatus(timer)) {
            onOpen(PlayerSheet.SLEEP_TIMER)
        }
        MenuRow(Res.string.quality, Res.drawable.ic_hd, options.qualitySummary) {
            onOpen(PlayerSheet.QUALITY)
        }
        val audio = options.audioTracks.firstOrNull { it.isSelected }?.label
        MenuRow(Res.string.audio_track, Res.drawable.ic_audio, audio) {
            onOpen(PlayerSheet.AUDIO_TRACK)
        }
        val caption = options.captions.firstOrNull { it.isSelected }?.label ?: none
        MenuRow(Res.string.captions, Res.drawable.ic_caption, caption) {
            onOpen(PlayerSheet.CAPTIONS)
        }
        val hasTranscript = options.transcriptTracks.isNotEmpty()
        val transcriptStatus =
            if (hasTranscript) null else stringResource(Res.string.no_captions_available)
        MenuRow(
            Res.string.export_transcript,
            Res.drawable.ic_share,
            transcriptStatus,
            isEnabled = hasTranscript,
        ) {
            onOpen(PlayerSheet.TRANSCRIPT_EXPORT)
        }
        MenuRow(Res.string.stats_for_nerds, Res.drawable.ic_info, null) {
            onOpen(PlayerSheet.STATS)
        }
    }
}

@Composable
private fun timerStatus(timer: SleepTimerControl): String {
    val millis = timer.timeLeftMillis
    if (millis <= 0) return stringResource(Res.string.disabled)
    val minutes = ((millis + MillisPerMinute - 1) / MillisPerMinute).toInt()
    return pluralStringResource(Res.plurals.minutes_left, minutes, minutes)
}

private const val MillisPerMinute = 60_000L

/** Material's opacity for disabled content. */
private const val DisabledAlpha = 0.38f

@Composable
private fun MenuRow(
    title: StringResource,
    icon: DrawableResource,
    value: String?,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    val alpha = if (isEnabled) 1f else DisabledAlpha
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = isEnabled, role = Role.Button, onClick = onClick)
            .alpha(alpha)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        Arrangement.spacedBy(20.dp),
        Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Column {
            Text(stringResource(title))
            value?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
internal fun repeatChoices(queue: QueueController): List<PlayerChoice> =
    RepeatModes.map { (mode, title) ->
        PlayerChoice(stringResource(title), queue.repeatMode == mode) { queue.repeatMode = mode }
    }

@Composable
internal fun resizeChoices(options: VideoOptions): List<PlayerChoice> =
    ResizeMode.entries.map { mode ->
        PlayerChoice(stringResource(mode.title), options.resizeMode == mode) {
            options.resizeMode = mode
        }
    }

@Composable
internal fun captionChoices(options: VideoOptions): List<PlayerChoice> {
    val captions = options.captions
    val isOff = captions.none { it.isSelected }
    return listOf(PlayerChoice(stringResource(Res.string.none), isOff, options::hideCaptions)) +
        captions
}

@Composable
internal fun ChoicesContent(
    title: StringResource,
    choices: List<PlayerChoice>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        SheetTitle(title)
        ChoicesList(choices, onDismiss)
    }
}

@Composable
internal fun ChoicesList(choices: List<PlayerChoice>, onDismiss: () -> Unit) {
    LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
        itemsIndexed(
            choices,
            key = { index, choice -> "${choice.label}_$index" },
            contentType = { _, _ -> "choice" },
        ) { _, choice ->
            Row(
                Modifier.fillMaxWidth()
                    .selectable(choice.isSelected, role = Role.RadioButton) {
                        onDismiss()
                        choice.select()
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                RadioButton(choice.isSelected, onClick = null)
                Text(choice.label)
            }
        }
    }
}

@Composable
internal fun SheetTitle(title: StringResource, modifier: Modifier = Modifier) {
    Text(
        stringResource(title),
        modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
internal fun StatsContent(
    stats: VideoStats,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        SheetTitle(Res.string.stats_for_nerds)
        Row(
            Modifier.fillMaxWidth().padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Stat(Res.string.video_id, stats.videoId, Modifier.weight(1f))
            IconButton({ onCopy(stats.videoId) }) {
                Icon(
                    painterResource(Res.drawable.ic_copy),
                    stringResource(Res.string.copy_tooltip),
                )
            }
        }
        Stat(Res.string.audio, stats.audioInfo)
        Stat(Res.string.video, stats.videoInfo)
        Stat(Res.string.quality, stats.videoQuality)
    }
}

@Composable
private fun Stat(title: StringResource, value: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            stringResource(title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(value)
    }
}
