package com.github.libretube.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ListAdapter
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.databinding.VideoRowBinding
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.ui.adapters.callbacks.DiffUtilItemCallback
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.extensions.bindAsync
import com.github.libretube.ui.extensions.cancelBindAsync
import com.github.libretube.ui.extensions.setFormattedDuration
import com.github.libretube.ui.extensions.setWatchProgressLength
import com.github.libretube.ui.sheets.VideoOptionsBottomSheet
import com.github.libretube.ui.sheets.VideoOptionsBottomSheet.Companion.VIDEO_OPTIONS_SHEET_REQUEST_KEY
import com.github.libretube.ui.viewholders.PlaylistViewHolder
import com.github.libretube.util.TextUtils

data class PlaylistItem(
    val item: StreamItem,
    /** The original index of the playlist item before sorting the feed. */
    val originalPlaylistIndex: Int,
)

class PlaylistAdapter(
    private val playlistId: String,
    private val onVideoClick: (StreamItem) -> Unit,
) :
    ListAdapter<PlaylistItem, PlaylistViewHolder>(
        DiffUtilItemCallback(
            // the index is not relevant for whether the playlist videos are the same
            // hence only compare the videos themselves
            areItemsTheSame = { a, b -> a.item == b.item },
            areContentsTheSame = { a, b -> a.item == b.item },
        ),
    ) {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PlaylistViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        val binding = VideoRowBinding.inflate(layoutInflater, parent, false)
        return PlaylistViewHolder(binding)
    }

    override fun onViewRecycled(holder: PlaylistViewHolder) {
        holder.binding.watchProgress.cancelBindAsync()
        holder.binding.downloadBadge.cancelBindAsync()
    }

    override fun onBindViewHolder(holder: PlaylistViewHolder, position: Int) {
        val (streamItem, _) = getItem(position)!!
        val videoId = streamItem.url!!.toID()

        holder.binding.apply {
            videoTitle.text = streamItem.title
            videoInfo.text =
                TextUtils.formatViewsString(
                    root.context,
                    streamItem.views ?: -1,
                    streamItem.uploaded,
                )
            videoInfo.maxLines = 2

            // piped does not load channel avatars for playlist views
            channelImageContainer.isGone = true
            channelName.text = streamItem.uploaderName

            ImageHelper.loadImage(streamItem.thumbnail, thumbnail)
            thumbnailDuration.setFormattedDuration(
                streamItem.duration ?: -1,
                streamItem.isShort,
                streamItem.uploaded,
            )

            root.setOnClickListener {
                onVideoClick(streamItem)
            }

            val activity = (root.context as BaseActivity)
            val fragmentManager = activity.supportFragmentManager
            root.setOnLongClickListener {
                fragmentManager.setFragmentResultListener(
                    VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                    activity,
                ) { _, _ ->
                    notifyItemChanged(position)
                }
                VideoOptionsBottomSheet()
                    .apply {
                        arguments =
                            legacyBundleOf(
                                com.github.libretube.extensions.jsonArg(
                                    IntentData.streamItem,
                                    streamItem,
                                ),
                                IntentData.playlistId to playlistId,
                            )
                    }
                    .show(fragmentManager, VideoOptionsBottomSheet::class.java.name)
                true
            }

            if (!streamItem.uploaderUrl.isNullOrBlank()) {
                channelContainer.setOnClickListener {
                    NavigationHelper.navigateChannel(root.context, streamItem.uploaderUrl)
                }
            }

            watchProgress.setWatchProgressLength(videoId, streamItem.duration ?: 0L)

            downloadBadge.isVisible = false
            downloadBadge.bindAsync(
                load = { DatabaseHolder.Database.downloadDao().exists(videoId) },
            ) {
                downloadBadge.isVisible = it
            }
        }
    }
}
