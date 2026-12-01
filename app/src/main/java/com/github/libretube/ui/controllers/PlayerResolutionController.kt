package com.github.libretube.ui.controllers

import androidx.media3.session.MediaController
import com.github.libretube.R
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.obj.VideoResolution
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.shared.ui.player.PlayerChoice
import com.github.libretube.ui.views.CustomExoPlayerView
import kotlin.math.ceil

/** Remembers and applies the video quality, separately for fullscreen if the user wants that. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerResolutionController(
    private val playerView: CustomExoPlayerView,
    private val isVideoShort: () -> Boolean,
) {
    private var selectedResolution: Int? = null

    // if null, it's been set to automatic
    private var fullscreenResolution: Int? = null

    // the resolution to use when the video is not played in fullscreen
    // if null, use same quality as fullscreen
    private var noFullscreenResolution: Int? = null

    fun setToDefault() {
        fullscreenResolution = PlayerHelper.getDefaultResolution(playerView.context, true)
        noFullscreenResolution = PlayerHelper.getDefaultResolution(playerView.context, false)
        update(playerView.isFullscreen())
    }

    fun update(isFullscreen: Boolean) {
        val resolution = noFullscreenResolution.takeIf { !isFullscreen } ?: fullscreenResolution
        setPlayerResolution(resolution ?: Int.MAX_VALUE)
    }

    private fun setPlayerResolution(resolution: Int, isSelectedByUser: Boolean = false) {
        val player = playerView.player as? MediaController ?: return

        val transformedResolution =
            if (!isSelectedByUser && isVideoShort()) {
                ceil(resolution * SHORTS_HEIGHT_FACTOR).toInt()
            } else {
                resolution
            }

        player.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            legacyBundleOf(
                PlayerCommand.SET_RESOLUTION.name to transformedResolution,
            ),
        )

        selectedResolution = resolution
    }

    fun summary(): String {
        val context = playerView.context
        val currentQuality = playerView.player?.videoSize?.height ?: 0
        val selected = selectedResolution
        val suffix =
            when {
                selected == null || selected == Int.MAX_VALUE ->
                    " - ${context.getString(R.string.auto)}"
                selected > currentQuality -> " - ${context.getString(R.string.resolution_limited)}"
                else -> ""
            }
        return "${currentQuality}p$suffix"
    }

    /** Get all available player resolutions */
    private fun getAvailableResolutions(): List<VideoResolution> {
        val player = playerView.player ?: return emptyList()
        val auto = playerView.context.getString(R.string.auto_quality)

        val resolutions =
            player.currentTracks.groups
                .asSequence()
                .flatMap { group ->
                    (0 until group.length).map {
                        group.getTrackFormat(it).height
                    }
                }
                .filter { it > 0 }
                .map { VideoResolution("${it}p", it) }
                .toSortedSet(compareByDescending { it.resolution })

        resolutions.add(VideoResolution(auto, Int.MAX_VALUE))
        return resolutions.toList()
    }

    fun choices(): List<PlayerChoice> {
        val resolutions = getAvailableResolutions()
        val selected =
            resolutions.firstOrNull { it.resolution == selectedResolution }
                ?: resolutions.firstOrNull { it.resolution == Int.MAX_VALUE }
        return resolutions.map { resolution ->
            PlayerChoice(resolution.name, resolution == selected) { select(resolution.resolution) }
        }
    }

    private fun select(resolution: Int) {
        setPlayerResolution(resolution, true)

        // save the selected resolution to update on fullscreen change
        if (noFullscreenResolution != null && playerView.isFullscreen()) {
            noFullscreenResolution = resolution
        } else {
            fullscreenResolution = resolution
        }
    }

    private companion object {
        const val SHORTS_HEIGHT_FACTOR = 16.0 / 9.0
    }
}
