package com.github.libretube.helpers

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.w3c.dom.Element

// Based off of https://github.com/TeamPiped/Piped/blob/master/src/utils/DashUtils.js

object DashHelper {

    private val builderFactory: DocumentBuilderFactory = DocumentBuilderFactory.newInstance()
    private val transformerFactory: TransformerFactory = TransformerFactory.newInstance()

    private data class AdapSetInfo(
        val mimeType: String,
        val formats: MutableList<PipedStream> = mutableListOf(),
        val audioTrackId: String? = null,
        val audioTrackType: String? = null,
        val audioLocale: String? = null,
    )

    fun createManifest(streams: Streams, supportsHdr: Boolean): String {
        val builder = builderFactory.newDocumentBuilder()

        val doc = builder.newDocument()
        val mpd = doc.createElement("MPD")
        mpd.setAttribute("xmlns", "urn:mpeg:dash:schema:mpd:2011")
        mpd.setAttribute("profiles", "urn:mpeg:dash:profile:full:2011")
        mpd.setAttribute("minBufferTime", "PT1.5S")
        mpd.setAttribute("type", "static")
        val durationSec =
            streams.duration.takeIf { it > 0 }
                ?: (streams.videoStreams + streams.audioStreams)
                    .mapNotNull { it.durationMs }
                    .maxOrNull()
                    ?.div(MILLIS_PER_SECOND)
                    ?.takeIf { it > 0 }
        if (durationSec != null) {
            mpd.setAttribute("mediaPresentationDuration", "PT${durationSec}S")
        }

        val period = doc.createElement("Period")

        val adapSetInfos = ArrayList<AdapSetInfo>()

        for (stream in streams.videoStreams) {
            // HDR is only supported by some new devices
            if (!supportsHdr && stream.quality.orEmpty().uppercase().contains("HDR")) {
                continue
            }

            // ignore dual format, OTF, and streams that cannot be represented in DASH
            if (stream.videoOnly != true || !stream.hasDashSegment()) continue
            val mimeType = stream.mimeType ?: continue

            val adapSetInfo = adapSetInfos.find {
                it.mimeType == mimeType && it.audioTrackId == null
            }
            if (adapSetInfo != null) {
                adapSetInfo.formats.add(stream)
                continue
            }
            adapSetInfos.add(
                AdapSetInfo(
                    mimeType,
                    mutableListOf(stream),
                ),
            )
        }

        for (stream in streams.audioStreams) {
            if (stream.videoOnly == true || !stream.hasDashSegment()) continue
            val mimeType = stream.mimeType ?: continue

            val adapSetInfo = adapSetInfos.find {
                it.mimeType == mimeType && it.audioTrackId == stream.audioTrackId
            }
            if (adapSetInfo != null) {
                adapSetInfo.formats.add(stream)
                continue
            }

            adapSetInfos.add(
                AdapSetInfo(
                    mimeType,
                    mutableListOf(stream),
                    stream.audioTrackId,
                    stream.audioTrackType,
                    stream.audioTrackLocale,
                ),
            )
        }

        for (adapSet in adapSetInfos) {
            val adapSetElement = doc.createElement("AdaptationSet")
            adapSetElement.setAttribute("mimeType", adapSet.mimeType)
            adapSetElement.setAttribute("startWithSAP", "1")
            adapSetElement.setAttribute("subsegmentAlignment", "true")

            if (adapSet.audioTrackId != null) {
                adapSetElement.setAttribute("lang", adapSet.audioTrackId.split('.')[0])
            } else if (adapSet.audioLocale != null) {
                adapSetElement.setAttribute("lang", adapSet.audioLocale)
            }

            // Only add the Role element if there is a track type set
            // This allows distinction between formats marked as original on YouTube and
            // formats without track type info set
            if (adapSet.audioTrackType != null) {
                val roleElement = doc.createElement("Role")
                roleElement.setAttribute("schemeIdUri", "urn:mpeg:dash:role:2011")
                roleElement.setAttribute(
                    "value",
                    getRoleValueFromAudioTrackType(adapSet.audioTrackType),
                )
                adapSetElement.appendChild(roleElement)
            }

            val isVideo = adapSet.mimeType.contains("video")

            if (isVideo) {
                adapSetElement.setAttribute("scanType", "progressive")
            }

            for (stream in adapSet.formats) {
                val rep = let {
                    if (isVideo) {
                        createVideoRepresentation(doc, stream)
                    } else {
                        createAudioRepresentation(doc, stream)
                    }
                }
                adapSetElement.appendChild(rep)
            }

            period.appendChild(adapSetElement)
        }

        mpd.appendChild(period)

        doc.appendChild(mpd)

        val domSource = DOMSource(doc)
        val writer = StringWriter()

        val transformer = transformerFactory.newTransformer()
        transformer.transform(domSource, StreamResult(writer))

        return writer.toString()
    }

    private fun createAudioRepresentation(
        doc: Document,
        stream: PipedStream,
    ): Element {
        val representation = doc.createElement("Representation")
        representation.setAttribute("bandwidth", (stream.bitrate ?: 0).coerceAtLeast(0).toString())
        representation.setAttribute("codecs", stream.codec.orEmpty())
        representation.setAttribute("mimeType", stream.mimeType.orEmpty())

        val audioChannelConfiguration = doc.createElement("AudioChannelConfiguration")
        audioChannelConfiguration.setAttribute(
            "schemeIdUri",
            "urn:mpeg:dash:23003:3:audio_channel_configuration:2011",
        )
        audioChannelConfiguration.setAttribute("value", "2")

        val baseUrl = doc.createElement("BaseURL")
        baseUrl.appendChild(doc.createTextNode(stream.url.orEmpty()))

        representation.appendChild(audioChannelConfiguration)
        representation.appendChild(baseUrl)
        representation.appendChild(createSegmentBaseElement(doc, stream))

        return representation
    }

    private fun createSegmentBaseElement(document: Document, stream: PipedStream): Element {
        val segmentBase = document.createElement("SegmentBase")
        segmentBase.setAttribute("indexRange", "${stream.indexStart}-${stream.indexEnd}")

        val initialization = document.createElement("Initialization")
        initialization.setAttribute("range", "${stream.initStart}-${stream.initEnd}")
        segmentBase.appendChild(initialization)

        return segmentBase
    }

    private fun PipedStream.hasDashSegment(): Boolean {
        return !url.isNullOrBlank() &&
            !mimeType.isNullOrBlank() &&
            !codec.isNullOrBlank() &&
            initStart != null &&
            initEnd != null &&
            indexStart != null &&
            (indexEnd ?: 0) > 0
    }

    private fun getRoleValueFromAudioTrackType(audioTrackType: String): String {
        return when (audioTrackType.lowercase()) {
            "descriptive" -> "description"
            "dubbed" -> "dub"
            "original" -> "main"
            else -> "alternate"
        }
    }

    private fun createVideoRepresentation(
        doc: Document,
        stream: PipedStream,
    ): Element {
        val representation = doc.createElement("Representation")
        representation.setAttribute("codecs", stream.codec.orEmpty())
        representation.setAttribute("bandwidth", (stream.bitrate ?: 0).coerceAtLeast(0).toString())
        stream.width?.takeIf { it > 0 }?.let { representation.setAttribute("width", it.toString()) }
        stream.height
            ?.takeIf { it > 0 }
            ?.let { representation.setAttribute("height", it.toString()) }
        representation.setAttribute("maxPlayoutRate", "1")
        stream.fps
            ?.takeIf { it > 0 }
            ?.let { representation.setAttribute("frameRate", it.toString()) }

        val baseUrl = doc.createElement("BaseURL")
        baseUrl.appendChild(doc.createTextNode(stream.url.orEmpty()))

        val segmentBase = doc.createElement("SegmentBase")
        segmentBase.setAttribute("indexRange", "${stream.indexStart}-${stream.indexEnd}")

        val initialization = doc.createElement("Initialization")
        initialization.setAttribute("range", "${stream.initStart}-${stream.initEnd}")
        segmentBase.appendChild(initialization)

        representation.appendChild(baseUrl)
        representation.appendChild(segmentBase)

        return representation
    }

    private const val MILLIS_PER_SECOND = 1000L
}
