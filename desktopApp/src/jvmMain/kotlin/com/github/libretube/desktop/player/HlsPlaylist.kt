package com.github.libretube.desktop.player

import java.net.URI
import okio.ByteString.Companion.decodeBase64

/** What [HlsPlaylist.choose] picked. [audioUrl] is [videoUrl] if they come together. */
internal data class HlsChoice(val videoUrl: String, val audioUrl: String, val height: Int)

/**
 * The qualities and audio tracks of an HLS playlist. FFmpeg would open them all and take any
 * language, and YouTube marks no default, so the choice is made before.
 */
internal class HlsPlaylist
private constructor(
    private val videos: List<Video>,
    private val audios: List<Audio>,
) {
    private data class Video(
        val url: String,
        val height: Int,
        val frameRate: Double,
        val bandwidth: Long,
        val isH264: Boolean,
        val isHdr: Boolean,
        val audioGroup: String?,
    )

    private data class Audio(
        val url: String,
        val group: String,
        val trackId: String?,
        val isOriginal: Boolean,
    )

    /**
     * The tallest picture up to [maxHeight], and the audio track [audioTrackId] of the quality that
     * belongs to it. Without that track it is the original one.
     *
     * @return null if this isn't a list of qualities
     */
    fun choose(maxHeight: Int, audioTrackId: String?, lowestAudio: Boolean): HlsChoice? {
        val shown = videos.filterNot { it.isHdr }.ifEmpty { videos }
        val video =
            shown.filter { it.height <= maxHeight }.maxWithOrNull(BestLast)
                ?: shown.minByOrNull { it.height }
                ?: return null
        val group = if (lowestAudio) videos.minBy { it.bandwidth }.audioGroup else video.audioGroup
        val tracks = audios.filter { it.group == group }
        val audio =
            tracks.firstOrNull { it.trackId == audioTrackId }
                ?: tracks.firstOrNull { it.isOriginal }
                ?: tracks.firstOrNull()
        return HlsChoice(video.url, audio?.url ?: video.url, video.height)
    }

    companion object {
        /** H.264 is easier to decode, and HLS has it up to 1080p. */
        private val BestLast =
            compareBy<Video>({ it.height }, { it.frameRate }, { it.isH264 }, { it.bandwidth })

        private const val VIDEO_TAG = "#EXT-X-STREAM-INF:"
        private const val AUDIO_TAG = "#EXT-X-MEDIA:"
        private val Attribute = Regex("""([A-Z0-9-]+)=(?:"([^"]*)"|([^,]*))""")

        /** @param url where [text] is from, as its links may be relative */
        fun parse(text: String, url: String): HlsPlaylist {
            val base = URI(url)
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val videos =
                lines.zipWithNext().mapNotNull { (tag, link) ->
                    if (!tag.startsWith(VIDEO_TAG) || link.startsWith("#")) null
                    else video(attributes(tag.removePrefix(VIDEO_TAG)), base.resolve(link))
                }
            val audios =
                lines
                    .filter { it.startsWith(AUDIO_TAG) }
                    .map { attributes(it.removePrefix(AUDIO_TAG)) }
                    .filter { it["TYPE"] == "AUDIO" }
                    .mapNotNull { tag -> audio(tag, base) }
            return HlsPlaylist(videos, audios)
        }

        private fun attributes(tag: String): Map<String, String> =
            Attribute.findAll(tag).associate { match ->
                val (name, quoted, plain) = match.destructured
                name to quoted.ifEmpty { plain }
            }

        private fun video(tag: Map<String, String>, url: URI): Video? {
            val height = tag["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: return null
            return Video(
                url = url.toString(),
                height = height,
                frameRate = tag["FRAME-RATE"]?.toDoubleOrNull() ?: 0.0,
                bandwidth = tag["BANDWIDTH"]?.toLongOrNull() ?: 0L,
                isH264 = tag["CODECS"].orEmpty().contains("avc1"),
                isHdr = tag["VIDEO-RANGE"].let { it != null && it != "SDR" },
                audioGroup = tag["AUDIO"],
            )
        }

        /** Without a link, the sound is part of the picture's stream. */
        private fun audio(tag: Map<String, String>, base: URI): Audio? {
            val url = tag["URI"] ?: return null
            // Tells dubs apart, as a protocol buffer.
            val kind = tag["YT-EXT-XTAGS"]?.decodeBase64()?.utf8().orEmpty()
            return Audio(
                url = base.resolve(url).toString(),
                group = tag["GROUP-ID"].orEmpty(),
                trackId = tag["YT-EXT-AUDIO-CONTENT-ID"],
                isOriginal = "original" in kind,
            )
        }
    }
}
