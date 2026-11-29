package com.github.libretube.obj

import com.github.libretube.constants.YouTubeUrls
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FreetubeSubscription(
    val name: String,
    @SerialName("id") val channelId: String,
    val url: String = "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/channel/$channelId",
)
