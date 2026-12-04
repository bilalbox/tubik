package com.github.libretube.desktop.player

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.Subtitle
import com.github.libretube.player.ResolvedPlaybackStream

/** Adaptive progressive pair FFmpeg can open (not a DASH manifest). */
data class DesktopAdaptiveStreams(
    val video: PipedStream,
    val audio: PipedStream,
    val captions: List<Subtitle>,
)

/**
 * Picks the tallest progressive video ≤ [maxHeight] and the highest-bitrate audio, matching the
 * spike's resolve() heuristics for JavaCV.
 */
object DesktopStreamSelector {
    fun choose(streams: Streams, maxHeight: Int = DEFAULT_MAX_HEIGHT): DesktopAdaptiveStreams? {
        val video = pickVideo(streams, maxHeight)
        val audio = pickAudio(streams)
        return if (video != null && audio != null) {
            DesktopAdaptiveStreams(video, audio, streams.subtitles)
        } else {
            null
        }
    }

    fun choose(resolved: ResolvedPlaybackStream, maxHeight: Int = DEFAULT_MAX_HEIGHT) =
        choose(resolved.streams, maxHeight)

    /** Loudest progressive audio stream; used for online audio-only playback. */
    fun chooseAudio(streams: Streams): PipedStream? = pickAudio(streams)

    fun chooseAudio(resolved: ResolvedPlaybackStream): PipedStream? = pickAudio(resolved.streams)

    private fun pickVideo(streams: Streams, maxHeight: Int): PipedStream? =
        streams.videoStreams
            .filter { it.videoOnly == true && isHttp(it.url) }
            .filter { (it.height ?: 0) <= maxHeight }
            .maxByOrNull { (it.height ?: 0) * HEIGHT_WEIGHT + (it.fps ?: 0) }

    private fun pickAudio(streams: Streams): PipedStream? =
        streams.audioStreams
            .filter { it.videoOnly != true && isHttp(it.url) }
            .maxByOrNull { it.bitrate ?: 0 }

    private fun isHttp(url: String?) = !url.isNullOrBlank() && url.startsWith("http")

    const val DEFAULT_MAX_HEIGHT = 1080
    private const val HEIGHT_WEIGHT = 1_000
}
