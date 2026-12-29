package com.github.libretube.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.youtube.YouTubeRuntime

sealed interface PlaybackSource {
    data object GeneratedDash : PlaybackSource

    data class RemoteDash(val url: String) : PlaybackSource

    data object Sabr : PlaybackSource

    data class Hls(val url: String) : PlaybackSource

    data class Progressive(val url: String) : PlaybackSource

    data object None : PlaybackSource
}

fun PipedStream.isPlayableDashVideo(): Boolean = videoOnly == true && hasDashIndex()

fun PipedStream.isPlayableDashAudio(): Boolean = videoOnly != true && hasDashIndex()

private fun PipedStream.hasDashIndex(): Boolean {
    val hasUrl = !url.isNullOrBlank() && url?.startsWith("sabr://") != true
    val hasFormat = !mimeType.isNullOrBlank() && !codec.isNullOrBlank()
    val hasRanges = initStart != null && initEnd != null && indexStart != null
    return hasUrl && hasFormat && hasRanges && (indexEnd ?: 0) > 0
}

/**
 * Paired extraction result bundling streams, client-matched transport context, and chosen source.
 */
data class ResolvedPlaybackStream(
    val videoId: String,
    val streams: Streams,
    val transportContext: StreamTransportContext,
    val source: PlaybackSource,
)

/**
 * Whether both links lead to the same file, so that reading can go on at the same byte. A file that
 * was encoded again has the same format, but not the same bytes.
 */
fun PipedStream.isSameFileAs(other: PipedStream): Boolean {
    val isSameFormat =
        itag != null &&
            itag == other.itag &&
            audioTrackId == other.audioTrackId &&
            xtags.orEmpty() == other.xtags.orEmpty() &&
            (isDrc == true) == (other.isDrc == true)
    val isIdentified = (lastModified ?: 0L) > 0L || contentLength > 0L
    val isSameVersion = lastModified == other.lastModified && contentLength == other.contentLength
    return isSameFormat && isIdentified && isSameVersion
}

/**
 * Resolves playable YouTube streams with their client-matched [StreamTransportContext] and
 * [PlaybackSource], while keeping [MediaServiceRepository] as the ADR-0001 Allowlist seam.
 * [StreamRecovery] decides when to do so again.
 */
class PlaybackStreamResolver(
    private val repository: MediaServiceRepository = MediaServiceRepository.instance,
) {
    /**
     * Fetches streams through [repository], pairs them immediately with the matching
     * [StreamTransportContext], and chooses an openable [PlaybackSource].
     *
     * @param avoidsDirectLinks see [StreamRecovery.avoidsDirectLinks]
     */
    suspend fun resolve(
        videoId: String,
        avoidsDirectLinks: Boolean = false,
    ): ResolvedPlaybackStream {
        val streams = repository.getStreams(videoId)
        val transportContext = repository.getStreamTransportContext(videoId)
        val source = choosePlaybackSource(streams, avoidsDirectLinks)
        runCatching {
            YouTubeRuntime.logger.i(
                LOG_TAG,
                "resolved videoId=$videoId source=${source::class.simpleName} " +
                    "videos=${streams.videoStreams.size} audios=${streams.audioStreams.size} " +
                    "hls=${!streams.hls.isNullOrBlank()} " +
                    "sabr=${!streams.serverAbrStreamingUrl.isNullOrBlank()} " +
                    "ua=${transportContext.userAgent?.substringBefore('/')}",
            )
        }
        return ResolvedPlaybackStream(
            videoId = videoId,
            streams = streams,
            transportContext = transportContext,
            source = source,
        )
    }

    fun invalidate(videoId: String) {
        repository.invalidateStreamsCache(videoId)
    }

    /** Evicts cached streams and resolves a fresh stream + transport pair for [videoId]. */
    suspend fun resolveFresh(
        videoId: String,
        avoidsDirectLinks: Boolean = false,
    ): ResolvedPlaybackStream {
        repository.invalidateStreamsCache(videoId)
        return resolve(videoId, avoidsDirectLinks)
    }

    companion object {
        private const val LOG_TAG = "TubikPlayer"
        private const val PROGRESSIVE_HEIGHT_WEIGHT = 1_000

        /**
         * Picks a stream that ExoPlayer can actually open. A plain video URL without an index range
         * cannot be used for a generated DASH manifest.
         */
        fun choosePlaybackSource(
            streams: Streams,
            avoidsDirectLinks: Boolean = false,
        ): PlaybackSource =
            if (streams.isLive) {
                val dash = streams.dash
                val hls = streams.hls
                when {
                    !dash.isNullOrBlank() -> PlaybackSource.RemoteDash(dash)
                    !hls.isNullOrBlank() -> PlaybackSource.Hls(hls)
                    else -> PlaybackSource.None
                }
            } else {
                chooseVodPlaybackSource(streams, avoidsDirectLinks)
            }

        private fun chooseVodPlaybackSource(
            streams: Streams,
            avoidsDirectLinks: Boolean,
        ): PlaybackSource {
            val hls = streams.hls
            val playableVideo = streams.videoStreams.any { it.isPlayableDashVideo() }
            val playableAudio = streams.audioStreams.any { it.isPlayableDashAudio() }
            val hasSabr =
                !streams.serverAbrStreamingUrl.isNullOrBlank() &&
                    !streams.videoPlaybackUstreamerConfig.isNullOrBlank()
            val progressiveUrl = pickProgressiveUrl(streams)
            return when {
                avoidsDirectLinks && !hls.isNullOrBlank() -> PlaybackSource.Hls(hls)
                playableVideo && playableAudio -> PlaybackSource.GeneratedDash
                hasSabr -> PlaybackSource.Sabr
                !hls.isNullOrBlank() -> PlaybackSource.Hls(hls)
                playableVideo || playableAudio -> PlaybackSource.GeneratedDash
                !progressiveUrl.isNullOrBlank() -> PlaybackSource.Progressive(progressiveUrl)
                else -> PlaybackSource.None
            }
        }

        private fun pickProgressiveUrl(streams: Streams): String? =
            streams.videoStreams
                .filter { it.videoOnly == false && it.url?.startsWith("http") == true }
                .maxByOrNull { (it.height ?: 0) * PROGRESSIVE_HEIGHT_WEIGHT + (it.bitrate ?: 0) }
                ?.url
    }
}
