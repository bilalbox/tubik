package com.github.libretube.repo

import com.github.libretube.db.obj.Series

/**
 * The followed Series the user can see and act on, or null. A Series the Allowlist hides is kept,
 * but there must be no way to notice or change it.
 */
suspend fun SeriesRepository.visible(seriesId: String): Series? =
    store.get(seriesId)?.takeIf { canFollow(it.uploaderUrl) }

/** Whether there is a Series that the Allowlist hides. */
suspend fun SeriesRepository.isHidden(seriesId: String): Boolean =
    store.get(seriesId) != null && visible(seriesId) == null

/** Whether the playlist is followed, or null if it can neither be followed nor unfollowed. */
suspend fun SeriesRepository.isFollowed(playlistId: String): Boolean? =
    when {
        visible(playlistId) != null -> true
        isHidden(playlistId) -> null
        canFollowPlaylist(playlistId) -> false
        else -> null
    }

suspend fun SeriesRepository.unfollow(seriesId: String) {
    if (visible(seriesId) != null) store.delete(seriesId)
}

/** Changes the Series as it is stored now: it may have been opened or checked in the meantime. */
suspend fun SeriesRepository.change(seriesId: String, change: (Series) -> Series) {
    val series = visible(seriesId) ?: return
    val changed = change(series)
    if (changed != series) store.update(changed)
}
