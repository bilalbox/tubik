package com.github.libretube.ui.sheets

import androidx.fragment.app.FragmentManager
import androidx.navigation.fragment.NavHostFragment
import com.github.libretube.R
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.jsonArg
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.obj.ShareData
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.VideoOption
import com.github.libretube.shared.ui.browse.VideoOptionsState
import com.github.libretube.shared.ui.browse.videoOptions
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.dialogs.AddToPlaylistDialog
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.ui.fragments.SubscriptionsFragment
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the options of a video do, for the View and the Compose sheet alike. */
class VideoActions(
    private val activity: BaseActivity,
    private val streamItem: StreamItem,
    private val playlistId: String? = null,
    private val fragmentManager: FragmentManager = activity.supportFragmentManager,
) {
    private val videoId = streamItem.url.orEmpty().toID()

    suspend fun options(): List<VideoOption> {
        val tracksWatching = PlayerHelper.watchPositionsAny || PlayerHelper.watchHistoryEnabled
        val position =
            if (tracksWatching) {
                withContext(Dispatchers.IO) { DatabaseHelper.getWatchPosition(videoId) }
            } else null
        return videoOptions(
            VideoOptionsState(
                isLive = streamItem.isLive,
                isCurrent = PlayingQueue.getCurrent()?.url?.toID() == videoId,
                hasOnlineQueue =
                    PlayingQueue.isNotEmpty() && PlayingQueue.queueMode == PlayingQueueMode.ONLINE,
                tracksWatching = tracksWatching,
                hasPosition = position != null,
                isWatched =
                    position != null &&
                        DatabaseHelper.isVideoWatched(position, streamItem.duration),
            ),
        )
    }

    /** @return whether the video is watched now, or null if [option] doesn't change that */
    // One branch per option; splitting them up wouldn't make any of them simpler.
    @Suppress("LongMethod")
    suspend fun run(option: VideoOption): Boolean? {
        var isWatched: Boolean? = null
        when (option) {
            // Start the background mode
            VideoOption.PLAY_ON_BACKGROUND -> {
                NavigationHelper.navigateVideo(
                    activity,
                    playerData =
                        PlayerData(
                            videoId = videoId,
                            playlistId = playlistId,
                        ),
                    audioOnlyPlayerRequested = true,
                )
            }
            // Add Video to Playlist Dialog
            VideoOption.ADD_TO_PLAYLIST -> {
                AddToPlaylistDialog()
                    .apply {
                        arguments = legacyBundleOf(jsonArg(IntentData.videoInfo, streamItem))
                    }
                    .show(
                        fragmentManager,
                        AddToPlaylistDialog::class.java.name,
                    )
            }

            VideoOption.DOWNLOAD -> {
                DownloadHelper.startDownloadDialog(
                    activity,
                    fragmentManager,
                    videoId,
                )
            }

            VideoOption.SHARE -> {
                val bundle =
                    legacyBundleOf(
                        IntentData.id to videoId,
                        IntentData.shareObjectType to ShareObjectType.VIDEO,
                        IntentData.shareData to
                            ShareData(
                                title = streamItem.title,
                                previewImageUrl = streamItem.thumbnail,
                            ),
                    )
                val newShareDialog = ShareDialog()
                newShareDialog.arguments = bundle
                // using fragmentManager is important here
                newShareDialog.show(fragmentManager, ShareDialog::class.java.name)
            }

            VideoOption.PLAY_NEXT -> {
                PlayingQueue.addAsNext(streamItem)
            }

            VideoOption.ADD_TO_QUEUE -> {
                PlayingQueue.add(streamItem)
            }

            VideoOption.MARK_WATCHED -> {
                withContext(Dispatchers.IO) {
                    if (PlayerHelper.watchHistoryEnabled) {
                        runCatching {
                            UserDataRepository.instance.addToWatchHistory(
                                streamItem.toWatchHistoryEntry(
                                    Long.MAX_VALUE,
                                ),
                            )
                        }
                    }

                    val watchPosition =
                        WatchHistoryEntryMetadata(
                            videoId = videoId,
                            addedDate = -1,
                            finished = true,
                            positionMillis = Long.MAX_VALUE,
                        )
                    UserDataRepository.instance.updateWatchHistoryEntry(
                        watchPosition,
                    )
                }
                if (PreferenceHelper.getBoolean(PreferenceKeys.HIDE_WATCHED_FROM_FEED, false)) {
                    // get the host fragment containing the current fragment
                    val navHostFragment =
                        (activity as MainActivity)
                            .supportFragmentManager
                            .findFragmentById(R.id.fragment) as NavHostFragment?
                    // get the current fragment
                    val fragment =
                        navHostFragment?.childFragmentManager?.fragments?.firstOrNull()
                            as? SubscriptionsFragment
                    fragment?.removeItem(videoId)
                }
                isWatched = true
            }

            VideoOption.MARK_UNWATCHED -> {
                withContext(Dispatchers.IO) {
                    runCatching { UserDataRepository.instance.removeFromWatchHistory(videoId) }
                        .onFailure {
                            if (it is CancellationException) throw it
                            activity.toastFromMainDispatcher(it.message.orEmpty())
                        }
                }
                isWatched = false
            }
        }
        return isWatched
    }
}
