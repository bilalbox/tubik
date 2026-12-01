package com.github.libretube.helpers

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.net.toUri
import com.github.libretube.R
import com.github.libretube.enums.PlaylistType
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.video.blockedLinkMessage
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.util.AccessControl
import com.github.libretube.util.VideoLink
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** Opens links in descriptions and comments. They stay in the app while the Allowlist is on. */
object LinkOpener {
    fun resolve(url: String, currentVideoId: String?): VideoLink =
        VideoLink.of(
            url.toUri(),
            currentVideoId,
            AccessControl.instance.policy.allowlistEnabled,
        )

    /** For links outside of the player. */
    fun open(context: Context, url: String) = open(context, resolve(url, currentVideoId = null))

    fun open(context: Context, link: VideoLink) {
        when (link) {
            is VideoLink.Play ->
                NavigationHelper.navigateVideo(
                    context,
                    PlayerData(link.videoId, timestamp = link.seconds),
                )
            is VideoLink.Channel -> NavigationHelper.navigateChannel(context, link.channelId)
            is VideoLink.NamedChannel -> NavigationHelper.navigateNamedChannel(context, link.name)
            is VideoLink.Playlist -> openPlaylist(context, link.playlistId)
            is VideoLink.Outside -> openOutside(context, link.uri)
            VideoLink.Blocked -> tellBlocked(context)
            is VideoLink.Seek,
            VideoLink.Nowhere -> Unit
        }
    }

    fun tellBlocked(context: Context) {
        // any context will do; a refusal mustn't fail
        val appContext = context.applicationContext
        MainScope().launch {
            Toast.makeText(appContext, blockedLinkMessage(), Toast.LENGTH_SHORT).show()
        }
    }

    private fun openPlaylist(context: Context, playlistId: String) {
        // there are no playlists without internet
        val activity = ContextHelper.tryUnwrapActivity<MainActivity>(context) ?: return
        NavigationHelper.navigatePlaylist(activity, playlistId, PlaylistType.PUBLIC)
        activity.runOnPlayerFragment {
            binding.playerMotionLayout.transitionToEnd()
            true
        }
        activity.minimizePlayerContainerLayout()
    }

    private fun openOutside(context: Context, uri: Uri) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.error, Toast.LENGTH_SHORT).show()
        }
    }
}
