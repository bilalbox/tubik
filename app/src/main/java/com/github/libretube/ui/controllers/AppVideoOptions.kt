package com.github.libretube.ui.controllers

import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import com.github.libretube.R
import com.github.libretube.api.obj.Subtitle
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.PlayerTrackUtils
import com.github.libretube.helpers.TranscriptSharer
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.shared.ui.player.PlayerChoice
import com.github.libretube.shared.ui.player.ResizeMode
import com.github.libretube.shared.ui.player.TranscriptTrack
import com.github.libretube.shared.ui.player.VideoOptions
import com.github.libretube.shared.ui.player.VideoStats
import com.github.libretube.transcript.TranscriptLoader
import com.github.libretube.ui.views.CustomExoPlayerView
import java.io.File
import java.util.Locale

/** What can be chosen for the video in [playerView]. */
@Suppress("LongParameterList") // Player view + callbacks for video metadata and captions.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AppVideoOptions(
    private val playerView: CustomExoPlayerView,
    private val resolutions: PlayerResolutionController,
    private val onCaptionSelected: (String?) -> Unit,
    private val getVideoId: () -> String,
    private val getVideoTitle: () -> String,
    private val getSubtitles: () -> List<Subtitle>,
    private val transcriptLoader: TranscriptLoader = TranscriptLoader(),
) : VideoOptions {
    private val context: Context = playerView.context
    private val player
        get() = playerView.player

    override var resizeMode: ResizeMode
        get() =
            when (playerView.resizeMode) {
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> ResizeMode.ZOOM
                AspectRatioFrameLayout.RESIZE_MODE_FILL -> ResizeMode.FILL
                else -> ResizeMode.FIT
            }
        set(value) {
            playerView.resizeMode =
                when (value) {
                    ResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    ResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    ResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
        }

    override val videoTitle: String
        get() = getVideoTitle()

    override val qualitySummary
        get() = resolutions.summary()

    override val qualities
        get() = resolutions.choices()

    override val audioTracks: List<PlayerChoice>
        get() {
            val player = player as? MediaController ?: return emptyList()
            val groups = player.currentTracks.groups
            val tracks =
                PlayerTrackUtils.getAudioLanguagesAndRoleFlagsFromTrackGroups(groups, false)
            val selected =
                PlayerTrackUtils.getAudioLanguagesAndRoleFlagsFromTrackGroups(groups, true)

            if (tracks.isEmpty()) return listOf(onlyChoice(R.string.unknown_or_no_audio))
            if (isDefaultTrackOnly(tracks)) {
                return listOf(onlyChoice(R.string.default_or_unknown_audio_track))
            }
            // audio tracks have only a single flag set
            // ordered by main, dubbed, audio descriptive
            return tracks
                .sortedBy { it.second }
                .map { track ->
                    PlayerChoice(
                        PlayerTrackUtils.getAudioTrackNameFromFormat(context, track),
                        track == selected.firstOrNull(),
                    ) {
                        selectAudio(player, track)
                    }
                }
        }

    override val captions: List<PlayerChoice>
        get() {
            val player = player ?: return emptyList()
            val current = PlayerTrackUtils.getCurrentPlayedCaptionFormat(player)
            return PlayerTrackUtils.getCaptionTracks(player)
                // put normal tracks before auto-generated tracks
                .sortedBy { it.roleFlags == PlayerTrackUtils.ROLE_FLAG_AUTO_GEN_SUBTITLE }
                .map { track ->
                    val language =
                        Locale.forLanguageTag(track.language.orEmpty())
                            .getDisplayLanguage(Locale.getDefault())
                    val label =
                        if (track.roleFlags == PlayerTrackUtils.ROLE_FLAG_AUTO_GEN_SUBTITLE) {
                            "$language (${context.getString(R.string.auto_generated)})"
                        } else {
                            language
                        }
                    PlayerChoice(label, track == current) { showCaptions(track.id) }
                }
        }

    override val transcriptTracks: List<TranscriptTrack>
        get() {
            val ordered = orderedExportableSubtitles()
            val current = player?.let { PlayerTrackUtils.getCurrentPlayedCaptionFormat(it) }
            val currentLang = current?.language?.takeIf { it.isNotBlank() }
            val currentIsAuto = current?.roleFlags == PlayerTrackUtils.ROLE_FLAG_AUTO_GEN_SUBTITLE
            var matchedActive = false
            return ordered.mapIndexed { index, subtitle ->
                val isMatch =
                    currentLang != null &&
                        subtitle.code.equals(currentLang, ignoreCase = true) &&
                        ((subtitle.autoGenerated == true) == currentIsAuto ||
                            current.roleFlags == 0)
                val isActive = isMatch && !matchedActive
                if (isActive) matchedActive = true
                TranscriptTrack(
                    id = trackId(index, subtitle),
                    label = formatSubtitleLabel(subtitle),
                    isActive = isActive,
                )
            }
        }

    override val stats: VideoStats
        get() =
            player?.let { PlayerTrackUtils.getVideoStats(it.currentTracks, getVideoId()) }
                ?: VideoStats()

    override fun hideCaptions() = showCaptions(null)

    override fun copy(text: String) = ClipboardHelper.save(context, "text", text, notify = true)

    override suspend fun loadTranscript(trackId: String, includeTimestamps: Boolean): String {
        val subtitle =
            orderedExportableSubtitles()
                .withIndex()
                .firstOrNull { (index, sub) -> trackId(index, sub) == trackId }
                ?.value ?: throw IllegalArgumentException("Subtitle track not found")
        return transcriptLoader.loadTranscript(subtitle, includeTimestamps)
    }

    override fun shareTranscript(title: String, text: String) =
        TranscriptSharer.share(context, title, text)

    private fun orderedExportableSubtitles(): List<Subtitle> =
        getSubtitles()
            .filter { sub -> isUsableSubtitleSource(sub.url) }
            .sortedBy { it.autoGenerated == true }

    private fun formatSubtitleLabel(subtitle: Subtitle): String {
        val code = subtitle.code.orEmpty()
        val display =
            Locale.forLanguageTag(code)
                .getDisplayLanguage(Locale.getDefault())
                .ifBlank { subtitle.name.orEmpty().ifBlank { code } }
                .ifBlank { context.getString(R.string.captions) }
        return if (subtitle.autoGenerated == true) {
            "$display (${context.getString(R.string.auto_generated)})"
        } else {
            display
        }
    }

    private fun trackId(index: Int, subtitle: Subtitle): String =
        "$index:${subtitle.code.orEmpty()}:${subtitle.autoGenerated == true}"

    private fun showCaptions(id: String?) {
        playerView.updateCurrentSubtitle(id)
        onCaptionSelected(id)
    }

    private fun onlyChoice(label: Int) = PlayerChoice(context.getString(label), true) {}
}

private fun isUsableSubtitleSource(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val isRemote =
        url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)
    return if (isRemote) true else File(url).isFile
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun selectAudio(player: MediaController, track: Pair<String?, Int>) {
    val (language, roleFlags) = track
    player.sendCustomCommand(
        AbstractPlayerService.runPlayerActionCommand,
        legacyBundleOf(PlayerCommand.SET_AUDIO_ROLE_FLAGS.name to roleFlags),
    )
    player.sendCustomCommand(
        AbstractPlayerService.runPlayerActionCommand,
        legacyBundleOf(PlayerCommand.SET_AUDIO_LANGUAGE.name to language),
    )
}

/**
 * Regardless of audio format or quality, if there is only one audio stream which has no language
 * and no role flags, it should mean that there is only a single audio track which has no language
 * or track type set in the video played. Consider it as the default audio track (or unknown).
 */
private fun isDefaultTrackOnly(audioTracks: List<Pair<String?, Int>>): Boolean {
    val (language, roleFlags) = audioTracks.singleOrNull() ?: return false
    return language == null && !PlayerTrackUtils.haveAudioTrackRoleFlagSet(roleFlags)
}
