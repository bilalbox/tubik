package com.github.libretube.shared.ui.navigation

/** What Back does. Sheets and dialogs are windows of their own and handle it before this. */
enum class BackAction {
    LEAVE_FULLSCREEN,
    MINIMIZE_PLAYER,
    END_TYPING,
    CLOSE_DOWNLOADED_PLAYLIST,
    GO_BACK,
    LEAVE_APP,
}

/** What is open, of which Back closes the topmost. */
data class OpenLayers(
    val isFullscreen: Boolean = false,
    val isPlayerMaximized: Boolean = false,
    val isTyping: Boolean = false,
    val hasOpenDownloadedPlaylist: Boolean = false,
    val canGoBack: Boolean = false,
) {
    val backAction: BackAction
        get() =
            when {
                isFullscreen -> BackAction.LEAVE_FULLSCREEN
                isPlayerMaximized -> BackAction.MINIMIZE_PLAYER
                isTyping -> BackAction.END_TYPING
                hasOpenDownloadedPlaylist -> BackAction.CLOSE_DOWNLOADED_PLAYLIST
                canGoBack -> BackAction.GO_BACK
                else -> BackAction.LEAVE_APP
            }
}
