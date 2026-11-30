package com.github.libretube.shared.ui.feed

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.extensions.toID
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.WatchStateSnapshot
import com.github.libretube.repo.WatchStateStore
import com.github.libretube.repo.markWatchedWithUndo
import com.github.libretube.repo.undoMarkWatched
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class FeedRow(val item: StreamItem, val positionMillis: Long?) {
    val videoId: String
        get() = item.url.orEmpty().toID()
}

/**
 * @property caughtUpIndex where everything older was already seen, or null
 * @property isLoaded false until the first feed has been filtered
 */
data class FeedRows(
    val rows: List<FeedRow> = emptyList(),
    val caughtUpIndex: Int? = null,
    val hasUngrouped: Boolean = false,
    val isLoaded: Boolean = false,
)

/** What the feed is filtered with; only what the Allowlist lets the user see gets through. */
class FeedSource(
    private val userData: UserDataRepository,
    private val accessControl: AccessControl,
    private val watchState: WatchStateStore,
) {
    val isAllowlistOn: Boolean
        get() = accessControl.policy.allowlistEnabled

    suspend fun allowed(feed: List<StreamItem>): List<StreamItem> =
        accessControl.snapshot().filterStreamItems(feed)

    suspend fun positions(feed: List<StreamItem>): Map<String, Long> = attempt {
        userData.getWatchPositions(feed.map { it.url.orEmpty().toID() })
    }
        .orEmpty()

    suspend fun markWatched(row: FeedRow): WatchStateSnapshot =
        watchState.markWatchedWithUndo(row.item, row.videoId)

    suspend fun undo(snapshot: WatchStateSnapshot) = watchState.undoMarkWatched(snapshot)
}

/** Decides what of the loaded feed is shown, as videos or as Episodes. */
class FeedController(
    private val scope: CoroutineScope,
    private val source: FeedSource,
    private val settings: SettingsStore,
) {
    var choices by mutableStateOf(FeedChoices.read(settings))
        private set

    var groups by mutableStateOf(FeedGroups())
        private set

    var shown by mutableStateOf(FeedRows())
        private set

    /** Increases whenever the list has to be shown from its start. */
    var restarts by mutableIntStateOf(0)
        private set

    /** The episode that was just marked as watched and can be brought back. */
    var undoable by mutableStateOf<WatchStateSnapshot?>(null)
        private set

    private var feed: List<StreamItem>? = null
    private var seenUntil = 0L
    private var job: Job? = null
    private var restartPending = false
    private var shownWithAllowlist: Boolean? = null

    /** Marked as watched a moment ago, perhaps not stored yet. */
    private var justWatched = emptySet<String>()

    /** @param seenUntil the upload time of the newest video the user had seen before */
    fun onFeed(feed: List<StreamItem>, seenUntil: Long) {
        if (feed === this.feed) return
        val isFirst = this.feed == null
        this.feed = feed
        this.seenUntil = seenUntil
        update(restart = !isFirst)
    }

    fun onGroups(groups: FeedGroups) {
        // a selected group stays selected wherever it was moved to
        val selected = this.groups.groups.getOrNull(choices.group)
        this.groups = groups
        val moved = groups.groups.indexOfFirst { it.name == selected?.name }
        val valid =
            if (selected == null) groups.valid(choices.group)
            else if (moved >= 0) moved else FeedGroups.ALL
        if (valid != choices.group) change(choices.copy(group = valid)) else update()
    }

    /** Call whenever the screen is shown again: the Allowlist or watch states may have changed. */
    fun onShown() = update()

    fun change(choices: FeedChoices) {
        val restart =
            choices.episodes != this.choices.episodes ||
                choices.seriesOnly != this.choices.seriesOnly ||
                choices.group != this.choices.group
        this.choices = choices
        choices.store(settings)
        update(restart)
    }

    private fun update(restart: Boolean = false) {
        val allowlist = source.isAllowlistOn
        // never show what was selected without the Allowlist while it is on
        if (shownWithAllowlist != allowlist) shown = FeedRows()
        shownWithAllowlist = allowlist
        val feed = feed ?: return
        restartPending = restartPending || restart
        job?.cancel()
        job = scope.launch {
            // on failure nothing is shown rather than too much
            shown = attempt { selection().select(feed, choices) } ?: FeedRows(isLoaded = true)
            if (restartPending) restarts++
            restartPending = false
        }
    }

    fun markWatched(row: FeedRow) {
        justWatched = justWatched + row.videoId
        shown = shown.copy(rows = shown.rows - row)
        scope.launch {
            undoable = attempt { source.markWatched(row) }
            // from here on the stored position tells
            justWatched = justWatched - row.videoId
            update()
        }
    }

    fun undo() {
        val snapshot = undoable ?: return
        undoable = null
        scope.launch {
            attempt { source.undo(snapshot) }
            update()
        }
    }

    fun onUndoDismissed(snapshot: WatchStateSnapshot) {
        if (undoable == snapshot) undoable = null
    }

    /** The videos of [group] in the chosen order, to be played one after the other. */
    suspend fun queueOf(group: Int): List<StreamItem> =
        selection().select(feed.orEmpty(), choices.copy(group = group, episodes = false)).rows.map {
            it.item
        }

    private fun selection() = FeedSelection(source, groups, justWatched, seenUntil)
}
