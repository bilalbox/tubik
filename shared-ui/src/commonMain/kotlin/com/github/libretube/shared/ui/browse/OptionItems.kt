package com.github.libretube.shared.ui.browse

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.addToPlaylist
import com.github.libretube.shared.ui.resources.add_to_queue
import com.github.libretube.shared.ui.resources.change_playlist_description
import com.github.libretube.shared.ui.resources.clonePlaylist
import com.github.libretube.shared.ui.resources.deletePlaylist
import com.github.libretube.shared.ui.resources.download
import com.github.libretube.shared.ui.resources.export_playlist
import com.github.libretube.shared.ui.resources.follow_series
import com.github.libretube.shared.ui.resources.ic_add_to_bookmark
import com.github.libretube.shared.ui.resources.ic_copy
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_description
import com.github.libretube.shared.ui.resources.ic_download
import com.github.libretube.shared.ui.resources.ic_edit
import com.github.libretube.shared.ui.resources.ic_export
import com.github.libretube.shared.ui.resources.ic_eye
import com.github.libretube.shared.ui.resources.ic_eye_crossed_out
import com.github.libretube.shared.ui.resources.ic_headphones
import com.github.libretube.shared.ui.resources.ic_playlist
import com.github.libretube.shared.ui.resources.ic_playlist_add
import com.github.libretube.shared.ui.resources.ic_queue
import com.github.libretube.shared.ui.resources.ic_remove_from_bookmark
import com.github.libretube.shared.ui.resources.ic_share
import com.github.libretube.shared.ui.resources.mark_as_unwatched
import com.github.libretube.shared.ui.resources.mark_as_watched
import com.github.libretube.shared.ui.resources.playOnBackground
import com.github.libretube.shared.ui.resources.play_next
import com.github.libretube.shared.ui.resources.renamePlaylist
import com.github.libretube.shared.ui.resources.share
import com.github.libretube.shared.ui.resources.unfollow_series

fun PlaylistOption.toSheetItem(onSelect: () -> Unit): SheetItem {
    val (title, icon) =
        when (this) {
            PlaylistOption.PLAY_ON_BACKGROUND ->
                Res.string.playOnBackground to Res.drawable.ic_headphones
            PlaylistOption.DOWNLOAD -> Res.string.download to Res.drawable.ic_download
            PlaylistOption.ADD_TO_QUEUE -> Res.string.add_to_queue to Res.drawable.ic_queue
            PlaylistOption.SHARE -> Res.string.share to Res.drawable.ic_share
            PlaylistOption.CLONE -> Res.string.clonePlaylist to Res.drawable.ic_copy
            PlaylistOption.FOLLOW -> Res.string.follow_series to Res.drawable.ic_add_to_bookmark
            PlaylistOption.UNFOLLOW ->
                Res.string.unfollow_series to Res.drawable.ic_remove_from_bookmark
            PlaylistOption.EXPORT -> Res.string.export_playlist to Res.drawable.ic_export
            PlaylistOption.RENAME -> Res.string.renamePlaylist to Res.drawable.ic_edit
            PlaylistOption.CHANGE_DESCRIPTION ->
                Res.string.change_playlist_description to Res.drawable.ic_description
            PlaylistOption.DELETE -> Res.string.deletePlaylist to Res.drawable.ic_delete
        }
    return SheetItem(title, icon, onSelect = onSelect)
}

fun VideoOption.toSheetItem(onSelect: () -> Unit): SheetItem {
    val (title, icon) =
        when (this) {
            VideoOption.PLAY_ON_BACKGROUND ->
                Res.string.playOnBackground to Res.drawable.ic_headphones
            VideoOption.PLAY_NEXT -> Res.string.play_next to Res.drawable.ic_playlist
            VideoOption.ADD_TO_QUEUE -> Res.string.add_to_queue to Res.drawable.ic_queue
            VideoOption.MARK_UNWATCHED ->
                Res.string.mark_as_unwatched to Res.drawable.ic_eye_crossed_out
            VideoOption.MARK_WATCHED -> Res.string.mark_as_watched to Res.drawable.ic_eye
            VideoOption.ADD_TO_PLAYLIST -> Res.string.addToPlaylist to Res.drawable.ic_playlist_add
            VideoOption.DOWNLOAD -> Res.string.download to Res.drawable.ic_download
            VideoOption.SHARE -> Res.string.share to Res.drawable.ic_share
        }
    return SheetItem(title, icon, onSelect = onSelect)
}
