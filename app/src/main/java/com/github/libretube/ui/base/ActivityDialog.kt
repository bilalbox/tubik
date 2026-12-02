package com.github.libretube.ui.base

import android.os.Bundle
import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.PlaylistType
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.shared.ui.dialogs.ShareTarget
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.dialogs.AppUpdateController

/** The dialogs that any activity may show. */
internal sealed interface ActivityDialog {
    data object Restart : ActivityDialog

    data object Tabs : ActivityDialog

    data class ErrorLog(val text: String) : ActivityDialog

    data class LinkChooser(val link: String) : ActivityDialog

    data class Playlist(val dialog: PlaylistDialog) : ActivityDialog

    /** @param seconds where a video is, or null to look it up in the watch history */
    data class Share(
        val target: ShareTarget,
        val title: String?,
        val preview: String? = null,
        val seconds: Long? = null,
    ) : ActivityDialog

    data class Download(val videoId: String) : ActivityDialog

    data class DownloadPlaylist(val id: String, val name: String, val type: PlaylistType) :
        ActivityDialog

    /** Not kept: the video asks again when it is shown again. */
    data class PlayOffline(
        val title: String,
        val details: List<String>,
        val onChoice: (offline: Boolean) -> Unit,
    ) : ActivityDialog

    data class Export(val videoId: String) : ActivityDialog

    /** Not kept, as it would have to check again. */
    data class Update(val controller: AppUpdateController) : ActivityDialog

    /**
     * What can be done with [video]. A sheet that was kept when the activity was recreated has no
     * [onWatchedChanged]: what is shown behind it is reloaded when it is shown again.
     */
    data class VideoOptions(
        val video: StreamItem,
        val playlistId: String? = null,
        val onWatchedChanged: (() -> Unit)? = null,
    ) : ActivityDialog
}

private const val StateKind = "dialog_kind"
private const val RESTART = "restart"
private const val TABS = "tabs"
private const val ERROR = "error"
private const val PLAYLIST = "playlist"
private const val SHARE = "share"
private const val DOWNLOAD = "download"
private const val PlaylistDownload = "download_playlist"
private const val SharePreview = 3
private const val ShareSeconds = 4
private const val EXPORT = "export"
private const val VideoOptionsKind = "video_options"
private const val StateArgs = "dialog_args"

/** What the Parent PIN allowed isn't kept. */
internal fun ActivityDialog.save(state: Bundle) {
    val (kind, args) = saved() ?: return
    state.putString(StateKind, kind)
    state.putStringArrayList(StateArgs, ArrayList(args))
}

/** The kind and the arguments in the order of the constructor, or null if it isn't kept. */
private fun ActivityDialog.saved(): Pair<String, List<String?>>? =
    when (this) {
        ActivityDialog.Restart -> RESTART to emptyList()
        ActivityDialog.Tabs -> TABS to emptyList()
        is ActivityDialog.ErrorLog -> ERROR to listOf(text)
        is ActivityDialog.Playlist -> PLAYLIST to dialog.save()
        is ActivityDialog.Share ->
            SHARE to listOf(target.type.name, target.id, title, preview, seconds?.toString())
        is ActivityDialog.Download -> DOWNLOAD to listOf(videoId)
        is ActivityDialog.DownloadPlaylist -> PlaylistDownload to listOf(id, name, type.name)
        is ActivityDialog.Export -> EXPORT to listOf(videoId)
        is ActivityDialog.VideoOptions ->
            VideoOptionsKind to
                listOf(JsonHelper.json.encodeToString(StreamItem.serializer(), video), playlistId)
        is ActivityDialog.LinkChooser,
        is ActivityDialog.PlayOffline,
        is ActivityDialog.Update -> null
    }

internal fun restoreActivityDialog(state: Bundle): ActivityDialog? {
    val args = state.getStringArrayList(StateArgs).orEmpty()
    return when (state.getString(StateKind)) {
        RESTART -> ActivityDialog.Restart
        TABS -> ActivityDialog.Tabs
        ERROR -> ActivityDialog.ErrorLog(args.firstOrNull().orEmpty())
        PLAYLIST -> restorePlaylistDialog(args.filterNotNull())?.let { ActivityDialog.Playlist(it) }
        SHARE ->
            ActivityDialog.Share(
                ShareTarget(ShareObjectType.valueOf(args[0]), args[1]),
                args[2],
                args[SharePreview],
                args[ShareSeconds]?.toLongOrNull(),
            )
        DOWNLOAD -> ActivityDialog.Download(args[0])
        PlaylistDownload ->
            ActivityDialog.DownloadPlaylist(args[0], args[1], PlaylistType.valueOf(args[2]))
        EXPORT -> ActivityDialog.Export(args[0])
        VideoOptionsKind ->
            ActivityDialog.VideoOptions(
                JsonHelper.json.decodeFromString(StreamItem.serializer(), args[0]!!),
                args[1],
            )
        else -> null
    }
}

/** In the order of their constructor. */
private fun PlaylistDialog.save(): List<String> =
    when (this) {
        is PlaylistDialog.Create -> listOf("create") + then?.save().orEmpty()
        is PlaylistDialog.Rename -> listOf("rename", id, name)
        is PlaylistDialog.Describe -> listOf("describe", id, description)
        is PlaylistDialog.Delete -> listOf("delete", id)
        is PlaylistDialog.AddTo ->
            listOf("add") +
                video
                    ?.let { JsonHelper.json.encodeToString(StreamItem.serializer(), it) }
                    .let { listOfNotNull(it) }
        is PlaylistDialog.ImportTemporary -> listOf("import", name) + videoIds
        is PlaylistDialog.Export -> listOf("export", id, name)
    }

private fun restorePlaylistDialog(saved: List<String>): PlaylistDialog? {
    val args = saved.drop(1)
    fun video() =
        args.firstOrNull()?.let { JsonHelper.json.decodeFromString(StreamItem.serializer(), it) }
    return when (saved.firstOrNull()) {
        "create" -> PlaylistDialog.Create(restorePlaylistDialog(args) as? PlaylistDialog.AddTo)
        "rename" -> PlaylistDialog.Rename(args[0], args[1])
        "describe" -> PlaylistDialog.Describe(args[0], args[1])
        "delete" -> PlaylistDialog.Delete(args[0])
        "add" -> PlaylistDialog.AddTo(video())
        "import" -> PlaylistDialog.ImportTemporary(args[0], args.drop(1))
        "export" -> PlaylistDialog.Export(args[0], args[1])
        else -> null
    }
}
