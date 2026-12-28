package com.github.libretube.ui.views

import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PlayerTrackUtils
import com.github.libretube.helpers.captionLanguage
import com.github.libretube.helpers.value
import com.github.libretube.services.AbstractPlayerService

/** Higher than Media3's, so that the zoomed video doesn't cut the captions off. */
internal const val SubtitleBottomPaddingFraction = 0.158f

private const val FullscreenTextScale = 1.5f

/** How the captions of [view] look, and which are shown at first. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlayerCaptions(private val view: PlayerView) {
    /** Whether the default captions were chosen for what is played. */
    private var hasDefault = false

    /** As the user wants them to look. */
    fun applyStyle() {
        val captionStyle = PlayerHelper.getCaptionStyle(view.context)
        view.subtitleView?.apply {
            setApplyEmbeddedFontSizes(false)
            setFixedTextSize(Cue.TEXT_SIZE_TYPE_ABSOLUTE, AppSettings.CaptionsSize.value)
            if (AppSettings.RichCaptions.value) setViewType(SubtitleView.VIEW_TYPE_WEB)
            if (!AppSettings.SystemCaptionStyle.value) return
            setApplyEmbeddedStyles(captionStyle == CaptionStyleCompat.DEFAULT)
            setStyle(captionStyle)
        }
    }

    /** Larger in full screen, and above the bottom of a zoomed video. */
    fun onFullscreenChange(isFullscreen: Boolean) {
        val subtitles = view.subtitleView ?: return
        if (isFullscreen) {
            subtitles.setFixedTextSize(
                Cue.TEXT_SIZE_TYPE_ABSOLUTE,
                AppSettings.CaptionsSize.value * FullscreenTextScale,
            )
            if (view.resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                subtitles.setBottomPaddingFraction(SubtitleBottomPaddingFraction)
            }
        } else {
            subtitles.setFixedTextSize(Cue.TEXT_SIZE_TYPE_ABSOLUTE, AppSettings.CaptionsSize.value)
            subtitles.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
        }
    }

    /** @param trackId of the captions to show, or null for none */
    fun select(trackId: String?) {
        val player = view.player as? MediaController ?: return
        player.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            legacyBundleOf(PlayerCommand.SET_CAPTION_TRACK.name to trackId),
        )
    }

    /**
     * Chooses the captions in the default language once a video shows its first frame.
     *
     * @return whether that was done now
     */
    fun onEvents(player: Player, events: Player.Events): Boolean {
        var chose = false
        if (events.contains(Player.EVENT_RENDERED_FIRST_FRAME) && !hasDefault) {
            // only at the start of what is played
            hasDefault = true
            val captions = PlayerTrackUtils.getCaptionTracks(player)
            select(captions.firstOrNull { it.language == captionLanguage }?.id)
            chose = true
        }
        // another video started
        if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) hasDefault = false
        return chose
    }
}
