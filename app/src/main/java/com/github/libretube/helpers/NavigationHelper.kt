package com.github.libretube.helpers

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.core.content.getSystemService
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.activities.ZoomableImageActivity
import com.github.libretube.ui.video.maximize
import com.github.libretube.ui.video.play
import com.github.libretube.ui.video.resolveDownload
import com.github.libretube.ui.video.switchToAudio
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.shouldStartAudioOnly

object NavigationHelper {
    fun navigateChannel(context: Context, channelUrlOrId: String?) {
        if (channelUrlOrId == null) return
        openChannel(context, Destination.Channel(channelUrlOrId.toID()))
    }

    /** For a channel of which only the handle is known. */
    fun navigateNamedChannel(context: Context, name: String) =
        openChannel(context, Destination.NamedChannel(name))

    private fun openChannel(context: Context, channel: Destination) {
        // navigating to channels is only supported in the main activity, not in the no internet
        // activity
        val activity = ContextHelper.tryUnwrapActivity<MainActivity>(context) ?: return
        activity.browse.open(channel)
        activity.minimizePlayer()
    }

    /**
     * Navigate to the given video using the other provided parameters as well. It plays in the
     * audio player when audio was requested, or when the global audio-only mode or the
     * [ownerChannelId]'s audio-only default is on (unless [forceVideo]); else as a normal video.
     * Plays from a ready local download automatically when one exists.
     */
    @Suppress("LongParameterList")
    fun navigateVideo(
        context: Context,
        playerData: PlayerData,
        alreadyStarted: Boolean = false,
        forceVideo: Boolean = false,
        audioOnlyPlayerRequested: Boolean = false,
        ownerChannelId: String? = null,
    ) {
        val activity = ContextHelper.unwrapActivity<AbstractPlayerHostActivity>(context)
        val video = activity.videoPlayer
        val videoId = playerData.videoId?.toID()
        if (!playerData.isOffline && videoId != null && video.isOpen) {
            video.resolveDownload(videoId) { isOffline ->
                navigateResolved(
                    activity,
                    context,
                    if (isOffline) playerData.copy(isOffline = true) else playerData,
                    alreadyStarted,
                    forceVideo,
                    audioOnlyPlayerRequested,
                    ownerChannelId,
                    checkDownload = false,
                )
            }
            return
        }
        navigateResolved(
            activity,
            context,
            playerData,
            alreadyStarted,
            forceVideo,
            audioOnlyPlayerRequested,
            ownerChannelId,
            checkDownload = true,
        )
    }

    fun navigatePlaylist(context: Context, playlistUrlOrId: String?, playlistType: PlaylistType) {
        if (playlistUrlOrId == null) return

        val activity = ContextHelper.unwrapActivity<MainActivity>(context)
        activity.browse.open(Destination.Playlist(playlistUrlOrId.toID(), playlistType))
    }

    /**
     * @param wantsAudio a running video player ignores the global audio-only mode, not the
     *   channel's
     * @return whether the running video player goes on with that video
     */
    /** @return whether the running video player goes on with that video */
    internal fun attachToVideoPlayer(
        activity: AbstractPlayerHostActivity,
        playerData: PlayerData,
        wantsAudio: Boolean,
    ): Boolean {
        val video = activity.videoPlayer
        val videoId = playerData.videoId?.toID()
        // can only continue using player if in same mode (online/offline)
        // otherwise, recreate the player
        val isSameMode = video.isOpen && playerData.isOffline == video.isOffline
        if (!isSameMode || videoId == null || !video.play(videoId)) return false

        if (wantsAudio) video.switchToAudio() else video.maximize()
        return true
    }

    /** @return whether the running audio player goes on with that video */
    internal fun attachToAudioPlayer(
        activity: AbstractPlayerHostActivity,
        playerData: PlayerData,
        startAudioOnly: Boolean,
    ): Boolean {
        val audio = activity.audioPlayer
        val videoId = playerData.videoId?.toID()
        // can only continue using player if in same mode (online/offline)
        // otherwise, recreate the player
        if (!audio.isOpen || playerData.isOffline != audio.isOffline || videoId == null)
            return false

        PlayingQueue.clearAfterCurrent()
        audio.play(videoId)
        if (startAudioOnly) audio.session.position.maximize() else audio.switchToVideo(videoId)
        return true
    }

    /** Shows the audio player instead of the video player, if there was one. */
    fun openAudioPlayer(
        context: Context,
        offlinePlayer: Boolean = false,
        minimizeByDefault: Boolean = false,
    ) {
        val activity = ContextHelper.unwrapActivity<AbstractPlayerHostActivity>(context)
        activity.videoPlayer.close(stopsService = true)
        activity.audioPlayer.open(offlinePlayer, minimizeByDefault)
    }

    /** Shows the video player instead of the audio player, if there was one. */
    fun openVideoPlayer(
        context: Context,
        playerData: PlayerData,
        alreadyStarted: Boolean = false,
        checkDownload: Boolean = true,
    ) {
        val activity = ContextHelper.unwrapActivity<AbstractPlayerHostActivity>(context)
        activity.audioPlayer.close(stopsService = false)
        activity.videoPlayer.open(playerData, alreadyStarted, checkDownload)
    }

    /** Open a large, zoomable image preview */
    fun openImagePreview(context: Context, url: String) {
        val intent = Intent(context, ZoomableImageActivity::class.java)
        intent.putExtra(IntentData.bitmapUrl, url)
        context.startActivity(intent)
    }

    /** Needed due to different MainActivity Aliases because of the app icons */
    fun restartMainActivity(context: Context) {
        // kill player notification
        context.getSystemService<NotificationManager>()!!.cancelAll()
        // start a new Intent of the app
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(context.packageName)
        intent?.flags = Intent.FLAG_ACTIVITY_CLEAR_TASK
        context.startActivity(intent)
        // kill the old application
        Process.killProcess(Process.myPid())
    }
}

@Suppress("LongParameterList")
@SuppressLint("UnsafeOptInUsageError")
private fun navigateResolved(
    activity: AbstractPlayerHostActivity,
    context: Context,
    playerData: PlayerData,
    alreadyStarted: Boolean,
    forceVideo: Boolean,
    audioOnlyPlayerRequested: Boolean,
    ownerChannelId: String?,
    checkDownload: Boolean,
) {
    val ownerAudioOnlyDefault =
        ChannelSettingSet.audioOnlyDefault.isEnabled(ownerChannelId ?: playerData.channelId)
    val startAudioOnly =
        shouldStartAudioOnly(
            audioOnlyRequested = audioOnlyPlayerRequested,
            forceVideo = forceVideo,
            globalAudioOnly = PreferenceHelper.getBoolean(PreferenceKeys.AUDIO_ONLY_MODE, false),
            ownerAudioOnlyDefault = ownerAudioOnlyDefault,
        )
    // attempt to attach to the current media session first by using the corresponding
    // video/audio player instance
    val wantsAudio = audioOnlyPlayerRequested || (!forceVideo && ownerAudioOnlyDefault)
    val isAttached =
        NavigationHelper.attachToVideoPlayer(activity, playerData, wantsAudio) ||
            NavigationHelper.attachToAudioPlayer(activity, playerData, startAudioOnly)
    if (isAttached) return

    if (startAudioOnly) {
        // in contrast to the video player, the audio player doesn't start a media service on
        // its own!
        BackgroundHelper.playOnBackground(context, playerData)

        NavigationHelper.openAudioPlayer(
            context,
            offlinePlayer = playerData.isOffline,
            minimizeByDefault = true,
        )
    } else {
        NavigationHelper.openVideoPlayer(context, playerData, alreadyStarted, checkDownload)
    }
}
