package com.github.libretube.helpers

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.core.content.getSystemService
import androidx.fragment.app.commitNow
import androidx.fragment.app.replace
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.activities.ZoomableImageActivity
import com.github.libretube.ui.fragments.PlayerFragment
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
     */
    @SuppressLint("UnsafeOptInUsageError")
    fun navigateVideo(
        context: Context,
        playerData: PlayerData,
        alreadyStarted: Boolean = false,
        forceVideo: Boolean = false,
        audioOnlyPlayerRequested: Boolean = false,
        ownerChannelId: String? = null,
    ) {
        val ownerAudioOnlyDefault =
            ChannelSettingSet.audioOnlyDefault.isEnabled(ownerChannelId ?: playerData.channelId)
        val startAudioOnly =
            shouldStartAudioOnly(
                audioOnlyRequested = audioOnlyPlayerRequested,
                forceVideo = forceVideo,
                globalAudioOnly =
                    PreferenceHelper.getBoolean(PreferenceKeys.AUDIO_ONLY_MODE, false),
                ownerAudioOnlyDefault = ownerAudioOnlyDefault,
            )
        // attempt to attach to the current media session first by using the corresponding
        // video/audio player instance
        val activity = ContextHelper.unwrapActivity<AbstractPlayerHostActivity>(context)
        val attachedToRunningPlayer = activity.runOnPlayerFragment {
            // can only continue using player if in same mode (online/offline)
            // otherwise, recreate the player
            if (playerData.isOffline != isOffline || playerData.videoId == null)
                return@runOnPlayerFragment false

            try {
                PlayingQueue.clearAfterCurrent()
                this.playVideo(playerData.videoId.toID())

                // a running video player ignores the global audio-only mode, not the channel's
                if (audioOnlyPlayerRequested || (!forceVideo && ownerAudioOnlyDefault)) {
                    // switch to audio only player
                    this.switchToAudioMode()
                } else {
                    // maximize player
                    this.binding.playerMotionLayout.transitionToStart()
                }

                true
            } catch (e: Exception) {
                this.onDestroy()
                false
            }
        }
        if (attachedToRunningPlayer) return

        if (attachToAudioPlayer(activity, playerData, startAudioOnly)) return

        if (startAudioOnly) {
            // in contrast to the video player, the audio player doesn't start a media service on
            // its own!
            BackgroundHelper.playOnBackground(context, playerData)

            openAudioPlayer(
                context,
                offlinePlayer = playerData.isOffline,
                minimizeByDefault = true,
            )
        } else {
            openVideoPlayerFragment(
                context,
                playerData,
                alreadyStarted,
            )
        }
    }

    fun navigatePlaylist(context: Context, playlistUrlOrId: String?, playlistType: PlaylistType) {
        if (playlistUrlOrId == null) return

        val activity = ContextHelper.unwrapActivity<MainActivity>(context)
        activity.browse.open(Destination.Playlist(playlistUrlOrId.toID(), playlistType))
    }

    /** @return whether the running audio player goes on with that video */
    private fun attachToAudioPlayer(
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
        activity.supportFragmentManager.findFragmentById(R.id.container)?.let { video ->
            activity.supportFragmentManager.commitNow { remove(video) }
        }
        activity.audioPlayer.open(offlinePlayer, minimizeByDefault)
    }

    /** Starts the video player fragment for an already existing med */
    fun openVideoPlayerFragment(
        context: Context,
        playerData: PlayerData,
        alreadyStarted: Boolean = false,
    ) {
        val activity = ContextHelper.unwrapActivity<AbstractPlayerHostActivity>(context)
        activity.audioPlayer.close(stopsService = false)

        val bundle =
            legacyBundleOf(
                IntentData.playerData to playerData,
                IntentData.alreadyStarted to alreadyStarted,
            )
        activity.supportFragmentManager.commitNow {
            replace<PlayerFragment>(R.id.container, args = bundle)
        }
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
