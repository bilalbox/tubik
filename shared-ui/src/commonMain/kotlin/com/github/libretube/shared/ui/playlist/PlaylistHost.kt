package com.github.libretube.shared.ui.playlist

import com.github.libretube.api.obj.StreamItem

/** Where a playlist leads to. */
interface PlaylistHost {
    /** Plays from [row], or everything. */
    fun play(row: PlaylistRow?)

    fun shuffle()

    fun openChannel(url: String)

    fun showOptions(row: PlaylistRow)

    fun showPlaylistOptions()

    fun copy(text: String)

    /** Links never open by themselves; they may lead to what the Allowlist hides. */
    fun openLink(url: String)

    /** Views and upload date, e.g. "1.2K views · 3 days ago". */
    fun details(item: StreamItem): String

    /** [html] without its markup. */
    fun plainText(html: String): String
}
