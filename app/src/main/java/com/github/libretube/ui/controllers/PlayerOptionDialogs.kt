package com.github.libretube.ui.controllers

import android.content.Context
import android.text.format.DateUtils
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.enums.menuoption.ResizeBottomSheetItem
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.round
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PlayerTrackUtils
import com.github.libretube.obj.bottomsheetitem.BottomSheetItem
import com.github.libretube.obj.bottomsheetitem.BottomSheetItemTitle
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.sheets.BaseBottomSheet
import com.github.libretube.ui.sheets.PlaybackOptionsSheet
import com.github.libretube.ui.sheets.SleepTimerSheet
import com.github.libretube.ui.sheets.StatsSheet
import com.github.libretube.ui.tools.SleepTimer
import com.github.libretube.ui.views.CustomExoPlayerView
import com.github.libretube.util.PlayingQueue
import java.util.Locale
import kotlin.math.ceil

/** The player's options menu and the dialogs it opens. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerOptionDialogs(
    private val playerView: CustomExoPlayerView,
    private val resolutions: PlayerResolutionController,
    private val onCaptionSelected: (String?) -> Unit,
    private val getVideoId: () -> String,
) {
    private val context: Context = playerView.context
    private val player
        get() = playerView.player

    private val fragmentManager
        get() = (context as BaseActivity).supportFragmentManager

    private val resizeModes: List<ResizeBottomSheetItem> = ResizeBottomSheetItem.entries

    fun showMenu() {
        BaseBottomSheet().setItems(menuItems(), null).show(fragmentManager, null)
    }

    private fun menuItems(): List<BottomSheetItem> {
        val resizeMode = resizeModes.first { it.aspectRatioKey == playerView.resizeMode }

        return listOf(
            item(
                R.string.repeat_mode,
                R.drawable.ic_repeat,
                { context.getString(repeatModeName()) },
                ::onRepeatModeClicked,
            ),
            item(
                R.string.player_resize_mode,
                resizeMode.drawable,
                { resizeMode.title.getText(context) },
                ::onResizeModeClicked,
            ),
            item(
                R.string.playback_speed,
                R.drawable.ic_speed,
                { "${player?.playbackParameters?.speed?.round(2)}x" },
                ::onPlaybackSpeedClicked,
            ),
            item(
                R.string.sleep_timer,
                R.drawable.ic_sleep,
                { sleepTimerStatus(context) },
                ::onSleepTimerClicked,
            ),
            item(
                R.string.quality,
                R.drawable.ic_hd,
                resolutions::summary,
                resolutions::onQualityClicked,
            ),
            item(
                R.string.audio_track,
                R.drawable.ic_audio,
                { currentAudioTrackTitle(context, player) },
                ::onAudioStreamClicked,
            ),
            item(
                R.string.captions,
                R.drawable.ic_caption,
                {
                    player?.let { PlayerTrackUtils.getCurrentPlayedCaptionFormat(it)?.language }
                        ?: context.getString(R.string.none)
                },
                ::onCaptionsClicked,
            ),
            BottomSheetItem(
                BottomSheetItemTitle.Text(context.getString(R.string.stats_for_nerds)),
                R.drawable.ic_info,
            ) {
                onStatsClicked()
            },
        )
    }

    private fun item(title: Int, drawable: Int?, current: () -> String, onClick: () -> Unit) =
        BottomSheetItem(
            BottomSheetItemTitle.Text(context.getString(title)),
            drawable,
            { BottomSheetItemTitle.Text(current()) },
        ) {
            onClick()
        }

    fun onPlaybackSpeedClicked() {
        (player as? MediaController)?.let {
            PlaybackOptionsSheet(it).show(fragmentManager)
        }
    }

    fun onResizeModeClicked() {
        // switching between original aspect ratio (black bars) and zoomed to fill device screen
        BaseBottomSheet()
            .setItems(resizeModes) { index ->
                playerView.resizeMode = resizeModes[index].aspectRatioKey
            }
            .show(fragmentManager)
    }

    fun onRepeatModeClicked() {
        val currentlySelectedOption =
            PlayerHelper.repeatModes.firstOrNull { it.playerModeKey == PlayingQueue.repeatMode }
        // repeat mode options dialog
        BaseBottomSheet()
            .setItems(
                PlayerHelper.repeatModes.map { option ->
                    BottomSheetItem(
                        title = option.title,
                        drawable = option.drawable,
                        isSelected = currentlySelectedOption == option,
                    )
                },
            ) { index ->
                PlayingQueue.repeatMode = PlayerHelper.repeatModes[index].playerModeKey
            }
            .show(fragmentManager)
    }

    fun onSleepTimerClicked() {
        SleepTimerSheet().show(fragmentManager)
    }

    fun onCaptionsClicked() {
        val player = player ?: return

        val captions =
            PlayerTrackUtils.getCaptionTracks(player)
                // put normal tracks before auto-generated tracks
                .sortedBy { it.roleFlags == PlayerTrackUtils.ROLE_FLAG_AUTO_GEN_SUBTITLE }
                .associateWith {
                    val displayName =
                        Locale.forLanguageTag(it.language.orEmpty())
                            .getDisplayLanguage(Locale.getDefault())

                    if (it.roleFlags == PlayerTrackUtils.ROLE_FLAG_AUTO_GEN_SUBTITLE) {
                        "$displayName (${context.getString(R.string.auto_generated)})"
                    } else {
                        displayName
                    }
                }

        val currentSubtitle = PlayerTrackUtils.getCurrentPlayedCaptionFormat(player)
        BaseBottomSheet()
            .setSimpleItems(
                listOf(context.getString(R.string.none)) + captions.values.toList(),
                preselectedItem =
                    captions.entries.firstOrNull { (track, _) -> track == currentSubtitle }?.value
                        ?: context.getString(R.string.none),
            ) { index ->
                val captionsFormat = captions.keys.toList().getOrNull(index - 1)

                playerView.updateCurrentSubtitle(captionsFormat?.id)
                onCaptionSelected(captionsFormat?.id)
            }
            .show(fragmentManager)
    }

    fun onAudioStreamClicked() {
        val player = player as? MediaController ?: return

        val audioTracks =
            PlayerTrackUtils.getAudioLanguagesAndRoleFlagsFromTrackGroups(
                player.currentTracks.groups,
                false,
            )
        val baseBottomSheet = BaseBottomSheet()

        if (audioTracks.isEmpty() || isDefaultTrackOnly(audioTracks)) {
            baseBottomSheet.setSimpleItems(
                listOf(context.getString(R.string.default_or_unknown_audio_track)),
                preselectedItem = context.getString(R.string.default_or_unknown_audio_track),
                listener = null,
            )
        } else {
            // audio tracks have only a single flag set
            // ordered by main, dubbed, audio descriptive
            val sortedAudioTracks = audioTracks.sortedBy { it.second }

            baseBottomSheet.setSimpleItems(
                sortedAudioTracks.map {
                    PlayerTrackUtils.getAudioTrackNameFromFormat(context, it)
                },
                preselectedItem = currentAudioTrackTitle(context, player),
            ) { index ->
                val (language, roleFlags) = sortedAudioTracks[index]
                player.sendCustomCommand(
                    AbstractPlayerService.runPlayerActionCommand,
                    legacyBundleOf(PlayerCommand.SET_AUDIO_ROLE_FLAGS.name to roleFlags),
                )
                player.sendCustomCommand(
                    AbstractPlayerService.runPlayerActionCommand,
                    legacyBundleOf(PlayerCommand.SET_AUDIO_LANGUAGE.name to language),
                )
            }
        }

        baseBottomSheet.show(fragmentManager)
    }

    fun onStatsClicked() {
        val player = player ?: return

        val videoStats = PlayerTrackUtils.getVideoStats(player.currentTracks, getVideoId())
        StatsSheet()
            .apply { arguments = legacyBundleOf(IntentData.videoStats to videoStats) }
            .show(fragmentManager)
    }
}

private fun repeatModeName(): Int =
    when (PlayingQueue.repeatMode) {
        Player.REPEAT_MODE_OFF -> R.string.repeat_mode_none
        Player.REPEAT_MODE_ONE -> R.string.repeat_mode_current
        Player.REPEAT_MODE_ALL -> R.string.repeat_mode_all
        else -> throw IllegalArgumentException("Unknown repeat mode ${PlayingQueue.repeatMode}")
    }

private fun sleepTimerStatus(context: Context): String {
    if (SleepTimer.timeLeftMillis <= 0) return context.getString(R.string.disabled)

    val minutesLeft =
        ceil(SleepTimer.timeLeftMillis.toDouble() / DateUtils.MINUTE_IN_MILLIS).toInt()
    return context.resources.getQuantityString(R.plurals.minutes_left, minutesLeft, minutesLeft)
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

private fun currentAudioTrackTitle(context: Context, player: Player?): String {
    val selectedTracks =
        player
            ?.let {
                PlayerTrackUtils.getAudioLanguagesAndRoleFlagsFromTrackGroups(
                    it.currentTracks.groups,
                    true,
                )
            }
            .orEmpty()

    return when {
        selectedTracks.isEmpty() -> context.getString(R.string.unknown_or_no_audio)
        isDefaultTrackOnly(selectedTracks) ->
            context.getString(R.string.default_or_unknown_audio_track)
        // At most one audio track should be selected regardless of audio format or quality
        else -> PlayerTrackUtils.getAudioTrackNameFromFormat(context, selectedTracks[0])
    }
}
