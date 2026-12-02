package com.github.libretube.ui.video

import android.view.SurfaceView
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.helpers.LinkOpener
import com.github.libretube.shared.ui.dialogs.ShareTarget
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.views.CustomExoPlayerView
import com.github.libretube.util.VideoLink

/** What the buttons and links below the video do. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class VideoActionsHost(
    private val activity: AbstractPlayerHostActivity,
    private val models: VideoModels,
    private val view: CustomExoPlayerView,
) {
    private val session
        get() = models.session

    fun share() {
        val streams = session.streams ?: return
        val position = session.connection?.player?.currentPosition ?: 0
        activity.dialogs.show(
            ActivityDialog.Share(
                ShareTarget(ShareObjectType.VIDEO, session.videoId),
                streams.title,
                streams.thumbnailUrl,
                position / MILLIS,
            ),
        )
    }

    fun download() = activity.dialogs.show(ActivityDialog.Download(session.videoId))

    fun save() {
        val item = session.streams?.toStreamItem(session.videoId) ?: return
        activity.showPlaylistDialog(PlaylistDialog.AddTo(item))
    }

    fun takeScreenshot() {
        val surface = view.videoSurfaceView as? SurfaceView ?: return
        val seconds = (session.connection?.player?.currentPosition ?: 0).toFloat() / MILLIS
        activity.screenshots.take(surface, "${session.streams?.title}-$seconds.png")
    }

    fun openLink(link: String) {
        when (val target = LinkOpener.resolve(link, session.videoId)) {
            is VideoLink.Seek -> session.connection?.player?.seekTo(target.seconds * MILLIS)
            is VideoLink.Play -> session.connection?.play(target.videoId)
            else -> {
                // start PiP mode if enabled
                if (target is VideoLink.Outside) activity.videoPlayer.onUserLeaveHint()
                LinkOpener.open(activity, target)
            }
        }
    }

    private companion object {
        const val MILLIS = 1000
    }
}
