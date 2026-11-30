package com.github.libretube.helpers

import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.view.accessibility.CaptioningManager
import androidx.annotation.OptIn
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.CaptionStyleCompat
import com.github.libretube.R
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.Subtitle
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.enums.PlayerEvent
import com.github.libretube.enums.menuoption.RepeatModeBottomSheetItem
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.seekBy
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.repo.UserDataRepository
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(androidx.media3.common.util.UnstableApi::class)
object PlayerHelper {

    /**
     * Playback speed while the fast forward action is active (triggered by a long press on the
     * player)
     *
     * Should be kept in sync with `fast_forward_view.xml`
     */
    const val FAST_FORWARD_SPEED_FACTOR = 2f

    /** Maximum playback speed supported by ExoPlayer */
    const val MAXIMUM_PLAYBACK_SPEED = 8f

    /** The maximum amount of time to wait until the video starts playing: 10 minutes */
    const val MAX_BUFFER_DELAY = 10 * 60 * 1000L

    val repeatModes: List<RepeatModeBottomSheetItem> = RepeatModeBottomSheetItem.entries

    /** Create a base64 encoded DASH stream manifest */
    fun createDashSource(streams: Streams, context: Context): Uri {
        val manifest =
            DashHelper.createManifest(
                streams,
                DisplayHelper.supportsHdr(context),
            )

        // encode to base64
        val encoded = Base64.encodeToString(manifest.toByteArray(), Base64.DEFAULT)
        return "data:application/dash+xml;charset=utf-8;base64,$encoded".toUri()
    }

    /** Get the system's default captions style */
    @OptIn(androidx.media3.common.util.UnstableApi::class)
    fun getCaptionStyle(context: Context): CaptionStyleCompat {
        val captioningManager = context.getSystemService<CaptioningManager>()!!
        return if (!captioningManager.isEnabled) {
            // system captions are disabled, using android default captions style
            CaptionStyleCompat.DEFAULT
        } else {
            // system captions are enabled
            CaptionStyleCompat.createFromCaptionStyle(captioningManager.userStyle)
        }
    }

    fun getFullscreenOrientation(isVerticalVideo: Boolean): Int {
        val fullscreenOrientationPref =
            PreferenceHelper.getString(
                PreferenceKeys.FULLSCREEN_ORIENTATION,
                "ratio",
            )

        return when (fullscreenOrientationPref) {
            "ratio" -> {
                // probably a youtube shorts video
                if (isVerticalVideo) {
                    ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                } // a video with normal aspect ratio
                else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }

            "auto" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    val autoFullscreenEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.AUTO_FULLSCREEN,
                false,
            )

    val autoFullscreenShortsEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.AUTO_FULLSCREEN_SHORTS,
                false,
            )

    val relatedStreamsEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.RELATED_STREAMS,
                true,
            )

    val pausePlayerOnScreenOffEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.PAUSE_ON_SCREEN_OFF,
                false,
            )

    private val watchPositionsPref: String
        get() =
            PreferenceHelper.getString(
                PreferenceKeys.WATCH_POSITIONS,
                "always",
            )

    val watchPositionsVideo: Boolean
        get() = watchPositionsPref in listOf("always", "videos")

    val watchPositionsAudio: Boolean
        get() = watchPositionsPref in listOf("always", "audio")

    val watchPositionsAny: Boolean
        get() = watchPositionsVideo || watchPositionsAudio

    val watchHistoryEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.WATCH_HISTORY_TOGGLE,
                true,
            )

    val useSystemCaptionStyle: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.SYSTEM_CAPTION_STYLE,
                true,
            )

    val useRichCaptionRendering: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.RICH_CAPTION_RENDERING,
                false,
            )

    internal val bufferingGoal: Int
        get() = runCatching {
            PreferenceHelper.getString(
                    PreferenceKeys.BUFFERING_GOAL,
                    "50",
                )
                .toInt() * 1000
        }
            .getOrDefault(PlayerFactory.MAX_BUFFER_DURATION_MS)

    val defaultSubtitleCode: String?
        get() {
            val code =
                PreferenceHelper.getString(
                    PreferenceKeys.DEFAULT_SUBTITLE,
                    "",
                )

            if (code == "") return null

            if (code.contains("-")) {
                return code.split("-")[0]
            }
            return code
        }

    var autoPlayEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.AUTOPLAY,
                true,
            )
        set(value) {
            PreferenceHelper.putBoolean(PreferenceKeys.AUTOPLAY, value)
        }

    val autoPlayCountdown: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.AUTOPLAY_COUNTDOWN,
                false,
            )

    val seekIncrement: Long
        get() =
            PreferenceHelper.getString(
                    PreferenceKeys.SEEK_INCREMENT,
                    "10.0",
                )
                .toFloat()
                .roundToInt()
                .toLong() * 1000

    internal fun readPersistedPlaybackSpeed(): Float =
        PreferenceHelper.getString(PreferenceKeys.PLAYBACK_SPEED, "1")
            .replace("F", "")
            .toFloatOrNull() ?: 1.0f

    internal fun writePersistedPlaybackSpeed(speed: Float) {
        PreferenceHelper.putString(PreferenceKeys.PLAYBACK_SPEED, speed.toString())
    }

    val swipeGestureEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.PLAYER_SWIPE_CONTROLS,
                true,
            )

    val fullscreenGesturesEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.FULLSCREEN_GESTURES,
                false,
            )

    val pinchGestureEnabled: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.PLAYER_PINCH_CONTROL,
                true,
            )

    val captionsTextSize: Float
        get() =
            PreferenceHelper.getString(
                    PreferenceKeys.CAPTIONS_SIZE,
                    "18",
                )
                .toFloat()

    val doubleTapToSeek: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.DOUBLE_TAP_TO_SEEK,
                true,
            )

    val longPressFastForward: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.LONG_PRESS_FAST_FORWARD,
                false,
            )

    internal val alternativePiPControls: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.ALTERNATIVE_PIP_CONTROLS,
                false,
            )

    internal val skipSilence: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.SKIP_SILENCE,
                false,
            )

    val playAutomatically: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.PLAY_AUTOMATICALLY,
                true,
            )

    val localRYD: Boolean
        get() =
            PreferenceHelper.getBoolean(
                PreferenceKeys.LOCAL_RYD,
                true,
            )

    private var fallbackRepeatMode: Int = Player.REPEAT_MODE_OFF

    var repeatMode: Int
        get() = runCatching {
            PreferenceHelper.getInt(PreferenceKeys.REPEAT_MODE, Player.REPEAT_MODE_OFF)
        }
            .getOrDefault(fallbackRepeatMode)
        set(value) {
            fallbackRepeatMode = value
            runCatching {
                PreferenceHelper.putInt(PreferenceKeys.REPEAT_MODE, value)
            }
        }

    fun getDefaultResolution(context: Context, isFullscreen: Boolean): Int? {
        var prefKey =
            if (NetworkHelper.isNetworkMetered(context)) {
                PreferenceKeys.DEFAULT_RESOLUTION_MOBILE
            } else {
                PreferenceKeys.DEFAULT_RESOLUTION
            }
        if (!isFullscreen) prefKey += "_no_fullscreen"

        return PreferenceHelper.getString(prefKey, "").replace("p", "").toIntOrNull()
    }

    // Kept for the player services.
    fun createPlayer(
        context: Context,
        trackSelector: DefaultTrackSelector,
        playbackSession: PlaybackSession = PlaybackSession.instance,
        sessionTokenProvider: () -> Long,
    ): ExoPlayer =
        PlayerFactory.createPlayer(context, trackSelector, playbackSession, sessionTokenProvider)

    fun getCachingDataSourceFactory(
        context: Context,
        transportContext: StreamTransportContext,
    ): DataSource.Factory = PlayerFactory.getCachingDataSourceFactory(context, transportContext)

    fun getCaptionTracks(player: Player) = PlayerTrackUtils.getCaptionTracks(player)

    fun getSubtitleRoleFlags(subtitle: Subtitle?) = PlayerTrackUtils.getSubtitleRoleFlags(subtitle)

    fun getPlayPauseActionIcon(player: Player) =
        when {
            player.isPlaying -> R.drawable.ic_pause
            player.playbackState == Player.STATE_ENDED -> R.drawable.ic_restart
            else -> R.drawable.ic_play
        }

    fun saveWatchPosition(player: Player, videoId: String) {
        if (player.duration == C.TIME_UNSET || player.currentPosition in listOf(0L, C.TIME_UNSET)) {
            return
        }

        val watchHistoryEntry =
            WatchHistoryEntryMetadata(
                videoId = videoId,
                finished =
                    DatabaseHelper.isVideoWatched(
                        player.currentPosition,
                        player.duration.div(1000),
                    ),
                addedDate = Clock.System.now().toEpochMilliseconds(),
                positionMillis = player.currentPosition,
            )
        CoroutineScope(Dispatchers.IO).launch {
            try {
                UserDataRepository.instance.updateWatchHistoryEntry(watchHistoryEntry)
            } catch (e: Exception) {
                Log.e(TAG(), e.toString())
            }
        }
    }

    /** Handle basic [PlayerEvent]'s that can be handled by the player itself without context */
    fun handlePlayerAction(player: Player, playerEvent: PlayerEvent): Boolean {
        return when (playerEvent) {
            PlayerEvent.PlayPause -> {
                player.togglePlayPauseState()
                true
            }

            PlayerEvent.Forward -> {
                player.seekBy(seekIncrement)
                true
            }

            PlayerEvent.Rewind -> {
                player.seekBy(-seekIncrement)
                true
            }

            else -> false
        }
    }
}
