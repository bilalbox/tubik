package com.github.libretube.shared.ui.downloads

import com.github.libretube.constants.WatchedRule
import com.github.libretube.db.dao.DownloadDao
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.online
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl

/** Downloads, of which only what the Allowlist lets the user see can be seen or deleted. */
class DownloadsSource(
    private val dao: () -> DownloadDao,
    private val userData: UserDataRepository,
    private val accessControl: AccessControl,
    private val controller: DownloadController,
) {
    val isAllowlistOn: Boolean
        get() = accessControl.policy.allowlistEnabled

    suspend fun downloads(): List<DownloadRow> = online {
        val visible = accessControl.snapshot().filterDownloads(dao().getAll())
        val positions = attempt {
            userData.getWatchPositions(visible.map { it.download.videoId })
        }
            .orEmpty()
        visible.map { DownloadRow(it, bytes(it), positions[it.download.videoId]) }
    }

    suspend fun updated(rows: List<DownloadRow>): List<DownloadRow> = online {
        rows.map { it.copy(bytes = bytes(it.entry)) }
    }

    private fun bytes(entry: DownloadWithItems) = controller.bytes(entry)

    suspend fun playlists(): List<DownloadPlaylistRow> = online {
        val snapshot = accessControl.snapshot()
        dao().getDownloadPlaylists().mapNotNull { playlist ->
            val visible =
                playlist.downloadVideos.filter { snapshot.isChannelAllowed(it.uploaderUrl) }
            val isHidden = snapshot.allowlistEnabled && visible.isEmpty()
            if (isHidden) null else playlistRow(playlist, visible)
        }
    }

    suspend fun delete(rows: List<DownloadRow>, onlyWatched: Boolean = false) = online {
        val visible = accessControl.snapshot().filterDownloads(rows.map { it.entry })
        val positions =
            if (onlyWatched) userData.getWatchPositions(visible.map { it.download.videoId })
            else emptyMap()
        visible
            .filter { entry ->
                val position = positions[entry.download.videoId]
                val length = entry.download.duration ?: 0
                !onlyWatched || (position != null && WatchedRule.isVideoWatched(position, length))
            }
            .forEach { controller.delete(it) }
    }

    /** Hidden videos stay downloaded and in the playlist, which then stays too. */
    suspend fun deletePlaylist(id: String, includeVideos: Boolean) = online {
        val snapshot = accessControl.snapshot()
        val playlist = dao().getDownloadPlaylistByIdIncludingItems(id)
        val visible = snapshot.filterDownloads(playlist.downloadVideos)
        val hidden = playlist.downloadVideos - visible.toSet()
        if (snapshot.allowlistEnabled && visible.isEmpty()) return@online
        if (includeVideos) visible.forEach { controller.delete(it) }
        if (hidden.isEmpty()) {
            dao().deletePlaylistIncludingVideoRefs(playlist.downloadPlaylist)
        } else {
            dao().deletePlaylistCrossRef(id)
            hidden.forEach {
                dao()
                    .insertPlaylistVideoConnection(
                        DownloadPlaylistVideosCrossRef(id, it.download.videoId),
                    )
            }
        }
    }
}
