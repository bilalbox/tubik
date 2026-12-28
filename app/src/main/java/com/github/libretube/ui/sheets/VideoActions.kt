package com.github.libretube.ui.sheets

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.value
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.app.DefaultVideoActions
import com.github.libretube.shared.ui.app.VideoActionCallbacks
import com.github.libretube.shared.ui.app.VideoActionsPort
import com.github.libretube.shared.ui.app.VideoWatchPolicy
import com.github.libretube.shared.ui.dialogs.ShareTarget
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.BaseActivity

/** What the options of a video do, for the View and the Compose sheet alike. */
class VideoActions(
    activity: BaseActivity,
    streamItem: StreamItem,
    playlistId: String? = null,
) :
    VideoActionsPort by DefaultVideoActions(
        item = streamItem,
        playlistId = playlistId,
        watchPolicy =
            VideoWatchPolicy(
                tracksWatching = {
                    PlayerHelper.watchPositionsAny || AppSettings.WatchHistory.value
                },
                watchHistoryEnabled = { AppSettings.WatchHistory.value },
            ),
        callbacks =
            VideoActionCallbacks(
                onPlayBackground = { videoId, plId ->
                    NavigationHelper.navigateVideo(
                        activity,
                        playerData = PlayerData(videoId = videoId, playlistId = plId),
                        audioOnlyPlayerRequested = true,
                    )
                },
                onAddToPlaylist = { item ->
                    activity.showPlaylistDialog(PlaylistDialog.AddTo(item))
                },
                onDownload = { videoId -> activity.dialogs.show(ActivityDialog.Download(videoId)) },
                onShare = { videoId, title, thumbnail ->
                    activity.dialogs.show(
                        ActivityDialog.Share(
                            ShareTarget(ShareObjectType.VIDEO, videoId),
                            title,
                            thumbnail,
                        ),
                    )
                },
                onError = { error -> activity.toastFromMainDispatcher(error.message.orEmpty()) },
                onWatchedChanged = {
                    (activity as? AbstractPlayerHostActivity)?.browse?.onWatchedChanged()
                },
            ),
    )
