package com.github.libretube.ui.video

import android.view.SurfaceView
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.jsonArg
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.helpers.LinkOpener
import com.github.libretube.obj.ShareData
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.dialogs.AddToPlaylistDialog
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.ui.extensions.getSystemInsets
import com.github.libretube.ui.sheets.CommentsSheet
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

    private val fragments
        get() = activity.supportFragmentManager

    fun share() {
        val streams = session.streams ?: return
        val position = session.connection?.player?.currentPosition ?: 0
        val data =
            ShareData(
                title = streams.title,
                previewImageUrl = streams.thumbnailUrl,
                currentPosition = position / MILLIS,
            )
        ShareDialog()
            .apply {
                arguments =
                    legacyBundleOf(
                        IntentData.id to session.videoId,
                        IntentData.shareObjectType to ShareObjectType.VIDEO,
                        IntentData.shareData to data,
                    )
            }
            .show(fragments, ShareDialog::class.java.name)
    }

    fun download() = DownloadHelper.startDownloadDialog(fragments, session.videoId)

    fun save() {
        val item = session.streams?.toStreamItem(session.videoId) ?: return
        AddToPlaylistDialog()
            .apply { arguments = legacyBundleOf(jsonArg(IntentData.videoInfo, item)) }
            .show(fragments, AddToPlaylistDialog::class.java.name)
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

    fun showComments(page: com.github.libretube.ui.controllers.PlayerVideoPage) {
        updateSheetHeight()
        page.comments.open(session.videoId)
        CommentsSheet()
            .apply { host = page.commentsHost(::dismissAllowingStateLoss) }
            .show(fragments)
    }

    fun dismissComments() =
        fragments.fragments.filterIsInstance<CommentsSheet>().forEach { it.dismiss() }

    /** Sheets don't cover the video. */
    fun updateSheetHeight() {
        val top = activity.getSystemInsets()?.top ?: return
        val window = activity.window.decorView.height
        val height = window - (view.height + top)
        models.common.maxSheetHeightPx = height
        models.chapters.maxSheetHeightPx = height
    }

    private companion object {
        const val MILLIS = 1000
    }
}
