package com.github.libretube.util

import android.net.Uri
import com.github.libretube.util.TextUtils.toTimeInSeconds

/** Where a link in a description or comment leads to. */
sealed interface VideoLink {
    data class Seek(val seconds: Long) : VideoLink

    /** The current video without a time. */
    data object Nowhere : VideoLink

    /** Played here, where the Allowlist applies, and not by another app. */
    data class Play(val videoId: String) : VideoLink

    data class Outside(val uri: Uri) : VideoLink

    companion object {
        fun of(uri: Uri, currentVideoId: String): VideoLink {
            val videoId = TextUtils.getVideoIdFromUri(uri)
            return when {
                videoId.isNullOrEmpty() -> Outside(uri)
                videoId != currentVideoId -> Play(videoId)
                else -> uri.getQueryParameter("t")?.toTimeInSeconds()?.let(::Seek) ?: Nowhere
            }
        }
    }
}
