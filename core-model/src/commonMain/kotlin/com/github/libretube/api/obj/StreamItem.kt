package com.github.libretube.api.obj

import com.github.libretube.constants.WatchedRule
import com.github.libretube.extensions.toID
import kotlin.time.Clock
import kotlinx.serialization.Serializable

@Serializable
data class StreamItem(
    val url: String? = null,
    val type: String? = null,
    var title: String? = null,
    var thumbnail: String? = null,
    val uploaderName: String? = null,
    val uploaderUrl: String? = null,
    val uploaderAvatar: String? = null,
    val uploadedDate: String? = null,
    val duration: Long? = null,
    val views: Long? = null,
    val uploaderVerified: Boolean? = null,
    val uploaded: Long = 0,
    val shortDescription: String? = null,
    val isShort: Boolean = false,
    /** The followed Series this video was found in, if any (not sent by any API). */
    val seriesId: String? = null,
    val seriesName: String? = null,
) {
    val isLive
        get() = !isShort && ((duration == null) || (duration <= 0L))

    val isUpcoming
        get() = uploaded > Clock.System.now().toEpochMilliseconds()

    fun toWatchHistoryEntry(positionMillis: Long?) =
        WatchHistoryEntry(
            metadata =
                WatchHistoryEntryMetadata(
                    videoId = requireNotNull(url) { "StreamItem.url is required" }.toID(),
                    addedDate = Clock.System.now().toEpochMilliseconds(),
                    finished =
                        positionMillis?.let { WatchedRule.isVideoWatched(it, duration) } ?: false,
                    positionMillis = positionMillis,
                ),
            video = this,
        )

    companion object {
        const val TYPE_STREAM = "stream"
        const val TYPE_CHANNEL = "channel"
        const val TYPE_PLAYLIST = "playlist"
    }
}
