package com.github.libretube.ui.sheets

import android.os.Bundle
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.NavHostFragment
import com.github.libretube.R
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.enums.menuoption.VideoBottomSheetItem
import com.github.libretube.extensions.getJson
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
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.dialogs.AddToPlaylistDialog
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.ui.fragments.SubscriptionsFragment
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dialog with different options for a selected video.
 *
 * Needs the [streamItem] to load the content from the right video.
 */
class VideoOptionsBottomSheet : BaseBottomSheet() {
    private lateinit var streamItem: StreamItem

    private suspend fun onOptionSelect(
        option: VideoBottomSheetItem,
        videoId: String,
        playlistId: String?,
    ) {
        when (option) {
            // Start the background mode
            VideoBottomSheetItem.PlayOnBackground -> {
                NavigationHelper.navigateVideo(
                    requireContext(),
                    playerData =
                        PlayerData(
                            videoId = videoId,
                            playlistId = playlistId,
                        ),
                    audioOnlyPlayerRequested = true,
                )
            }
            // Add Video to Playlist Dialog
            VideoBottomSheetItem.AddToPlaylist -> {
                AddToPlaylistDialog()
                    .apply {
                        arguments = legacyBundleOf(jsonArg(IntentData.videoInfo, streamItem))
                    }
                    .show(
                        parentFragmentManager,
                        AddToPlaylistDialog::class.java.name,
                    )
            }

            VideoBottomSheetItem.Download -> {
                DownloadHelper.startDownloadDialog(
                    requireContext(),
                    parentFragmentManager,
                    videoId,
                )
            }

            VideoBottomSheetItem.Share -> {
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
                // using parentFragmentManager is important here
                newShareDialog.show(parentFragmentManager, ShareDialog::class.java.name)
            }

            VideoBottomSheetItem.PlayNext -> {
                PlayingQueue.addAsNext(streamItem)
            }

            VideoBottomSheetItem.AddToQueue -> {
                PlayingQueue.add(streamItem)
            }

            VideoBottomSheetItem.MarkAsWatched -> {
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
                        (context as MainActivity)
                            .supportFragmentManager
                            .findFragmentById(R.id.fragment) as NavHostFragment?
                    // get the current fragment
                    val fragment =
                        navHostFragment?.childFragmentManager?.fragments?.firstOrNull()
                            as? SubscriptionsFragment
                    fragment?.removeItem(videoId)
                }
                setFragmentResult(
                    VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                    legacyBundleOf(IS_VIDEO_WATCHED to true),
                )
            }

            VideoBottomSheetItem.MarkAsUnwatched -> {
                withContext(Dispatchers.IO) {
                    try {
                        UserDataRepository.instance.removeFromWatchHistory(
                            videoId,
                        )
                    } catch (e: Exception) {
                        context?.toastFromMainDispatcher(e.message.orEmpty())
                    }
                }
                setFragmentResult(
                    VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                    legacyBundleOf(IS_VIDEO_WATCHED to false),
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        streamItem = arguments?.getJson<StreamItem>(IntentData.streamItem)!!
        val playlistId = arguments?.getString(IntentData.playlistId)

        val videoId = streamItem.url?.toID() ?: return

        setTitle(streamItem.title)

        val baseOptions = buildList {
            add(VideoBottomSheetItem.AddToPlaylist)
            if (!streamItem.isLive) add(VideoBottomSheetItem.Download)
            add(VideoBottomSheetItem.Share)
        }

        // set the list exactly once, so the visible sheet never has to rewrite its rows
        fun showOptions(optionsList: List<VideoBottomSheetItem>) {
            setItems(optionsList) { which ->
                onOptionSelect(optionsList[which], videoId, playlistId)
            }
        }

        // these options are only available for other videos than the currently playing one
        if (PlayingQueue.getCurrent()?.url?.toID() != videoId) {
            getOptionsForNotActivePlayback(videoId) { addedOptions ->
                showOptions((addedOptions + baseOptions).distinct())
            }
        } else {
            showOptions(baseOptions)
        }

        super.onCreate(savedInstanceState)
    }

    private fun getOptionsForNotActivePlayback(
        videoId: String,
        onOptionsList: (List<VideoBottomSheetItem>) -> Unit,
    ) {
        // List that stores the different menu options. In the future could be add more options
        // here.
        val optionsList: MutableList<VideoBottomSheetItem> =
            mutableListOf(VideoBottomSheetItem.PlayOnBackground)

        // Check whether the player is running and add queue options
        if (PlayingQueue.isNotEmpty() && PlayingQueue.queueMode == PlayingQueueMode.ONLINE) {
            optionsList += VideoBottomSheetItem.PlayNext
            optionsList += VideoBottomSheetItem.AddToQueue
        }

        if (!PlayerHelper.watchPositionsAny && !PlayerHelper.watchHistoryEnabled) {
            onOptionsList(optionsList)
            return
        }

        // show the mark as watched or unwatched option if watch positions are enabled
        lifecycleScope.launch(Dispatchers.IO) {
            val watchPosition = DatabaseHelper.getWatchPosition(videoId)

            if (watchPosition != null) {
                optionsList += VideoBottomSheetItem.MarkAsUnwatched
            }

            val isWatched =
                watchPosition != null &&
                    DatabaseHelper.isVideoWatched(watchPosition, streamItem.duration)
            if (!isWatched) {
                optionsList += VideoBottomSheetItem.MarkAsWatched
            }

            withContext(Dispatchers.Main) {
                onOptionsList(optionsList)
            }
        }
    }

    companion object {
        const val VIDEO_OPTIONS_SHEET_REQUEST_KEY = "video_options_sheet_request_key"
        const val IS_VIDEO_WATCHED = "isVideoWatched"
    }
}
