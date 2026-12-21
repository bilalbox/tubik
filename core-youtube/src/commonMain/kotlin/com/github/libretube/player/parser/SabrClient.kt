package com.github.libretube.player.parser

import com.github.libretube.api.poToken.PoTokenGenerator
import com.github.libretube.constants.YouTubeUrls
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.manifest.SabrRepresentation
import com.github.libretube.player.manifest.SabrStreamManifest
import com.github.libretube.youtube.SabrPlatformCapabilities
import com.github.libretube.youtube.YouTubeLogger
import com.github.libretube.youtube.YouTubeRuntime
import com.google.protobuf.ByteString
import java.time.Instant
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import misc.Common.FormatId
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import video_streaming.ClientAbrStateOuterClass.ClientAbrState
import video_streaming.MediaCapabilitiesOuterClass.MediaCapabilities
import video_streaming.MediaCapabilitiesOuterClass.MediaCapabilities.VideoFormatCapability
import video_streaming.StreamerContextOuterClass.StreamerContext
import video_streaming.VideoPlaybackAbrRequestOuterClass.VideoPlaybackAbrRequest

/**
 * A SABR/UMP streaming client.
 *
 * Handles the fetching and processing of streaming media data using the UMP protocol.
 */
class SabrClient(
    /** Unique identifier for the SABR stream resource. */
    private val videoId: String,
    /** The URL pointing to the SABR/UMP stream. */
    url: String,
    /** UStreamer configuration data. */
    private val ustreamerConfig: ByteString,
    private val transportContext: StreamTransportContext =
        StreamTransportContext(videoId = videoId),
    private val capabilities: SabrPlatformCapabilities = YouTubeRuntime.sabrCapabilities,
    private val logger: YouTubeLogger = YouTubeRuntime.logger,
) {
    private val poTokenProvider: PoTokenProvider = transportContext.poTokenProvider
    @Suppress("InjectDispatcher") // Single-threaded UMP/SABR state serialization
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val client: OkHttpClient = transportContext.httpClient
    private val processor: SabrPartProcessor

    /** Audio format representation. */
    private var audioFormat: SabrRepresentation? = null

    /** Optional video format representation. */
    private var videoFormat: SabrRepresentation? = null

    /** Sequence number of the request. */
    private var requestNumber = 1

    /** Timestamp of the last seek. */
    var lastSeekMs: Long? = null

    /** Timestamp when the last request was made. */
    private var lastRequestMs: Long? = null

    /** Timestamp when the user/player last selected a format. */
    var lastManualFormatSelectionMs: Long? = null

    /** Timestamp when the user last made an action. */
    var lastActionMs: Long? = null

    var url: String
        get() = processor.url
        set(value) {
            processor.url = value
        }

    internal val currentPoToken: ByteString?
        get() = processor.poToken

    val connectionPool: ConnectionPool
        get() = client.connectionPool

    constructor(
        manifest: SabrStreamManifest,
        transportContext: StreamTransportContext =
            StreamTransportContext(videoId = manifest.videoId),
    ) : this(
        videoId = manifest.videoId,
        url = manifest.serverAbrStreamingUrl,
        ustreamerConfig = ByteString.copyFrom(manifest.videoPlaybackUstreamerConfig),
        transportContext = transportContext,
    )

    init {
        val initialPoToken =
            (poTokenProvider as? PoTokenGenerator)
                ?.getCachedWebClientPoToken()
                ?.streamingDataPoToken
                ?.let { ByteString.copyFrom(it.toByteArray()) }

        processor =
            SabrPartProcessor(
                videoId = videoId,
                url = url,
                poToken = initialPoToken,
                logger = logger,
                refreshPoToken = ::generatePoToken,
            )
    }

    fun selectFormat(representation: SabrRepresentation) {
        if (videoFormat == representation || audioFormat == representation) {
            return
        }

        if (representation.format.isAudio) {
            audioFormat = representation
        } else if (representation.format.isVideo) {
            videoFormat = representation
        }
    }

    /**
     * Get the number of the last segment.
     *
     * Calling [getNextSegment] with [PlaybackRequest.segment] set to a value larger than the last
     * segment number will crash the client.
     */
    fun getEndSegmentNumber(formatId: FormatId): Long? = runBlocking {
        withContext(dispatcher) { processor.initializedFormats[formatId.itag]?.endSegmentNumber }
    }

    /**
     * Returns the segment specified in [playbackRequest]. Segments are usually of a length between
     * 2 and 10 seconds.
     */
    fun getNextSegment(playbackRequest: PlaybackRequest): Segment? {
        val itag = playbackRequest.format.itag
        val _ = runCatching {
            logger.d(
                TAG,
                "getNextSegment: loading media data for $itag at position ${playbackRequest.playerPosition}",
            )
        }

        return runBlocking {
            // ensure that the data is only ever accessed by a single thread
            withContext(dispatcher) {
                processor.fatalError?.let { error ->
                    throw SabrStreamException(
                        message = "SABR error: ${error.type}",
                        httpStatusCode = error.code.takeIf { it > 0 },
                        isReloadRequired = true,
                    )
                }
                assert(
                    playbackRequest.playerPosition <
                        (processor.initializedFormats[itag]?.duration ?: Long.MAX_VALUE),
                ) {
                    "Requested segment for finished format"
                }
                processor.initializedFormats[itag]
                    ?.bufferedSegments
                    ?.keys
                    ?.retainAll(playbackRequest.bufferedSegments)

                var format = processor.initializedFormats[itag]
                if (format == null || !format.hasSegment(playbackRequest.segment)) {
                    // remove segments that were downloaded, but never requested by the player
                    // (e.g. due to seeking), to avoid keeping them around forever and leaking
                    // memory
                    format?.downloadedSegments?.clear()

                    // fetch new data, following SABR redirects / attestation updates when needed
                    var attempt = 0
                    var shouldRetry = true
                    while (attempt < MAX_CONTROL_RETRIES && shouldRetry) {
                        attempt++
                        val urlBefore = processor.url
                        val poTokenBefore = processor.poToken
                        media(playbackRequest)

                        // clear previous formats to prevent advertising stale data to the server
                        processor.initializedFormats.keys.retainAll {
                            audioFormat?.stream?.itag == it || videoFormat?.stream?.itag == it
                        }
                        format = processor.initializedFormats[itag]
                        val hasSegment =
                            format != null && format.hasSegment(playbackRequest.segment)
                        val controlUpdated =
                            processor.url != urlBefore || processor.poToken != poTokenBefore
                        shouldRetry = !hasSegment && controlUpdated
                    }
                }
                return@withContext format?.getSegment(playbackRequest.segment)
            }
        }
    }

    private suspend fun media(playbackRequest: PlaybackRequest) {
        val data = fetchStreamData(playbackRequest, audioFormat, videoFormat)
        val parser = UmpParser(data)
        while (true) {
            val part = parser.readPart() ?: break
            processor.processPart(part)
        }
        assert(!parser.hasRemaining()) { "Parser has left-over data" }
    }

    private suspend fun fetchStreamData(
        playbackRequest: PlaybackRequest,
        audioFormat: SabrRepresentation?,
        videoFormat: SabrRepresentation?,
    ): ByteArray {
        processor.backoffTime?.let { backoff ->
            val _ = runCatching {
                logger.i(TAG, "fetchStreamData: Waiting for ${backoff}ms before making a request")
            }
            delay(backoff.toLong())
            processor.backoffTime = null
        }

        val playbackRequestProto = buildAbrRequest(playbackRequest, audioFormat, videoFormat)
        val rn = requestNumber++
        val requestUrl =
            processor.url
                .toHttpUrlOrNull()
                ?.newBuilder()
                ?.setQueryParameter("rn", rn.toString())
                ?.build()
                ?.toString()
                ?: if ('?' in processor.url) "${processor.url}&rn=$rn"
                else "${processor.url}?rn=$rn"
        val resolvedUserAgent = transportContext.resolveUserAgent(requestUrl)

        val requestBuilder = Request.Builder().url(requestUrl)
        for ((headerName, headerValue) in transportContext.headers) {
            requestBuilder.header(headerName, headerValue)
        }
        val request =
            requestBuilder
                .header("Content-Type", CONTENT_TYPE)
                .header("Accept-Encoding", ENCODING)
                .header("Accept", ACCEPT)
                .header("Origin", YouTubeUrls.YOUTUBE_FRONTEND_URL)
                .header("Referer", "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/")
                .header("User-Agent", resolvedUserAgent)
                .post(playbackRequestProto.toByteArray().toRequestBody(CONTENT_TYPE.toMediaType()))
                .build()

        lastRequestMs = Instant.now().toEpochMilli()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            val _ = runCatching { logger.e(TAG, "fetchStreamData: Failed to fetch data ($code)") }
            throw SabrStreamException(
                message = "HTTP request failed: $code",
                httpStatusCode = code,
                isReloadRequired = code == HTTP_FORBIDDEN || code == HTTP_GONE,
            )
        }

        return response.use { it.body.bytes() }
    }

    // Protobuf builder assembly for VideoPlaybackAbrRequest.
    @Suppress("CyclomaticComplexMethod", "LongMethod")
    private fun buildAbrRequest(
        playbackRequest: PlaybackRequest,
        audioFormat: SabrRepresentation?,
        videoFormat: SabrRepresentation?,
    ): VideoPlaybackAbrRequest {
        val now = Instant.now().toEpochMilli()
        val xtags = audioFormat?.formatId()?.xtags?.let { Xtags(it) }
        val supportsHdr = runCatching { capabilities.supportsHdr() }.getOrDefault(false)
        val bitrateEstimate = runCatching {
            capabilities.bitrateEstimate()
        }
            .getOrDefault(1_000_000L)

        val clientState =
            ClientAbrState.newBuilder()
                .setPlayerTimeMs(playbackRequest.segmentStartTimeMs)
                .setMediaCapabilities(
                    MediaCapabilities.newBuilder()
                        .setHdrModeBitmask(if (supportsHdr) HDR_MODE_BITMASK else 0)
                        .addAllVideoFormatCapabilities(
                            VideoFormatCapability.VideoCodec.entries.map {
                                VideoFormatCapability.newBuilder()
                                    .setVideoCodec(it.ordinal)
                                    .setIs10BitSupported(true)
                                    .setEfficient(true)
                                    .build()
                            },
                        )
                        .build(),
                )
                .setEnabledTrackTypesBitfield(if (videoFormat == null) 1 else 0)
                .setPlaybackRate(playbackRequest.playbackSpeed)
                .setElapsedWallTimeMs(lastRequestMs?.let { now - it } ?: 0)
                .setTimeSinceLastSeek(lastSeekMs?.let { now - it } ?: 0)
                .setTimeSinceLastManualFormatSelectionMs(
                    lastManualFormatSelectionMs?.let { now - it } ?: 0,
                )
                .setTimeSinceLastActionMs(lastActionMs?.let { now - it } ?: 0)
                .setAudioTrackId(audioFormat?.stream?.audioTrackId.orEmpty())
                .setDrcEnabled(audioFormat?.stream?.isDrc ?: false || xtags?.isDrcAudio() ?: false)
                .setEnableVoiceBoost(xtags?.isVoiceBoosted() ?: false)
                .setClientViewportIsFlexible(false)
                .setBandwidthEstimate(bitrateEstimate)
                .setStickyResolution(max(videoFormat?.stream?.height ?: 0, MIN_VIEWPORT_HEIGHT))
                .setClientViewportHeight(max(videoFormat?.stream?.height ?: 0, MIN_VIEWPORT_HEIGHT))
                .setClientViewportWidth(max(videoFormat?.stream?.width ?: 0, MIN_VIEWPORT_WIDTH))
                .setLastManualSelectedResolution(
                    max(videoFormat?.stream?.height ?: 0, MIN_VIEWPORT_HEIGHT),
                )
                .setVisibility(1)
                .build()

        return VideoPlaybackAbrRequest.newBuilder()
            .setClientAbrState(clientState)
            .setPlayerTimeMs(playbackRequest.segmentStartTimeMs)
            .setVideoPlaybackUstreamerConfig(ustreamerConfig)
            .addAllPreferredAudioFormatIds(listOfNotNull(audioFormat?.formatId()))
            .addAllPreferredVideoFormatIds(listOfNotNull(videoFormat?.formatId()))
            .addAllSelectedFormatIds(processor.initializedFormats.values.map { it.id }.toList())
            .addAllBufferedRanges(
                processor.initializedFormats.values.flatMap { it.buildBufferedRanges() },
            )
            .setStreamerContext(
                StreamerContext.newBuilder()
                    .setPoToken(processor.poToken ?: ByteString.empty())
                    .setClientInfo(
                        StreamerContext.ClientInfo.newBuilder()
                            .setClientName(VISIONOS_CLIENT_NAME_ID)
                            .setClientVersion(VISIONOS_CLIENT_VERSION)
                            .setDeviceMake("Apple")
                            .setDeviceModel("RealityDevice14,1")
                            .setOsName("visionOS")
                            .setOsVersion("25.6.0.23O471")
                            .build(),
                    )
                    .addAllSabrContexts(
                        processor.activeSabrContexts.mapNotNull { processor.sabrContexts[it] },
                    )
                    .addAllUnsentSabrContexts(
                        processor.sabrContexts.keys.filter { it !in processor.activeSabrContexts },
                    )
                    .setPlaybackCookie(
                        processor.playbackCookie?.toByteString() ?: ByteString.empty(),
                    )
                    .build(),
            )
            .build()
    }

    /** Generates a new poToken using the configured provider. */
    fun generatePoToken(): ByteString? {
        val poTokenResult = poTokenProvider.getWebClientPoToken(videoId) ?: return null
        return poTokenResult.streamingDataPoToken?.let { ByteString.copyFrom(it.toByteArray()) }
    }

    companion object {
        private const val TAG = "SabrStream"
        private const val CONTENT_TYPE = "application/x-protobuf"
        private const val ENCODING = "identity"
        private const val ACCEPT = "application/vnd.yt-ump"
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_GONE = 410
        private const val HDR_MODE_BITMASK = 3
        private const val MAX_CONTROL_RETRIES = 3
        private const val MIN_VIEWPORT_HEIGHT = 360
        private const val MIN_VIEWPORT_WIDTH = 640
        private const val VISIONOS_CLIENT_NAME_ID = 101
        private const val VISIONOS_CLIENT_VERSION = "1.02"
    }
}
