package com.github.libretube.shared.ui.dialogs

import com.github.libretube.constants.YouTubeUrls
import com.github.libretube.enums.ShareObjectType

/** What is shared: a video, a playlist or a channel. */
data class ShareTarget(val type: ShareObjectType, val id: String)

/** @param seconds where a video starts, or null if it starts at its beginning */
fun ShareTarget.link(seconds: String?): String =
    when (type) {
        ShareObjectType.VIDEO ->
            "${YouTubeUrls.YOUTUBE_SHORT_URL}/$id" + seconds?.let { "?t=$it" }.orEmpty()
        ShareObjectType.PLAYLIST -> "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/playlist?list=$id"
        ShareObjectType.CHANNEL -> "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/channel/$id"
    }
