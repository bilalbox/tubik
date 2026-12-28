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
 * Picks the tallest progressive video ≤ maxHeight and the best audio of one audio track.
 *
 * On a video with several languages, the audio track is [audioTrackId] when the video has it,
 * otherwise the one YouTube marks original; dubbed, descriptive and secondary tracks are the last
 * resort. Only within that track does the bitrate decide, because a dub often edges out the
 * original: the highest wins, or the lowest when the user asked for that.
 */
object DesktopStreamSelector {
    fun choose(
        streams: Streams,
        maxHeight: Int = DEFAULT_MAX_HEIGHT,
        audioTrackId: String? = null,
        lowestAudio: Boolean = false,
    ): DesktopAdaptiveStreams? {
        val video = pickVideo(streams, maxHeight)
        val audio = pickAudio(streams, audioTrackId, lowestAudio)
        val muxed = if (video == null || audio == null) pickMuxed(streams, maxHeight) else null
        return when {
            video != null && audio != null ->
                DesktopAdaptiveStreams(video, audio, streams.subtitles)
            muxed != null -> DesktopAdaptiveStreams(muxed, muxed, streams.subtitles)
            else -> null
        }
    }

    fun choose(
        resolved: ResolvedPlaybackStream,
        maxHeight: Int = DEFAULT_MAX_HEIGHT,
        audioTrackId: String? = null,
        lowestAudio: Boolean = false,
    ) = choose(resolved.streams, maxHeight, audioTrackId, lowestAudio)

    /** Best progressive audio of the preferred track; used for online audio-only playback. */
    fun chooseAudio(
        streams: Streams,
        audioTrackId: String? = null,
        lowestAudio: Boolean = false,
    ): PipedStream? =
        pickAudio(streams, audioTrackId, lowestAudio) ?: pickMuxed(streams, DEFAULT_MAX_HEIGHT)

    fun chooseAudio(
        resolved: ResolvedPlaybackStream,
        audioTrackId: String? = null,
        lowestAudio: Boolean = false,
    ): PipedStream? = chooseAudio(resolved.streams, audioTrackId, lowestAudio)

    fun chooseSabr(
        streams: Streams,
        maxHeight: Int = DEFAULT_MAX_HEIGHT,
        audioTrackId: String? = null,
        lowestAudio: Boolean = false,
    ): Pair<SabrRepresentation?, SabrRepresentation>? {
        val audio = chooseSabrAudio(streams, audioTrackId, lowestAudio) ?: return null
        val videoCandidates =
            streams.videoStreams.filter { it.videoOnly == true && it.itag != null }
        val video =
            videoCandidates
                .filter { (it.height ?: 0) <= maxHeight }
                .maxByOrNull { (it.height ?: 0) * HEIGHT_WEIGHT + (it.fps ?: 0) }
                ?: videoCandidates.minByOrNull { it.height ?: Int.MAX_VALUE }
        return video?.let(::SabrRepresentation) to audio
    }

    fun chooseSabrAudio(
        streams: Streams,
        audioTrackId: String? = null,
        lowestAudio: Boolean = false,
    ): SabrRepresentation? =
        bestOfPreferredTrack(
                streams.audioStreams.filter { it.videoOnly != true && it.itag != null },
                audioTrackId,
                lowestAudio,
            )
            ?.let(::SabrRepresentation)

    /**
     * The audio stream to show as chosen for [audioTrackId], or for the default track when null.
     */
    fun bestOfPreferredTrack(
        candidates: List<PipedStream>,
        audioTrackId: String?,
        lowest: Boolean = false,
    ): PipedStream? {
        val chosen =
            audioTrackId?.let { id -> candidates.filter { it.audioTrackId == id } }.orEmpty()
        val original = candidates.filter { it.audioTrackType.equals(ORIGINAL, ignoreCase = true) }
        val notDubbed = candidates.filter { stream ->
            NON_DEFAULT_TYPES.none { stream.audioTrackType.equals(it, ignoreCase = true) }
        }
        val pool = chosen.ifEmpty { original }.ifEmpty { notDubbed }.ifEmpty { candidates }
        val normal = pool.filter { it.isDrc != true }.ifEmpty { pool }
        return if (lowest) normal.minByOrNull { it.bitrate ?: Int.MAX_VALUE }
        else normal.maxByOrNull { it.bitrate ?: 0 }
    }

    private fun pickVideo(streams: Streams, maxHeight: Int): PipedStream? {
        val candidates = streams.videoStreams.filter { it.videoOnly == true && isHttp(it.url) }
        return candidates
            .filter { (it.height ?: 0) <= maxHeight }
            .maxByOrNull { (it.height ?: 0) * HEIGHT_WEIGHT + (it.fps ?: 0) }
            ?: candidates.minByOrNull { it.height ?: Int.MAX_VALUE }
    }

    private fun pickAudio(
        streams: Streams,
        audioTrackId: String?,
        lowest: Boolean,
    ): PipedStream? =
        bestOfPreferredTrack(
            streams.audioStreams.filter { it.videoOnly != true && isHttp(it.url) },
            audioTrackId,
            lowest,
        )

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

    /** NewPipe's `AudioTrackType` names, as `NewPipeMappers` stores them. */
    private const val ORIGINAL = "ORIGINAL"
    private val NON_DEFAULT_TYPES = listOf("DUBBED", "DESCRIPTIVE", "SECONDARY")
}
