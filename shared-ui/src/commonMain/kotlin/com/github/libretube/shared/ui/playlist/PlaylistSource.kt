package com.github.libretube.shared.ui.playlist

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.toSeries
import com.github.libretube.constants.WatchedRule
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.change
import com.github.libretube.repo.isHidden
import com.github.libretube.repo.unfollow
import com.github.libretube.repo.visible
import com.github.libretube.shared.ui.browse.online
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl

/** A playlist, of which only what the Allowlist lets the user see gets through. */
class PlaylistSource(
    val id: String,
    val type: PlaylistType,
    private val media: () -> MediaServiceRepository,
    private val userData: UserDataRepository,
    private val accessControl: AccessControl,
    private val areDownloaded: suspend (List<String>) -> List<Boolean>,
) {
    val isAllowlistOn: Boolean
        get() = accessControl.policy.allowlistEnabled

    suspend fun playlist(): Playlist = online {
        if (type == PlaylistType.PUBLIC) media().getPlaylist(id) else userData.getPlaylist(id)
    }

    suspend fun page(next: String): Playlist = online { media().getPlaylistNextPage(id, next) }

    suspend fun allowed(items: List<StreamItem>): List<StreamItem> =
        accessControl.snapshot().filterStreamItems(items)

    suspend fun positions(items: List<StreamItem>): Map<String, Long> =
        userData.getWatchPositions(items.map { it.url.orEmpty().toID() })

    suspend fun downloaded(items: List<StreamItem>): Set<String> {
        val ids = items.map { it.url.orEmpty().toID() }.distinct()
        return ids.zip(areDownloaded(ids)).filter { it.second }.mapTo(mutableSetOf()) { it.first }
    }

    suspend fun watched(items: List<StreamItem>): Set<String> {
        val positions = attempt { positions(items) }.orEmpty()
        return items
            .filter { item ->
                val position = positions[item.url.orEmpty().toID()]
                position != null && WatchedRule.isVideoWatched(position, item.duration ?: 0)
            }
            .mapTo(mutableSetOf()) { it.url.orEmpty().toID() }
    }

    /** By the video's ID only: an index would be wrong while the Allowlist hides videos. */
    suspend fun remove(item: StreamItem) {
        check(userData.removeFromPlaylist(id, item.url.orEmpty().toID(), NO_INDEX))
    }

    suspend fun add(item: StreamItem) {
        check(userData.addToPlaylist(id, item))
    }

    private companion object {
        const val NO_INDEX = -1
    }
}

/** A public playlist as the Series it may be followed as. */
class PlaylistFollowing(
    private val id: String,
    private val type: PlaylistType,
    private val seriesRepository: SeriesRepository,
) {
    /**
     * Whether the name, pictures and description may be shown: a public playlist's are content of
     * its owner.
     */
    suspend fun isOwnerAllowed(playlist: Playlist): Boolean =
        type != PlaylistType.PUBLIC || seriesRepository.canFollow(playlist.uploaderUrl)

    suspend fun series(): Series? =
        if (type == PlaylistType.PUBLIC) seriesRepository.visible(id) else null

    /** Following does nothing if the Allowlist doesn't allow the owner. */
    suspend fun setFollowed(playlist: Playlist, followed: Boolean) = online {
        if (followed) seriesRepository.follow(playlist.toSeries(id))
        else seriesRepository.unfollow(id)
    }

    suspend fun isHidden(): Boolean = seriesRepository.isHidden(id)

    suspend fun change(change: (Series) -> Series) = seriesRepository.change(id, change)

    suspend fun markOpened() = seriesRepository.markOpened(id)
}
