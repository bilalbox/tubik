// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.player

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.PlaybackPolicy
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.quality
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private const val PreviewSpeed = 1.25f
private const val PreviewPitch = -1.5f
private const val PreviewMillis = 754_000L

internal class PreviewPlayer(override val speed: SpeedState, override val pitch: Float = 0f) :
    PlaybackController {
    override val skipsSilence = true

    override fun choosePreferredSpeed(speed: Float) = Unit

    override fun changePitch(semitones: Float) = Unit

    override fun skipSilence(skip: Boolean) = Unit

    override fun seekTo(positionMillis: Long) = Unit

    override fun play(videoId: String) = Unit
}

internal object PreviewOptions : VideoOptions {
    override var resizeMode = ResizeMode.FIT
    override val videoTitle = "Sample video"
    override val qualitySummary = "1080p - Auto"
    override val qualities =
        listOf("Auto", "1080p", "720p").mapIndexed { i, label -> PlayerChoice(label, i == 0) {} }
    override val audioTracks = listOf(PlayerChoice("English - original", true) {})
    override val captions = listOf(PlayerChoice("English", false) {})
    override val transcriptTracks =
        listOf(
            TranscriptTrack("en", "English", isActive = true),
            TranscriptTrack("es-auto", "Spanish (auto-generated)", isActive = false),
        )
    override val stats =
        VideoStats("dQw4w9WgXcQ", "avc1.640028 2.3 Mbps", "1920x1080 30fps", "opus 128 kbps")

    override fun hideCaptions() = Unit

    override fun copy(text: String) = Unit

    override suspend fun loadTranscript(trackId: String, includeTimestamps: Boolean) = ""

    override fun shareTranscript(title: String, text: String) = Unit
}

internal class PreviewTimer(override val timeLeftMillis: Long = 0) : SleepTimerControl {
    override fun start(minutes: Long) = Unit

    override fun stop() = Unit
}

@Composable
private fun PreviewSheet(content: @Composable () -> Unit) {
    TubikTheme(isSystemInDarkTheme()) {
        // The content only: Robolectric never settles on a Compose dialog window.
        Surface(Modifier.fillMaxSize()) { content() }
    }
}

@PreviewScreens
@Composable
private fun VideoMenuPreview() = PreviewSheet {
    VideoMenuContent(
        PreviewPlayer(SpeedState(PreviewSpeed)),
        PreviewOptions,
        PreviewTimer(PreviewMillis),
        {},
    )
}

@PreviewScreens
@Composable
private fun PlaybackOptionsPreview() = PreviewSheet {
    PlaybackOptionsContent(PreviewPlayer(SpeedState(2f), pitch = PreviewPitch))
}

@PreviewScreens
@Composable
private fun PlaybackOptionsMusicRemovalPreview() = PreviewSheet {
    PlaybackOptionsContent(
        PreviewPlayer(SpeedState(PlaybackPolicy.MAX_SPEED_WITH_MUSIC_REMOVAL, removesMusic = true)),
    )
}

@PreviewScreens
@Composable
private fun SleepTimerPreview() = PreviewSheet { SleepTimerContent(PreviewTimer()) }

@PreviewScreens
@Composable
private fun SleepTimerRunningPreview() = PreviewSheet {
    SleepTimerContent(PreviewTimer(PreviewMillis))
}

@PreviewScreens
@Composable
private fun QualityPreview() = PreviewSheet {
    ChoicesContent(Res.string.quality, PreviewOptions.qualities, {})
}

@PreviewScreens
@Composable
private fun StatsPreview() = PreviewSheet { StatsContent(PreviewOptions.stats, {}) }

@PreviewScreens
@Composable
private fun ChaptersPreview() = PreviewSheet {
    val chapters =
        listOf(
            ChapterSegment("Introduction", start = 0),
            ChapterSegment("Highlight", start = 70, isHighlight = true),
            ChapterSegment("A chapter with a title that is much longer than one line", start = 95),
        )
    ChaptersContent(ChapterList(chapters, current = 1, videoSeconds = 4000), null, {})
}

@PreviewScreens
@Composable
private fun PlayerPanelPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        PlayerPanel({}) {
            val chapters = listOf(ChapterSegment("Introduction", start = 0))
            ChaptersContent(ChapterList(chapters, current = 0, videoSeconds = 60), null, {})
        }
    }
}

@Preview(name = "NarrowLargeText", widthDp = 320, heightDp = 640, fontScale = 2f)
@PreviewScreens
@Composable
private fun QueuePreview() = PreviewSheet {
    val items =
        listOf("First video", "A video with a title that is much longer than one line", "Third")
            .mapIndexed { i, title ->
                StreamItem("id$i", title = title, uploaderName = "Channel", duration = 640)
            }
    QueueList(QueueState(items, "id1"), null, QueueRowActions({}, {}, { _, _ -> }))
}
