package com.github.libretube.ui.video

import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.Streams
import com.github.libretube.constants.IntentData
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.player.PlaybackSession
import com.github.libretube.util.PlayingQueue

/** What the player does, as far as the video player has to do something about it. */
internal interface VideoEvents {
    val isInPictureInPicture: Boolean

    fun onPlayingChanged()

    fun onPositionChanged()

    fun onPlayActionChanged()

    fun onEnded(startsCountdown: Boolean)

    /** Stopped from the notification. */
    fun onStoppedInPictureInPicture()

    fun onStreams(streams: Streams)

    fun onVideoChanged(videoId: String)

    fun onSegments(segments: List<Segment>)

    /** Another video is loaded. */
    fun onNoVideo()
}

/** Listens to [player] for as long as the video player is open in an activity. */
internal class VideoFollower(
    private val player: Player,
    private val session: VideoSession,
    private val events: VideoEvents,
    private val isCountdownOn: () -> Boolean,
) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val bufferingTimeout = Runnable { player.pause() }

    fun start() = player.addListener(this)

    fun stop() {
        player.removeListener(this)
        handler.removeCallbacks(bufferingTimeout)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        events.onPlayingChanged()
        events.onPositionChanged()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) = events.onPositionChanged()

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
        events.onPositionChanged()

    override fun onEvents(player: Player, events: Player.Events) {
        if (
            events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
            )
        ) {
            this.events.onPlayActionChanged()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val isBuffering = playbackState == Player.STATE_BUFFERING
        // set the playback speed to one if having reached the end of a livestream
        val isAtEnd = player.duration - player.currentPosition < LIVE_EDGE_MILLIS
        if (isBuffering && session.streams?.isLive == true && isAtEnd) {
            PlaybackSession.instance.overrideTrackSpeed(1f)
        }
        if (playbackState == Player.STATE_ENDED) {
            // if the current tracks are empty, the player is transitioning at the moment
            val isTransitioning = player.currentTracks.isEmpty
            val playsNext = PlayingQueue.hasNext() || PlayerHelper.autoPlayEnabled
            events.onEnded(playsNext && isCountdownOn() && !isTransitioning)
        }
        // listen for the stop button in the notification
        if (playbackState == PlaybackState.STATE_STOPPED && events.isInPictureInPicture) {
            events.onStoppedInPictureInPicture()
        }
        handler.removeCallbacks(bufferingTimeout)
        if (isBuffering) handler.postDelayed(bufferingTimeout, PlayerHelper.MAX_BUFFER_DELAY)
    }

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
        mediaMetadata.streams()?.let(events::onStreams)
    }

    override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
        mediaMetadata.extras?.getString(IntentData.videoId)?.let(events::onVideoChanged)
        // JSON-encode as work-around for https://github.com/androidx/media/issues/564
        val segments: List<Segment>? =
            mediaMetadata.extras?.getString(IntentData.segments)?.let {
                JsonHelper.json.decodeFromString(it)
            }
        events.onSegments(segments.orEmpty())
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (mediaItem == null) events.onNoVideo()
    }

    private companion object {
        const val LIVE_EDGE_MILLIS = 700
    }
}

/** JSON-encoded as work-around for https://github.com/androidx/media/issues/564 */
internal fun MediaMetadata.streams(): Streams? =
    extras?.getString(IntentData.streams)?.let { JsonHelper.json.decodeFromString(it) }
