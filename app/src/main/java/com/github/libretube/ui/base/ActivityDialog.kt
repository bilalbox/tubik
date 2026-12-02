package com.github.libretube.ui.base

import android.os.Bundle

/** The dialogs that any activity may show. */
internal sealed interface ActivityDialog {
    data object Restart : ActivityDialog

    data object Tabs : ActivityDialog

    data class ErrorLog(val text: String) : ActivityDialog

    data class LinkChooser(val link: String) : ActivityDialog
}

private const val StateKind = "dialog_kind"
private const val StateText = "dialog_text"
private const val RESTART = "restart"
private const val TABS = "tabs"
private const val ERROR = "error"

/** What the Parent PIN allowed isn't kept. */
internal fun ActivityDialog.save(state: Bundle) {
    val kind =
        when (this) {
            ActivityDialog.Restart -> RESTART
            ActivityDialog.Tabs -> TABS
            is ActivityDialog.ErrorLog -> ERROR
            is ActivityDialog.LinkChooser -> return
        }
    state.putString(StateKind, kind)
    if (this is ActivityDialog.ErrorLog) state.putString(StateText, text)
}

internal fun restoreActivityDialog(state: Bundle): ActivityDialog? =
    when (state.getString(StateKind)) {
        RESTART -> ActivityDialog.Restart
        TABS -> ActivityDialog.Tabs
        ERROR -> ActivityDialog.ErrorLog(state.getString(StateText).orEmpty())
        else -> null
    }
