package com.github.libretube.util

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.NetworkHelper
import com.github.libretube.helpers.value

/**
 * [DefaultTrackSelector] that automatically chooses the audio quality based on the current
 * preference of the user
 */
@androidx.annotation.OptIn(UnstableApi::class)
class DefaultTrackSelectorWithAudioQualitySupport(context: Context) :
    DefaultTrackSelector(context) {
    override fun selectAudioTrack(
        mappedTrackInfo: MappedTrackInfo,
        rendererFormatSupports: Array<out Array<out IntArray>>,
        rendererMixedMimeTypeAdaptationSupports: IntArray,
        params: Parameters,
    ): android.util.Pair<ExoTrackSelection.Definition, Int>? {
        val quality =
            if (NetworkHelper.isNetworkMetered(context!!)) AppSettings.AudioQualityMobile
            else AppSettings.AudioQuality

        val tracks =
            super.selectAudioTrack(
                mappedTrackInfo,
                rendererFormatSupports,
                rendererMixedMimeTypeAdaptationSupports,
                params,
            ) ?: return null

        val trackGroup = tracks.first.group
        val trackFormats = (0 until trackGroup.length).map { trackGroup.getFormat(it) }
        val selectionIndex =
            when (quality.value) {
                "worst" -> {
                    trackFormats.indexOf(
                        trackFormats.minBy { it.bitrate },
                    )
                }
                "best" -> {
                    trackFormats.indexOf(
                        trackFormats.maxBy { it.bitrate },
                    )
                }
                else -> {
                    return tracks
                }
            }
        return android.util.Pair(
            ExoTrackSelection.Definition(
                tracks.first.group,
                intArrayOf(selectionIndex),
                tracks.first.type,
            ),
            tracks.second,
        )
    }
}
