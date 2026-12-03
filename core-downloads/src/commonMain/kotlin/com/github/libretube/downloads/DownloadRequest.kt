package com.github.libretube.downloads

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.toDownloadItem
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType

/**
 * Portable download selection (Android's `DownloadData` without Parcelable). Used by desktop
 * enqueue and kept field-compatible with the Android service intent payload.
 */
data class DownloadRequest(
    val videoId: String,
    val videoFormat: String? = null,
    val videoQuality: String? = null,
    val audioFormat: String? = null,
    val audioQuality: String? = null,
    val audioLanguage: String? = null,
    val subtitleCode: String? = null,
)

/** Build [DownloadItem]s for the streams that match [request], same rules as Android. */
@Suppress("CyclomaticComplexMethod") // Matches legacy stream selection across video/audio/sub.
fun Streams.toDownloadItems(request: DownloadRequest): List<DownloadItem> {
    val id = request.videoId
    val items = mutableListOf<DownloadItem>()

    if (!request.videoQuality.isNullOrEmpty() && !request.videoFormat.isNullOrEmpty()) {
        val stream =
            videoStreams.find {
                it.quality == request.videoQuality && it.format == request.videoFormat
            }
                ?: videoStreams.find { it.quality == request.videoQuality }
                ?: videoStreams.firstOrNull()
        stream?.toDownloadItem(FileType.VIDEO, id)?.let(items::add)
    }

    if (!request.audioQuality.isNullOrEmpty() && !request.audioFormat.isNullOrEmpty()) {
        val locale = request.audioLanguage
        val stream =
            audioStreams.find {
                it.quality == request.audioQuality &&
                    it.format == request.audioFormat &&
                    (locale.isNullOrEmpty() || it.audioTrackLocale == locale)
            }
                ?: audioStreams.find {
                    it.quality == request.audioQuality && it.format == request.audioFormat
                }
                ?: audioStreams.find { it.format == request.audioFormat }
                ?: audioStreams.firstOrNull()
        stream?.toDownloadItem(FileType.AUDIO, id)?.let(items::add)
    }

    if (!request.subtitleCode.isNullOrEmpty()) {
        subtitles.find { it.code == request.subtitleCode }?.toDownloadItem(id)?.let(items::add)
    }

    return items
}

/**
 * Picks video/audio streams from [streams] using the same default-quality prefs as Android's
 * download dialog (`DEFAULT_VIDEO_DOWNLOAD_QUALITY` / `DEFAULT_AUDIO_DOWNLOAD_QUALITY`).
 */
object DownloadQualityDefaults {
    const val DEFAULT_VIDEO_QUALITY = "1080"
    const val DEFAULT_AUDIO_QUALITY = "best"

    fun requestFor(
        videoId: String,
        streams: Streams,
        videoQualityPref: String = DEFAULT_VIDEO_QUALITY,
        audioQualityPref: String = DEFAULT_AUDIO_QUALITY,
    ): DownloadRequest {
        val videos = eligibleVideos(streams)
        val audios = eligibleAudios(streams)
        val video = pickVideo(videos, videoQualityPref)
        val audio = pickAudio(audios, audioQualityPref)
        return DownloadRequest(
            videoId = videoId,
            videoFormat = video?.format,
            videoQuality = video?.quality,
            audioFormat = audio?.format,
            audioQuality = audio?.quality,
            audioLanguage = audio?.audioTrackLocale,
            subtitleCode = null,
        )
    }

    fun eligibleVideos(streams: Streams): List<PipedStream> =
        streams.videoStreams
            .filter { !it.url.isNullOrEmpty() && !it.format.orEmpty().contains("HLS") }
            .sortedByDescending { it.quality.leadingDigits() ?: Int.MIN_VALUE }

    fun eligibleAudios(streams: Streams): List<PipedStream> =
        streams.audioStreams
            .filter { !it.url.isNullOrEmpty() }
            .sortedByDescending { it.quality.leadingDigits() ?: Int.MIN_VALUE }

    private fun pickVideo(videos: List<PipedStream>, pref: String): PipedStream? {
        if (videos.isEmpty() || pref == "none") return null
        val maxQuality = pref.toIntOrNull() ?: Int.MAX_VALUE
        return videos.firstOrNull { (it.quality.leadingDigits() ?: Int.MAX_VALUE) <= maxQuality }
            ?: videos.lastOrNull()
    }

    private fun pickAudio(audios: List<PipedStream>, pref: String): PipedStream? =
        when {
            audios.isEmpty() || pref == "none" -> null
            pref == "lowest" -> audios.minByOrNull { it.quality.leadingDigits() ?: Int.MAX_VALUE }
            else -> audios.firstOrNull()
        }
}

internal fun String?.leadingDigits(): Int? = orEmpty().takeWhile { it.isDigit() }.toIntOrNull()
