package com.github.libretube.ui.browse

import android.os.Bundle
import com.github.libretube.constants.IntentData
import com.github.libretube.shared.ui.app.PlaylistEdit
import com.github.libretube.shared.ui.app.SavedBrowse

internal fun Bundle.toPlaylistEdit() =
    PlaylistEdit(
        getString(IntentData.playlistId),
        getBoolean(IntentData.playlistTask),
        getString(IntentData.playlistName),
        getString(IntentData.playlistDescription),
    )

internal fun SavedBrowse.toBundle() =
    Bundle().apply {
        putBoolean(Keys.LANDING, isLanding)
        putStringArray(Keys.SEARCH, search.toTypedArray())
        putStringArray(Keys.SETTINGS, settings.toTypedArray())
        putInt(Keys.LINES, lines.size)
        lines.forEachIndexed { i, line -> putStringArray("$i", line.toTypedArray()) }
    }

internal fun Bundle.toSavedBrowse() =
    SavedBrowse(
        getBoolean(Keys.LANDING),
        getStringArray(Keys.SEARCH).orEmpty().toList(),
        List(getInt(Keys.LINES)) { getStringArray("$it").orEmpty().toList() },
        getStringArray(Keys.SETTINGS).orEmpty().toList(),
    )

private object Keys {
    const val LANDING = "landing"
    const val SEARCH = "search"
    const val LINES = "lines"
    const val SETTINGS = "settings"
}
