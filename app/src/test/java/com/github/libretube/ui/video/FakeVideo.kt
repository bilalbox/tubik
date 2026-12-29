package com.github.libretube.ui.video

import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.Streams
import com.github.libretube.constants.IntentData
import java.lang.reflect.Proxy
import kotlinx.serialization.encodeToString

/** A service that plays nothing, and what it was told. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class FakeVideo(val request: VideoRequest) : VideoConnection {
    val events = mutableListOf<String>()
    val listeners = mutableListOf<Player.Listener>()
    var isPlaying = true
    var metadata: MediaMetadata = MediaMetadata.EMPTY
    var playlistMetadata: MediaMetadata = MediaMetadata.EMPTY
    var position = 1_000L

    /** What changes the surface. */
    val surfaces = mutableListOf<String>()

    override val player =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, call, args
            ->
            when (call.name) {
                "addListener" -> listeners.add(args[0] as Player.Listener).let { null }
                "removeListener" -> listeners.remove(args[0] as Player.Listener).let { null }
                "getApplicationLooper" -> Looper.getMainLooper()
                "getMediaMetadata" -> metadata
                "getPlaylistMetadata" -> playlistMetadata
                "getPlaybackParameters" -> PlaybackParameters.DEFAULT
                "getCurrentTracks" -> Tracks.EMPTY
                "getCurrentTimeline" -> Timeline.EMPTY
                "getVideoSize" -> VideoSize(1920, 1080)
                "getCurrentCues" -> CueGroup.EMPTY_TIME_ZERO
                "getPlaybackState" -> Player.STATE_READY
                "isPlaying" -> isPlaying
                "isCommandAvailable" -> true
                "getDuration" -> 60_000L
                "getCurrentPosition" -> position
                "seekTo" -> events.add("seek ${args.last()}").let { null }
                "pause" -> events.add("pause").let { null }
                "setVideoSurfaceView",
                "clearVideoSurfaceView" -> surfaces.add(call.name).let { null }
                else -> default(call.returnType)
            }
        } as Player

    private fun default(type: Class<*>): Any? =
        when (type) {
            Boolean::class.java -> false
            Int::class.java -> 0
            Long::class.java -> 0L
            Float::class.java -> 0f
            else -> null
        }

    override fun play(videoId: String) {
        events += "play $videoId"
    }

    override fun playNext() {
        events += "next"
    }

    override fun switchToAudio() {
        events += "audio"
    }

    override fun setVisible(isVisible: Boolean) {
        events += "visible $isVisible"
    }

    override fun disableVideo(isOff: Boolean) {
        events += "video off $isOff"
    }

    override fun useMainAudio() = Unit

    override fun stopService() {
        events += "stop"
    }

    override fun release() {
        events += "release"
    }

    /** The service has loaded a video. */
    fun load(streams: Streams) {
        val json = JsonHelper.json.encodeToString(streams)
        val extras = Bundle().apply { putString(IntentData.streams, json) }
        metadata = MediaMetadata.Builder().setExtras(extras).build()
        listeners.toList().forEach { it.onMediaMetadataChanged(metadata) }
    }

    /** The service plays [videoId], and knows its [segments] unless they are null. */
    fun tell(videoId: String, segments: List<Segment>? = null) {
        val extras = Bundle().apply { putString(IntentData.videoId, videoId) }
        segments?.let {
            extras.putString(IntentData.segments, JsonHelper.json.encodeToString(it))
        }
        playlistMetadata = MediaMetadata.Builder().setExtras(extras).build()
        listeners.toList().forEach { it.onPlaylistMetadataChanged(playlistMetadata) }
    }
}
