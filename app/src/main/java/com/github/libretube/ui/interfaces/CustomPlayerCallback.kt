package com.github.libretube.ui.interfaces

import com.github.libretube.api.obj.Subtitle

interface CustomPlayerCallback {
    fun toggleFullscreen()

    fun getVideoId(): String

    fun getVideoTitle(): String

    fun getSubtitles(): List<Subtitle>

    fun isVideoShort(): Boolean

    fun isVideoLive(): Boolean
}
