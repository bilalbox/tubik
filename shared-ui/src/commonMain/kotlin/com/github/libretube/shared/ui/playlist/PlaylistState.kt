package com.github.libretube.shared.ui.playlist

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.repo.sortedBySeriesOrder

/** The order of a playlist of the user; its position is the stored preference value. */
enum class PlaylistSort {
    LEAST_RECENT,
    MOST_RECENT,
    DURATION,
    DURATION_REVERSED,
    ALPHABETIC,
    ALPHABETIC_REVERSED;

    fun sort(rows: List<PlaylistRow>): List<PlaylistRow> =
        when (this) {
            LEAST_RECENT -> rows
            MOST_RECENT -> rows.reversed()
            DURATION -> rows.sortedBy { it.item.duration }
            DURATION_REVERSED -> rows.sortedBy { it.item.duration }.reversed()
            ALPHABETIC -> rows.sortedBy { it.item.title }
            ALPHABETIC_REVERSED -> rows.sortedBy { it.item.title }.reversed()
        }
}

/** @property key unlike the video's ID, never the same for two rows of a playlist */
data class PlaylistRow(
    val key: Int,
    val item: StreamItem,
    val positionMillis: Long? = null,
    val isDownloaded: Boolean = false,
) {
    val videoId: String
        get() = item.url.orEmpty().toID()
}

/** A video that was just removed and where it was, so that this can be undone. */
data class RemovedVideo(val row: PlaylistRow, val index: Int)

/**
 * @property playlist null until it was loaded
 * @property isOwnerAllowed false if the Allowlist hides whose playlist this is
 * @property rows in the order of the playlist
 * @property series the followed Series this playlist is, or null if it isn't followed
 * @property canFollow with the Allowlist on, only playlists of Allowed Channels can be followed
 */
data class PlaylistState(
    val type: PlaylistType,
    val playlist: Playlist? = null,
    val isOwnerAllowed: Boolean = false,
    val rows: List<PlaylistRow> = emptyList(),
    val series: Series? = null,
    val canFollow: Boolean = false,
    val sort: PlaylistSort = PlaylistSort.LEAST_RECENT,
    val query: String = "",
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val hasFailed: Boolean = false,
) {
    val isOwn: Boolean
        get() = type != PlaylistType.PUBLIC

    val sorted: List<PlaylistRow>
        get() =
            when {
                series != null -> rows.sortedBySeriesOrder(series.order) { it.item.uploaded }
                isOwn -> sort.sort(rows)
                else -> rows
            }

    val shown: List<PlaylistRow>
        get() = sorted.filter {
            query.isEmpty() ||
                it.item.title.orEmpty().contains(query, ignoreCase = true) ||
                it.item.uploaderName.orEmpty().contains(query, ignoreCase = true)
        }

    /** The user's own playlist shows its first visible video, whoever it was made with. */
    val thumbnailUrl: String?
        get() =
            when {
                isOwn -> rows.firstOrNull()?.item?.thumbnail
                isOwnerAllowed -> playlist?.thumbnailUrl
                else -> null
            }

    /** Loaded videos of a public playlist may be only a part of it. */
    val videoCount: Int
        get() = if (isOwn) rows.size else playlist?.videos ?: -1
}
