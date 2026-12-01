package com.github.libretube.ui.video

import com.github.libretube.shared.ui.miniplayer.PlayerFrameHost

/** What changes with the size of the player. */
internal class VideoFrameHost(private val layer: VideoPlayerLayer) : PlayerFrameHost {
    private val common
        get() = layer.models.common

    override fun onMoved(progress: Float) {
        if (progress != 0f) layer.screen?.sizes?.disableControls()
        if (progress > 0f && progress < 1f) common.setSheetExpand(false)
    }

    override fun onSettled(isMini: Boolean) {
        common.isMiniPlayerVisible.value = isMini
        layer.screen?.sizes?.onMini(isMini)
        if (isMini) {
            layer.activity.requestOrientationChange()
        } else {
            layer.window.followSensor()
            layer.activity.clearSearchViewFocus()
        }
    }

    override fun onClosed() = layer.close(stopsService = true)
}
