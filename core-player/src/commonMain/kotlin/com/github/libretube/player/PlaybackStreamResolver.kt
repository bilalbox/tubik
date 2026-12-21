package com.github.libretube.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.player.parser.SabrStreamException
import com.github.libretube.youtube.YouTubeRuntime
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.CancellationException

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

sealed interface StreamRecoveryOutcome {
    data class Recovered(
        val resolved: ResolvedPlaybackStream,
        val resumePositionMs: Long,
    ) : StreamRecoveryOutcome

    data class Failed(val error: Throwable) : StreamRecoveryOutcome

    data object Stale : StreamRecoveryOutcome
}

/**
 * Resolves playable YouTube streams with their client-matched [StreamTransportContext] and
 * [PlaybackSource], and coordinates bounded single-retry recovery on HTTP 403/410 or SABR reload
 * directives while keeping [MediaServiceRepository] as the ADR-0001 Allowlist seam.
 */
class PlaybackStreamResolver(
    private val repository: MediaServiceRepository = MediaServiceRepository.instance,
    private val maxRetries: Int = MAX_STREAM_REFRESH_RETRIES,
) {
    @Volatile private var activeVideoId: String? = null

    @Volatile private var retryCount: Int = 0

    @Volatile
    var isRefreshing: Boolean = false
        private set

    @Synchronized
    fun onVideoStarted(videoId: String) {
        activeVideoId = videoId
        retryCount = 0
        isRefreshing = false
    }

    /**
     * Fetches streams through [repository], pairs them immediately with the matching
     * [StreamTransportContext], and chooses an openable [PlaybackSource].
     */
    suspend fun resolve(videoId: String): ResolvedPlaybackStream {
        val streams = repository.getStreams(videoId)
        val transportContext = repository.getStreamTransportContext(videoId)
        val source = choosePlaybackSource(streams)
        val _ = runCatching {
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
    suspend fun resolveFresh(videoId: String): ResolvedPlaybackStream {
        repository.invalidateStreamsCache(videoId)
        return resolve(videoId)
    }

    @Synchronized
    fun hasPendingRecovery(videoId: String?, error: Throwable?): Boolean {
        if (videoId.isNullOrBlank() || videoId != activeVideoId) return false
        return isRefreshing || canStartNewRecovery(videoId, error)
    }

    @Synchronized
    fun beginRecoveryIfEligible(videoId: String?, error: Throwable?): Boolean {
        val eligible = canStartNewRecovery(videoId, error)
        if (eligible) {
            isRefreshing = true
            retryCount++
            val _ = runCatching {
                YouTubeRuntime.logger.i(
                    LOG_TAG,
                    "recovery_start videoId=$videoId retry=$retryCount/$maxRetries " +
                        "error=${error?.javaClass?.simpleName}",
                )
            }
        }
        return eligible
    }

    /** Evicts cached streams and resolves a fresh stream + transport pair for [videoId]. */
    suspend fun recover(videoId: String, resumePositionMs: Long): StreamRecoveryOutcome {
        return try {
            val outcome = runCatching {
                repository.invalidateStreamsCache(videoId)
                val fresh = resolve(videoId)
                if (activeVideoId != videoId) {
                    StreamRecoveryOutcome.Stale
                } else {
                    StreamRecoveryOutcome.Recovered(
                        resolved = fresh,
                        resumePositionMs = resumePositionMs.coerceAtLeast(0L),
                    )
                }
            }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    StreamRecoveryOutcome.Failed(error)
                }
            val _ = runCatching {
                YouTubeRuntime.logger.i(
                    LOG_TAG,
                    "recovery_done videoId=$videoId outcome=${outcome::class.simpleName}",
                )
            }
            outcome
        } finally {
            synchronized(this) {
                if (activeVideoId == videoId) {
                    isRefreshing = false
                }
            }
        }
    }

    /**
     * Idle during startup or while recovery is pending must not tear the player down; idle after
     * playback started with no controllers or recovery means the session is done.
     */
    fun shouldDestroyOnIdle(
        videoId: String?,
        playerError: Throwable?,
        isTransitioning: Boolean,
        hasPlaybackStarted: Boolean,
        hasConnectedControllers: Boolean,
    ): Boolean {
        val canStop = hasPlaybackStarted && !hasConnectedControllers && !isTransitioning
        return canStop && !hasPendingRecovery(videoId, playerError)
    }

    fun isRecoverableError(error: Throwable?): Boolean {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current = error
        var depth = 0
        var recoverable = false
        while (current != null && depth < MAX_CAUSE_DEPTH && visited.add(current)) {
            if (isRecoverableSingleError(current)) {
                recoverable = true
                break
            }
            current = current.cause
            depth++
        }
        return recoverable
    }

    @Synchronized
    private fun canStartNewRecovery(videoId: String?, error: Throwable?): Boolean {
        val matchesActive = !videoId.isNullOrBlank() && videoId == activeVideoId
        val withinBudget = !isRefreshing && retryCount < maxRetries
        return matchesActive && withinBudget && isRecoverableError(error)
    }

    private fun isRecoverableSingleError(error: Throwable): Boolean =
        when (error) {
            is HttpFailure -> error.code in RECOVERABLE_HTTP_CODES
            is SabrStreamException ->
                error.isReloadRequired || error.httpStatusCode in RECOVERABLE_HTTP_CODES
            else -> false
        }

    companion object {
        private const val LOG_TAG = "TubikPlayer"
        const val MAX_STREAM_REFRESH_RETRIES = 1
        private const val MAX_CAUSE_DEPTH = 16
        private const val PROGRESSIVE_HEIGHT_WEIGHT = 1_000
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_GONE = 410
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private val RECOVERABLE_HTTP_CODES =
            setOf(HTTP_FORBIDDEN, HTTP_NOT_FOUND, HTTP_GONE, HTTP_RANGE_NOT_SATISFIABLE)

        /**
         * Picks a stream that ExoPlayer can actually open. A plain video URL without an index range
         * cannot be used for a generated DASH manifest.
         */
        fun choosePlaybackSource(streams: Streams): PlaybackSource =
            if (streams.isLive) {
                val dash = streams.dash
                val hls = streams.hls
                when {
                    !dash.isNullOrBlank() -> PlaybackSource.RemoteDash(dash)
                    !hls.isNullOrBlank() -> PlaybackSource.Hls(hls)
                    else -> PlaybackSource.None
                }
            } else {
                chooseVodPlaybackSource(streams)
            }

        private fun chooseVodPlaybackSource(streams: Streams): PlaybackSource {
            val hls = streams.hls
            val playableVideo = streams.videoStreams.any { it.isPlayableDashVideo() }
            val playableAudio = streams.audioStreams.any { it.isPlayableDashAudio() }
            val hasSabr =
                !streams.serverAbrStreamingUrl.isNullOrBlank() &&
                    !streams.videoPlaybackUstreamerConfig.isNullOrBlank()
            val progressiveUrl = pickProgressiveUrl(streams)
            return when {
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
