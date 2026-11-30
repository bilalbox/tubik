package com.github.libretube.shared.ui.library

import com.github.libretube.api.obj.Playlists
import com.github.libretube.db.obj.Series

/** Where the Library leads to. */
interface LibraryHost {
    val showsWatchHistory: Boolean

    /** False when Downloads has its own tab. */
    val showsDownloads: Boolean

    fun openWatchHistory()

    fun openDownloads()

    fun openPlaylist(playlist: Playlists)

    fun openSeries(series: Series)

    fun showPlaylistOptions(playlist: Playlists)

    fun showSeriesOptions(series: Series)

    fun createPlaylist()
}
