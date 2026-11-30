package com.github.libretube.shared.ui.channel

import com.github.libretube.shared.ui.search.RowHost

/** Where a channel leads to. */
interface ChannelHost : RowHost {
    fun showChannelOptions(details: ChannelDetails)

    fun showImage(url: String)

    fun copy(text: String)

    fun onMusicRemovalChanged(removesMusic: Boolean)
}
