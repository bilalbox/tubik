package com.github.libretube.helpers

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.core.content.getSystemService
import androidx.fragment.app.commitNow
import androidx.fragment.app.replace
import com.github.libretube.NavDirections
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.activities.ZoomableImageActivity
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.fragments.AudioPlayerFragment
import com.github.libretube.ui.fragments.PlayerFragment
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.shouldStartAudioOnly

object NavigationHelper {
    fun navigateChannel(context: Context, channelUrlOrId: String?) {
        if (channelUrlOrId == null) return
        openChannel(context, NavDirections.openChannel(channelUrlOrId.toID()))
    }

    /** For a channel of which only the handle is known. */
    fun navigateNamedChannel(context: Context, name: String) =
        openChannel(context, NavDirections.openChannel(channelName = name))

    private fun openChannel(context: Context, channel: androidx.navigation.NavDirections) {
        // navigating to channels is only supported in the main activity, not in the no internet
        // activity
        val activity = ContextHelper.tryUnwrapActivity<MainActivity>(context) ?: return
        activity.navController.navigate(channel)
        try {
            // minimize player if currently expanded
            activity.runOnPlayerFragment {
                binding.playerMotionLayout.transitionToEnd()
                true
            }
            activity.minimizePlayerContainerLayout()
        } catch (e: Exception) {
            e.printStackTrace()
        }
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

        val attachedToRunningAudioPlayer = activity.runOnAudioPlayerFragment {
            // can only continue using player if in same mode (online/offline)
            // otherwise, recreate the player
            if (playerData.isOffline != isOffline || playerData.videoId == null)
                return@runOnAudioPlayerFragment false

            PlayingQueue.clearAfterCurrent()
            this.playNextVideo(playerData.videoId.toID())

            if (!startAudioOnly) {
                // switch to video only player
                this.switchToVideoMode(playerData.videoId.toID())
            } else {
                // maximize player
                this.binding.playerMotionLayout.transitionToStart()
            }

            true
        }
        if (attachedToRunningAudioPlayer) return

        if (startAudioOnly) {
            // in contrast to the video player, the audio player doesn't start a media service on
            // its own!
            BackgroundHelper.playOnBackground(context, playerData)

            openAudioPlayerFragment(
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
        activity.navController.navigate(
            NavDirections.openPlaylist(playlistUrlOrId.toID(), playlistType),
        )
    }

    /** Start the audio player fragment */
    fun openAudioPlayerFragment(
        context: Context,
        offlinePlayer: Boolean = false,
        minimizeByDefault: Boolean = false,
    ) {
        val activity = ContextHelper.unwrapActivity<BaseActivity>(context)
        activity.supportFragmentManager.commitNow {
            val args =
                legacyBundleOf(
                    IntentData.minimizeByDefault to minimizeByDefault,
                    IntentData.offlinePlayer to offlinePlayer,
                )
            replace<AudioPlayerFragment>(R.id.container, args = args)
        }
    }

    /** Starts the video player fragment for an already existing med */
    fun openVideoPlayerFragment(
        context: Context,
        playerData: PlayerData,
        alreadyStarted: Boolean = false,
    ) {
        val activity = ContextHelper.unwrapActivity<BaseActivity>(context)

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
