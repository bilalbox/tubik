package com.github.libretube.shared.ui.history

/** Where the Watch History leads to. */
interface WatchHistoryHost {
    fun open(row: HistoryRow)

    fun openChannel(row: HistoryRow)

    fun showOptions(row: HistoryRow)

    /** Plays all [rows], which are the newest first, from the oldest to the newest. */
    fun playAll(rows: List<HistoryRow>)

    fun formatDate(epochMillis: Long): String
}
