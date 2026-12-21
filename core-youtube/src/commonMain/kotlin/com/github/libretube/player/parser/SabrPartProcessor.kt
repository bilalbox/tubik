package com.github.libretube.player.parser

import com.github.libretube.youtube.YouTubeLogger
import com.github.libretube.youtube.YouTubeRuntime
import com.google.protobuf.ByteString
import video_streaming.FormatInitializationMetadataOuterClass.FormatInitializationMetadata
import video_streaming.MediaHeaderOuterClass.MediaHeader
import video_streaming.NextRequestPolicyOuterClass.NextRequestPolicy
import video_streaming.PlaybackCookieOuterClass.PlaybackCookie
import video_streaming.SabrContextSendingPolicyOuterClass.SabrContextSendingPolicy
import video_streaming.SabrContextUpdateOuterClass.SabrContextUpdate
import video_streaming.SabrContextUpdateOuterClass.SabrContextUpdate.SabrContextWritePolicy
import video_streaming.SabrErrorOuterClass.SabrError
import video_streaming.SabrRedirectOuterClass.SabrRedirect
import video_streaming.StreamProtectionStatusOuterClass.StreamProtectionStatus
import video_streaming.StreamerContextOuterClass.StreamerContext.SabrContext
import video_streaming.UmpPartId.UMPPartId

/** Stateful UMP part processor used by [SabrClient] on a single-threaded dispatcher. */
// Stateful UMP part processor handling all 11 UMP part types.
@Suppress("TooManyFunctions")
internal class SabrPartProcessor(
    private val videoId: String,
    var url: String,
    var poToken: ByteString?,
    private val logger: YouTubeLogger,
    private val refreshPoToken: () -> ByteString?,
) {
    val initializedFormats = mutableMapOf<Int, InitializedFormat>()
    private val partialSegments = mutableMapOf<Int, Segment>()
    var playbackCookie: PlaybackCookie? = null
    var backoffTime: Int? = null
    val sabrContexts = mutableMapOf<Int, SabrContext>()
    val activeSabrContexts = mutableSetOf<Int>()
    var fatalError: SabrError? = null

    fun processPart(part: UmpParser.Part) {
        val mask = YouTubeRuntime.transportParameters.umpPartMask()
        val effectiveType = UMPPartId.forNumber(part.type.number xor mask) ?: UMPPartId.UNKNOWN
        when (effectiveType) {
            UMPPartId.MEDIA_HEADER -> handleMediaHeader(part)
            UMPPartId.MEDIA -> handleMedia(part)
            UMPPartId.MEDIA_END -> handleMediaEnd(part)
            UMPPartId.NEXT_REQUEST_POLICY -> handleNextRequestPolicy(part)
            UMPPartId.FORMAT_INITIALIZATION_METADATA -> handleFormatInit(part)
            UMPPartId.SABR_REDIRECT -> handleRedirect(part)
            UMPPartId.SABR_CONTEXT_UPDATE -> handleContextUpdate(part)
            UMPPartId.SABR_CONTEXT_SENDING_POLICY -> handleContextSendingPolicy(part)
            UMPPartId.RELOAD_PLAYER_RESPONSE ->
                throw SabrStreamException(
                    message = "Server requested player reload",
                    isReloadRequired = true,
                )
            UMPPartId.STREAM_PROTECTION_STATUS -> handleStreamProtection(part)
            UMPPartId.SABR_ERROR -> handleSabrError(part)
            else -> {
                val _ = runCatching {
                    logger.w(TAG, "processPart: Unhandled UMP part ${part.type}")
                }
            }
        }
    }

    private fun handleMediaHeader(part: UmpParser.Part) {
        val header =
            MediaHeader.parser().parseFrom(part.slice.array, part.slice.offset, part.slice.length)
        val headerVideoId = header.videoId
        val headerId = header.headerId
        val sequenceNumber = header.sequenceNumber
        val duration =
            if (header.hasDurationMs()) {
                header.durationMs
            } else {
                ((header.timeRange.durationTicks.toDouble() /
                        header.timeRange.timescale.toDouble()) * MILLIS_PER_SECOND)
                    .toLong()
            }

        if (headerVideoId != videoId) {
            val _ = runCatching {
                logger.e(TAG, "processPart: Received unexpected media header for $headerVideoId")
            }
            error("Header mismatch")
        }

        val format =
            initializedFormats[header.resolvedItag()]
                ?: run {
                    val _ = runCatching {
                        logger.w(
                            TAG,
                            "processPart: Ignoring MEDIA_HEADER for uninitialized itag=${header.resolvedItag()}",
                        )
                    }
                    return
                }

        if (format.downloadedSegments.containsKey(sequenceNumber)) {
            val _ = runCatching {
                logger.w(
                    TAG,
                    "processPart: Segment $sequenceNumber is already downloaded. Ignoring.",
                )
            }
            return
        }

        val _ = runCatching { logger.v(TAG, "processPart: Enqueuing partial segment $headerId") }
        partialSegments[headerId] =
            Segment(
                header = header,
                sequenceNumber = sequenceNumber,
                data = mutableListOf(),
                duration = duration,
            )
    }

    private fun handleMedia(part: UmpParser.Part) {
        val parser = UmpParser(part.slice)
        val headerId = parser.readVarint()?.toInt() ?: return
        val segment = partialSegments[headerId] ?: return
        segment.data.add(parser.remainingSlice())
    }

    @Suppress("ReturnCount") // Early returns guard malformed/missing UMP partial segments
    private fun handleMediaEnd(part: UmpParser.Part) {
        val parser = UmpParser(part.slice)
        val headerId = parser.readVarint()?.toInt() ?: return
        val segment = partialSegments.remove(headerId) ?: return
        val _ = runCatching { logger.v(TAG, "processPart: Dequeuing partial segment $headerId") }

        val segmentLength = segment.length()
        if (segmentLength != segment.header.contentLength.toInt()) {
            val _ = runCatching {
                logger.w(
                    TAG,
                    "processPart: Content length mismatch for segment $headerId: " +
                        "expected ${segment.header.contentLength}, got $segmentLength",
                )
            }
            error("Content length mismatch")
        }

        val format = initializedFormats[segment.header.resolvedItag()] ?: return
        format.downloadedSegments[segment.sequenceNumber] = segment

        if (segment.header.isInitSeg) {
            format.initSegment = segment
        }
    }

    private fun handleNextRequestPolicy(part: UmpParser.Part) {
        val policy =
            NextRequestPolicy.parser()
                .parseFrom(part.slice.array, part.slice.offset, part.slice.length)
        backoffTime = policy.backoffTimeMs
        playbackCookie = policy.playbackCookie
    }

    private fun handleFormatInit(part: UmpParser.Part) {
        val metadata =
            FormatInitializationMetadata.parser()
                .parseFrom(part.slice.array, part.slice.offset, part.slice.length)
        val formatId = metadata.formatId
        val itag = formatId.itag

        if (initializedFormats.containsKey(itag)) {
            val _ = runCatching {
                logger.w(TAG, "processPart: Skipping already initialized format `$itag`")
            }
            return
        }

        initializedFormats[itag] =
            InitializedFormat(
                id = formatId,
                endSegmentNumber = metadata.endSegmentNumber,
                duration = metadata.endTimeMs,
            )
    }

    private fun handleRedirect(part: UmpParser.Part) {
        val redirect =
            SabrRedirect.parser().parseFrom(part.slice.array, part.slice.offset, part.slice.length)
        url = redirect.url
    }

    private fun handleContextUpdate(part: UmpParser.Part) {
        val contextUpdate =
            SabrContextUpdate.parser()
                .parseFrom(part.slice.array, part.slice.offset, part.slice.length)

        if (
            contextUpdate.writePolicy == SabrContextWritePolicy.KEEP_EXISTING &&
                sabrContexts.containsKey(contextUpdate.type)
        ) {
            return
        }

        if (contextUpdate.sendByDefault) {
            activeSabrContexts.add(contextUpdate.type)
        }

        sabrContexts[contextUpdate.type] =
            SabrContext.newBuilder()
                .setType(contextUpdate.type)
                .setValue(contextUpdate.value)
                .build()
    }

    private fun handleContextSendingPolicy(part: UmpParser.Part) {
        val policy =
            SabrContextSendingPolicy.parser()
                .parseFrom(part.slice.array, part.slice.offset, part.slice.length)

        policy.startPolicyList.forEach { startPolicy ->
            if (!activeSabrContexts.contains(startPolicy)) {
                val _ = runCatching {
                    logger.v(
                        TAG,
                        "processPart: Server requested to enable SABR Context Update ($startPolicy)",
                    )
                }
                activeSabrContexts.add(startPolicy)
            }
        }

        policy.stopPolicyList.forEach { stopPolicy ->
            if (activeSabrContexts.contains(stopPolicy)) {
                val _ = runCatching {
                    logger.v(
                        TAG,
                        "processPart: Server requested to disable SABR Context Update ($stopPolicy)",
                    )
                }
                activeSabrContexts.remove(stopPolicy)
            }
        }

        policy.discardPolicyList.forEach { discardPolicy ->
            val removedActive = activeSabrContexts.remove(discardPolicy)
            val removedStored = sabrContexts.remove(discardPolicy) != null
            if (removedActive || removedStored) {
                val _ = runCatching {
                    logger.v(
                        TAG,
                        "processPart: Server requested to discard SABR Context Update ($discardPolicy)",
                    )
                }
            }
        }
    }

    private fun handleStreamProtection(part: UmpParser.Part) {
        val status =
            StreamProtectionStatus.parser()
                .parseFrom(part.slice.array, part.slice.offset, part.slice.length)
        when (status.status) {
            STATUS_OK -> {
                val _ = runCatching { logger.i(TAG, "processPart: [StreamProtectionStatus] OK") }
            }
            STATUS_ATTESTATION_PENDING -> {
                val _ = runCatching {
                    logger.i(TAG, "processPart: [StreamProtectionStatus] Attestation pending.")
                }
                poToken = refreshPoToken()
            }
            STATUS_ATTESTATION_REQUIRED ->
                throw SabrStreamException(
                    message = "Attestation required",
                    isReloadRequired = true,
                )
            else -> {
                val _ = runCatching {
                    logger.e(TAG, "processPart: Unknown StreamProtectionStatus (${status.status})")
                }
            }
        }
    }

    private fun handleSabrError(part: UmpParser.Part) {
        val error =
            SabrError.parser().parseFrom(part.slice.array, part.slice.offset, part.slice.length)
        val _ = runCatching {
            logger.e(TAG, "processPart: Received SABR error: ${error.type} (${error.code})")
        }
        fatalError = error
        throw SabrStreamException(
            message = "SABR error: ${error.type}",
            httpStatusCode = error.code.takeIf { it > 0 },
            isReloadRequired = true,
        )
    }

    private fun MediaHeader.resolvedItag(): Int = if (hasFormatId()) formatId.itag else itag

    private companion object {
        private const val TAG = "SabrStream"
        private const val MILLIS_PER_SECOND = 1000
        private const val STATUS_OK = 1
        private const val STATUS_ATTESTATION_PENDING = 2
        private const val STATUS_ATTESTATION_REQUIRED = 3
    }
}
