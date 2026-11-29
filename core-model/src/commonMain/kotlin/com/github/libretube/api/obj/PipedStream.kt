package com.github.libretube.api.obj

import kotlinx.serialization.Serializable

@Serializable
data class PipedStream(
    var url: String? = null,
    val format: String? = null,
    val quality: String? = null,
    val mimeType: String? = null,
    val codec: String? = null,
    val videoOnly: Boolean? = null,
    val bitrate: Int? = null,
    val initStart: Int? = null,
    val initEnd: Int? = null,
    val indexStart: Int? = null,
    val indexEnd: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val durationMs: Long? = null,
    val audioTrackName: String? = null,
    val audioTrackId: String? = null,
    val contentLength: Long = -1,
    val audioTrackType: String? = null,
    val audioTrackLocale: String? = null,
    val itag: Int? = null,
    val lastModified: Long? = null,
    val isDrc: Boolean? = null,
    val xtags: String? = null,
) {
    fun buildDownloadFileName(videoId: String): String {
        val extension =
            when {
                mimeType?.contains("webm", ignoreCase = true) == true -> "webm"
                mimeType?.contains("mp4", ignoreCase = true) == true ||
                    format?.contains("mp4", ignoreCase = true) == true -> "mp4"
                mimeType?.contains("m4a", ignoreCase = true) == true ||
                    format?.contains("m4a", ignoreCase = true) == true -> "m4a"
                mimeType?.contains("opus", ignoreCase = true) == true -> "opus"
                !mimeType.isNullOrBlank() ->
                    mimeType.substringAfter("/").substringBefore(";").trim()
                !format.isNullOrBlank() -> format.lowercase()
                else -> "bin"
            }
        val safeQuality = quality?.replace(Regex("[^a-zA-Z0-9._-]"), "_") ?: "unknown"
        val safeFormat = format?.replace(Regex("[^a-zA-Z0-9._-]"), "_") ?: "unknown"
        return "${videoId}_${safeQuality}_${safeFormat}.${extension}"
    }
}
