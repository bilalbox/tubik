package com.github.libretube.ui.base

import android.os.Bundle
import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.playlist.PlaylistDialog

/** The dialogs that any activity may show. */
internal sealed interface ActivityDialog {
    data object Restart : ActivityDialog

    data object Tabs : ActivityDialog

    data class ErrorLog(val text: String) : ActivityDialog

    data class LinkChooser(val link: String) : ActivityDialog

    data class Playlist(val dialog: PlaylistDialog) : ActivityDialog
}

private const val StateKind = "dialog_kind"
private const val StateText = "dialog_text"
private const val RESTART = "restart"
private const val TABS = "tabs"
private const val ERROR = "error"
private const val PLAYLIST = "playlist"
private const val StateArgs = "dialog_args"

/** What the Parent PIN allowed isn't kept. */
internal fun ActivityDialog.save(state: Bundle) {
    val kind =
        when (this) {
            ActivityDialog.Restart -> RESTART
            ActivityDialog.Tabs -> TABS
            is ActivityDialog.ErrorLog -> ERROR
            is ActivityDialog.LinkChooser -> return
            is ActivityDialog.Playlist -> PLAYLIST
        }
    state.putString(StateKind, kind)
    if (this is ActivityDialog.ErrorLog) state.putString(StateText, text)
    if (this is ActivityDialog.Playlist)
        state.putStringArrayList(StateArgs, ArrayList(dialog.save()))
}

internal fun restoreActivityDialog(state: Bundle): ActivityDialog? =
    when (state.getString(StateKind)) {
        RESTART -> ActivityDialog.Restart
        TABS -> ActivityDialog.Tabs
        ERROR -> ActivityDialog.ErrorLog(state.getString(StateText).orEmpty())
        PLAYLIST ->
            state.getStringArrayList(StateArgs)?.let(::restorePlaylistDialog)?.let {
                ActivityDialog.Playlist(it)
            }
        else -> null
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
