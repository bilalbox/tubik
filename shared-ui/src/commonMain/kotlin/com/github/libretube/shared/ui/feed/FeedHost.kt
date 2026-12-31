package com.github.libretube.shared.ui.feed

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.repo.FeedProgress

/** A label SponsorBlock users gave a whole video. */
enum class VideoLabelKind {
    SPONSOR,
    SELF_PROMOTION,
    EXCLUSIVE_ACCESS,
}

/** Where Subscriptions and Episodes lead to. */
interface FeedHost {
    fun open(item: StreamItem)

    /** Plays [item] in the audio player. */
    fun listen(item: StreamItem)

    fun openChannel(item: StreamItem)

    fun showOptions(item: StreamItem)

    fun editGroups()

    /** Plays all videos of [group], one after the other. */
    fun playGroup(group: Int)

    fun refresh()

    /** Views, upload date and channel, e.g. "Channel · 1.2K views · 3 days ago". */
    fun details(item: StreamItem): String

    suspend fun label(videoId: String): VideoLabelKind?
}

/** How far loading the feed is. */
data class FeedLoading(
    val isLoading: Boolean = false,
    val hasFailed: Boolean = false,
    val isRefreshing: Boolean = false,
    val progress: FeedProgress? = null,
)
