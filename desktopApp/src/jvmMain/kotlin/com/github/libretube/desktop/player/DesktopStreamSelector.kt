package com.github.libretube.desktop.player

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.Subtitle
import com.github.libretube.player.ResolvedPlaybackStream
import com.github.libretube.player.manifest.SabrRepresentation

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
        val muxed = if (video == null || audio == null) pickMuxed(streams, maxHeight) else null
        return when {
            video != null && audio != null ->
                DesktopAdaptiveStreams(video, audio, streams.subtitles)
            muxed != null -> DesktopAdaptiveStreams(muxed, muxed, streams.subtitles)
            else -> null
        }
    }

    fun choose(resolved: ResolvedPlaybackStream, maxHeight: Int = DEFAULT_MAX_HEIGHT) =
        choose(resolved.streams, maxHeight)

    /** Loudest progressive audio stream; used for online audio-only playback. */
    fun chooseAudio(streams: Streams): PipedStream? =
        pickAudio(streams) ?: pickMuxed(streams, DEFAULT_MAX_HEIGHT)

    fun chooseAudio(resolved: ResolvedPlaybackStream): PipedStream? = chooseAudio(resolved.streams)

    fun chooseSabr(
        streams: Streams,
        maxHeight: Int = DEFAULT_MAX_HEIGHT,
    ): Pair<SabrRepresentation?, SabrRepresentation>? {
        val audio = chooseSabrAudio(streams) ?: return null
        val videoCandidates =
            streams.videoStreams.filter { it.videoOnly == true && it.itag != null }
        val video =
            videoCandidates
                .filter { (it.height ?: 0) <= maxHeight }
                .maxByOrNull { (it.height ?: 0) * HEIGHT_WEIGHT + (it.fps ?: 0) }
                ?: videoCandidates.minByOrNull { it.height ?: Int.MAX_VALUE }
        return video?.let(::SabrRepresentation) to audio
    }

    fun chooseSabrAudio(streams: Streams): SabrRepresentation? =
        streams.audioStreams
            .filter { it.videoOnly != true && it.itag != null }
            .maxByOrNull { it.bitrate ?: 0 }
            ?.let(::SabrRepresentation)

    private fun pickVideo(streams: Streams, maxHeight: Int): PipedStream? {
        val candidates = streams.videoStreams.filter { it.videoOnly == true && isHttp(it.url) }
        return candidates
            .filter { (it.height ?: 0) <= maxHeight }
            .maxByOrNull { (it.height ?: 0) * HEIGHT_WEIGHT + (it.fps ?: 0) }
            ?: candidates.minByOrNull { it.height ?: Int.MAX_VALUE }
    }

    private fun pickAudio(streams: Streams): PipedStream? =
        streams.audioStreams
            .filter { it.videoOnly != true && isHttp(it.url) }
            .maxByOrNull { it.bitrate ?: 0 }

    private fun pickMuxed(streams: Streams, maxHeight: Int): PipedStream? {
        val candidates = streams.videoStreams.filter { it.videoOnly == false && isHttp(it.url) }
        return candidates
            .filter { (it.height ?: 0) <= maxHeight }
            .maxByOrNull { (it.height ?: 0) * HEIGHT_WEIGHT + (it.fps ?: 0) }
            ?: candidates.minByOrNull { it.height ?: Int.MAX_VALUE }
    }

    private fun isHttp(url: String?) = !url.isNullOrBlank() && url.startsWith("http")

    const val DEFAULT_MAX_HEIGHT = 1080
    private const val HEIGHT_WEIGHT = 1_000
}
