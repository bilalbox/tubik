package com.github.libretube.ui.browse

import android.content.Context
import androidx.core.net.toUri
import androidx.core.text.parseAsHtml
import com.github.libretube.R
import com.github.libretube.api.SponsorBlockLabelHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.toastFromMainThread
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.LinkOpener
import com.github.libretube.helpers.NavBarHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.app.ChannelActionsPort
import com.github.libretube.shared.ui.app.ChannelRef
import com.github.libretube.shared.ui.app.ItemActions
import com.github.libretube.shared.ui.app.Notice
import com.github.libretube.shared.ui.app.Outside
import com.github.libretube.shared.ui.app.PlatformText
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.app.PlaylistActionsPort
import com.github.libretube.shared.ui.app.PlaylistRef
import com.github.libretube.shared.ui.app.TubikPlatform
import com.github.libretube.shared.ui.app.VideoActionsPort
import com.github.libretube.shared.ui.feed.VideoLabelKind
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.controllers.AppVideoFormat
import com.github.libretube.ui.sheets.ChannelActions
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.ui.sheets.VideoActions
import com.github.libretube.util.TextUtils
import com.github.libretube.util.TextUtils.toTimeInSeconds
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The shared screens on Android, by way of the existing helpers. */
class AndroidTubikPlatform(private val activity: AbstractPlayerHostActivity) : TubikPlatform {
    override val settings
        get() = PreferenceHelper.settingsStore

    override val format = AppVideoFormat(activity)
    override val actions = AndroidItemActions(activity)
    override val text = AndroidText(activity)
    override val outside = AndroidOutside(activity)

    override val showsDownloadsTab
        get() = TubikTab.DOWNLOADS in NavBarHelper.tabs().visible

    override fun play(request: PlayRequest) =
        NavigationHelper.navigateVideo(
            activity,
            PlayerData(
                request.videoId,
                playlistId = request.playlistId,
                channelId = request.channelId,
                keepQueue = request.keepQueue,
                timestamp = request.timestampSeconds,
            ),
            audioOnlyPlayerRequested = request.audioOnly,
            ownerChannelId = request.ownerChannelId,
        )

    override suspend fun videoLabel(videoId: String): VideoLabelKind? =
        when (SponsorBlockLabelHelper.getVideoLabels(videoId)?.segments?.firstOrNull()?.category) {
            "sponsor" -> VideoLabelKind.SPONSOR
            "selfpromo" -> VideoLabelKind.SELF_PROMOTION
            "exclusive_access" -> VideoLabelKind.EXCLUSIVE_ACCESS
            else -> null
        }
}

class AndroidItemActions(private val activity: AbstractPlayerHostActivity) : ItemActions {
    override fun video(item: StreamItem, playlistId: String?): VideoActionsPort =
        VideoActions(activity, item, playlistId)

    override fun channel(
        channel: ChannelRef,
        isSubscribed: Boolean,
        onAddToGroup: () -> Unit,
    ): ChannelActionsPort =
        ChannelActions(
            activity,
            channel.id,
            channel.name,
            channel.avatarUrl,
            isSubscribed,
            onAddToGroup,
        )

    override fun playlist(playlist: PlaylistRef): PlaylistActionsPort =
        PlaylistActions(
            activity,
            playlist.id,
            playlist.name,
            playlist.type,
            playlist.thumbnailUrl,
            playlist.description,
        )

    override fun createPlaylist() = activity.showPlaylistDialog(PlaylistDialog.Create())
}

class AndroidText(private val context: Context) : PlatformText {
    override fun viewsAndAge(views: Long, uploaded: Long, uploader: String?) =
        TextUtils.formatViewsString(context, views, uploaded, uploader)

    override fun plainText(html: String) = html.parseAsHtml().toString()

    override fun videoIdFromLink(text: String) = TextUtils.getVideoIdFromUri(text.toUri())

    override fun startSecondsOfLink(text: String) =
        text.toHttpUrlOrNull()?.queryParameter("t")?.toTimeInSeconds() ?: 0L
}

class AndroidOutside(private val activity: AbstractPlayerHostActivity) : Outside {
    override fun copy(text: String) = ClipboardHelper.save(activity, text = text)

    override fun openLink(url: String) = LinkOpener.open(activity, url)

    override fun showImage(url: String) = NavigationHelper.openImagePreview(activity, url)

    // Requests report from any thread; the application outlives the activity.
    override fun notify(notice: Notice) =
        activity.applicationContext.toastFromMainThread(
            when (notice) {
                Notice.MUSIC_REMOVAL_ON -> R.string.music_removal_channel_on
                Notice.MUSIC_REMOVAL_OFF -> R.string.music_removal_channel_off
                Notice.SERVER_ERROR -> R.string.server_error
            },
        )

    override fun notify(message: String) = activity.applicationContext.toastFromMainThread(message)
}
