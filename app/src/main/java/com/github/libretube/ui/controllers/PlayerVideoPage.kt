package com.github.libretube.ui.controllers

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.SponsorBlockLabelHelper
import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.jsonArg
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.RoomWatchStateStore
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.video.CommentsController
import com.github.libretube.shared.ui.video.CommentsHost
import com.github.libretube.shared.ui.video.RelatedColumn
import com.github.libretube.shared.ui.video.RelatedSource
import com.github.libretube.shared.ui.video.VideoButtons
import com.github.libretube.shared.ui.video.VideoDetailsController
import com.github.libretube.shared.ui.video.VideoHost
import com.github.libretube.shared.ui.video.VideoPage
import com.github.libretube.shared.ui.video.VideoPageHost
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.browse.AppSubscriptionStore
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.sheets.VideoOptionsBottomSheet
import com.github.libretube.util.AccessControl
import com.github.libretube.util.DataSaverMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shows the shared page of a video below it, and related videos next to it in landscape. */
class PlayerVideoPage(
    private val activity: BaseActivity,
    owner: LifecycleOwner,
    private val player: Player,
    buttons: VideoButtons,
) {
    interface Player {
        fun openLink(url: String)

        fun openComments()
    }

    private val accessControl = AccessControl.instance
    private val pin = ParentPinController(accessControl)
    private val subscribe =
        SubscribeController(owner.lifecycleScope, accessControl, pin, AppSubscriptionStore)
    private val images = MediaImages(ImageHelper.imageLoader) { !DataSaverMode.isEnabled(activity) }

    private val related =
        object : RelatedSource {
            override val isOn
                get() = PlayerHelper.relatedStreamsEnabled

            override suspend fun downloads() =
                withContext(Dispatchers.IO) {
                    DatabaseHolder.Database.downloadDao().getAll().map {
                        it.download.toStreamItem()
                    }
                }

            override suspend fun position(videoId: String) = RoomWatchStateStore.position(videoId)

            override suspend fun label(videoId: String) =
                SponsorBlockLabelHelper.getVideoLabels(videoId)?.segments?.firstOrNull()?.category
        }

    val details = VideoDetailsController(owner.lifecycleScope, accessControl, related)

    val comments =
        CommentsController(owner.lifecycleScope, accessControl) { videoId, next ->
            val media = MediaServiceRepository.instance
            withContext(Dispatchers.IO) {
                if (next == null) media.getComments(videoId)
                else media.getCommentsNextPage(videoId, next)
            }
        }

    private val videoHost =
        object : VideoHost {
            override val format = AppVideoFormat(activity)

            override fun openLink(url: String) = player.openLink(url)

            override fun openChannel(url: String?) = NavigationHelper.navigateChannel(activity, url)

            override fun search(tag: String) {
                // there is no search without internet
                val mainActivity = activity as? MainActivity ?: return
                mainActivity.browse.search.search(tag)
                // minimizes the player to the mini player
                mainActivity.onBackPressedDispatcher.onBackPressed()
            }

            override fun openVideo(item: StreamItem) =
                NavigationHelper.navigateVideo(
                    activity,
                    PlayerData(item.url.orEmpty().toID()),
                    ownerChannelId = item.uploaderUrl,
                )

            override fun showOptions(item: StreamItem) = showVideoOptions(item)

            override fun openComments() = player.openComments()

            override fun copy(text: String) =
                ClipboardHelper.save(activity, text = text, notify = true)
        }

    private val host = VideoPageHost(details, subscribe, videoHost, buttons, images)

    fun commentsHost(close: () -> Unit) =
        CommentsHost(
            comments,
            videoHost,
            images,
            { details.state.video?.streams?.uploaderAvatar },
            close,
        )

    fun attach(page: ComposeView, relatedColumn: ComposeView?) {
        page.show {
            VideoPage(host, showsRelated = relatedColumn == null)
            ParentPinDialog(pin)
        }
        relatedColumn?.show { RelatedColumn(host) }
    }

    private fun ComposeView.show(content: @Composable () -> Unit) {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { AppTheme(activity, content) }
    }

    /** The Allowlist, subscriptions or watch positions may have changed. */
    fun onShown() {
        details.onShown()
        comments.onShown()
        subscribe.onShown()
    }

    fun setSegments(segments: List<Segment>) {
        val whole = segments.filter { it.actionType == Segment.TYPE_FULL }
        details.setLabel(whole.firstNotNullOfOrNull { it.category })
    }

    private fun showVideoOptions(item: StreamItem) {
        val fragmentManager = activity.supportFragmentManager
        fragmentManager.setFragmentResultListener(
            VideoOptionsBottomSheet.VIDEO_OPTIONS_SHEET_REQUEST_KEY,
            activity,
        ) { _, _ ->
            details.onShown()
        }
        VideoOptionsBottomSheet()
            .apply { arguments = legacyBundleOf(jsonArg(IntentData.streamItem, item)) }
            .show(fragmentManager, VideoOptionsBottomSheet::class.java.name)
    }
}
