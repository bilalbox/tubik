package com.github.libretube.ui.adapters

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ListAdapter
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.databinding.PlaylistsRowBinding
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.SeriesSummary
import com.github.libretube.ui.adapters.callbacks.DiffUtilItemCallback
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.sheets.PlaylistOptionsBottomSheet
import com.github.libretube.ui.viewholders.SeriesViewHolder
import java.text.NumberFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SeriesAdapter :
    ListAdapter<Series, SeriesViewHolder>(
        DiffUtilItemCallback(
            areItemsTheSame = { oldItem, newItem -> oldItem.playlistId == newItem.playlistId },
        ),
    ) {
    /** Unwatched counts and new-episode dots by Series ID. */
    @SuppressLint("NotifyDataSetChanged")
    var summaries: Map<String, SeriesSummary> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SeriesViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        return SeriesViewHolder(
            PlaylistsRowBinding.inflate(layoutInflater, parent, false),
        )
    }

    private fun showPlaylistOptions(context: Context, bookmark: Series) {
        val sheet = PlaylistOptionsBottomSheet()
        sheet.arguments =
            legacyBundleOf(
                IntentData.playlistId to bookmark.playlistId,
                IntentData.playlistName to bookmark.playlistName,
                IntentData.playlistType to PlaylistType.PUBLIC,
                IntentData.playlistThumbnail to bookmark.thumbnailUrl,
            )
        sheet.show(
            (context as BaseActivity).supportFragmentManager,
        )
    }

    override fun onBindViewHolder(holder: SeriesViewHolder, position: Int) {
        val bookmark = getItem(holder.bindingAdapterPosition)

        with(holder.binding) {
            var isBookmarked = true

            ImageHelper.loadImage(bookmark.thumbnailUrl, playlistThumbnail)
            playlistTitle.text = bookmark.playlistName
            val summary = summaries[bookmark.playlistId]
            playlistDescription.text =
                listOfNotNull(
                        bookmark.uploader,
                        summary
                            ?.unwatched
                            ?.takeIf { it > 0 }
                            ?.let {
                                root.context.resources.getQuantityString(
                                    R.plurals.series_unwatched_count,
                                    it,
                                    it,
                                )
                            },
                    )
                    .joinToString(" · ")
            videoCount.text = NumberFormat.getIntegerInstance().format(bookmark.videos)
            newEpisodeDot.isVisible = summary?.hasNewEpisode == true

            bookmarkPlaylist.setOnClickListener {
                isBookmarked = !isBookmarked
                bookmarkPlaylist.setImageResource(
                    if (isBookmarked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_outlined,
                )
                CoroutineScope(Dispatchers.IO).launch {
                    if (!isBookmarked) {
                        SeriesRepository.instance.store.delete(bookmark.playlistId)
                    } else {
                        SeriesRepository.instance.follow(bookmark)
                    }
                }
            }
            bookmarkPlaylist.isVisible = true

            root.setOnClickListener {
                NavigationHelper.navigatePlaylist(
                    root.context,
                    bookmark.playlistId,
                    PlaylistType.PUBLIC,
                )
            }

            root.setOnLongClickListener {
                showPlaylistOptions(root.context, bookmark)
                true
            }
        }
    }
}
