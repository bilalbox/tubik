package com.github.libretube.shared.ui.channel

import com.github.libretube.shared.ui.search.RowHost

/** Where a channel leads to. */
interface ChannelHost : RowHost {
    fun showChannelOptions(details: ChannelDetails)

    fun showImage(url: String)

    fun copy(text: String)

    /** Links never open by themselves; they may lead to what the Allowlist hides. */
    fun openLink(url: String)

    fun onMusicRemovalChanged(removesMusic: Boolean)
}
