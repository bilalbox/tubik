package com.github.libretube.player.manifest

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.player.parser.Xtags
import java.util.Base64
import misc.Common.FormatId

/** Track type for a [SabrAdaptationSet]. */
enum class SabrTrackType {
    VIDEO,
    AUDIO,
}

/** Audio track role flags mapped from YouTube stream metadata. */
enum class SabrAudioRole {
    NONE,
    MAIN,
    DUB,
    DESCRIPTIVE,
    SUPPLEMENTARY,
}

/** Platform-neutral format metadata for a [SabrRepresentation]. */
data class SabrFormat(
    val containerMimeType: String?,
    val codec: String?,
    val bitrate: Int,
    val frameRate: Float,
    val width: Int,
    val height: Int,
    val language: String?,
    val audioRole: SabrAudioRole,
    val isVideo: Boolean,
    val isAudio: Boolean,
)

/** Platform-neutral SABR stream representation. */
data class SabrRepresentation(
    val format: SabrFormat,
    val stream: PipedStream,
) {
    fun formatId(): FormatId =
        FormatId.newBuilder()
            .setItag(requireNotNull(stream.itag) { "Missing stream itag" })
            .setLastModified(requireNotNull(stream.lastModified) { "Missing stream lastModified" })
            .setXtags(stream.xtags.orEmpty())
            .build()

    constructor(stream: PipedStream) : this(buildFormat(stream), stream)

    private companion object {
        fun buildFormat(stream: PipedStream): SabrFormat {
            val mime = stream.mimeType.orEmpty()
            val isVideo = mime.startsWith("video/", ignoreCase = true)
            val isAudio = mime.startsWith("audio/", ignoreCase = true)
            val language =
                if (isVideo) {
                    null
                } else {
                    stream.audioTrackId?.take(2)
                        ?: Xtags(stream.xtags.orEmpty()).language()
                        ?: stream.audioTrackLocale
                }
            val role =
                if (isVideo) {
                    SabrAudioRole.NONE
                } else {
                    when (stream.audioTrackType?.lowercase()) {
                        "descriptive" -> SabrAudioRole.DESCRIPTIVE
                        "original" -> SabrAudioRole.MAIN
                        "dubbed",
                        "auto-dubbed",
                        "dubbed-auto" -> SabrAudioRole.DUB
                        "secondary" -> SabrAudioRole.SUPPLEMENTARY
                        else -> SabrAudioRole.NONE
                    }
                }
            return SabrFormat(
                containerMimeType = stream.mimeType,
                codec = stream.codec,
                bitrate = stream.bitrate ?: -1,
                frameRate = stream.fps?.toFloat() ?: -1f,
                width = stream.width ?: -1,
                height = stream.height ?: -1,
                language = language,
                audioRole = role,
                isVideo = isVideo,
                isAudio = isAudio,
            )
        }
    }
}

/** A set of interchangeable [SabrRepresentation]s of the same media component. */
data class SabrAdaptationSet(
    val type: SabrTrackType,
    val representations: List<SabrRepresentation>,
)

/** Platform-neutral SABR streaming manifest. */
class SabrStreamManifest(
    val videoId: String,
    val serverAbrStreamingUrl: String,
    val videoPlaybackUstreamerConfig: ByteArray,
    val durationMs: Long,
    val adaptationSets: List<SabrAdaptationSet> = emptyList(),
) {
    constructor(
        videoId: String,
        streams: Streams,
    ) : this(
        videoId = videoId,
        serverAbrStreamingUrl =
            requireNotNull(streams.serverAbrStreamingUrl) { "Missing serverAbrStreamingUrl" },
        videoPlaybackUstreamerConfig =
            Base64.getUrlDecoder()
                .decode(
                    requireNotNull(streams.videoPlaybackUstreamerConfig) {
                        "Missing videoPlaybackUstreamerConfig"
                    },
                ),
        durationMs = streams.duration * MILLIS_PER_SECOND,
        adaptationSets = buildAdaptationSets(streams),
    )

    private companion object {
        private const val MILLIS_PER_SECOND = 1000L

        fun buildAdaptationSets(streams: Streams): List<SabrAdaptationSet> {
            val videoSets =
                streams.videoStreams
                    .groupBy { it.mimeType }
                    .map { (_, group) ->
                        SabrAdaptationSet(
                            type = SabrTrackType.VIDEO,
                            representations = group.map { SabrRepresentation(it) },
                        )
                    }
            val audioSets =
                streams.audioStreams
                    .groupBy { it.mimeType + it.audioTrackId }
                    .map { (_, group) ->
                        SabrAdaptationSet(
                            type = SabrTrackType.AUDIO,
                            representations = group.map { SabrRepresentation(it) },
                        )
                    }
            return videoSets + audioSets
        }
    }
}
