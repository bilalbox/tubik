package com.github.libretube.shared.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.Playlists
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.constants.WatchedRule
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.Series
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.SeriesSummary
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.unfollow
import com.github.libretube.shared.ui.browse.online
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The order of the user's playlists; [key] is the stored preference value. */
enum class PlaylistOrder(val key: String) {
    OLDEST("creation_date"),
    NEWEST("creation_date_reversed"),
    ALPHABETIC("alphabetic"),
    ALPHABETIC_REVERSED("alphabetic_reversed");

    /** Sorts [playlists] as the database returns them, oldest first. */
    fun sort(playlists: List<Playlists>): List<Playlists> =
        when (this) {
            OLDEST -> playlists
            NEWEST -> playlists.reversed()
            ALPHABETIC -> playlists.sortedBy { it.name?.lowercase() }
            ALPHABETIC_REVERSED -> playlists.sortedBy { it.name?.lowercase() }.reversed()
        }

    companion object {
        fun of(key: String): PlaylistOrder = entries.find { it.key == key } ?: OLDEST
    }
}

/** @property isFollowed false once unfollowed here, so that it can be followed again by mistake */
data class SeriesRow(
    val series: Series,
    val summary: SeriesSummary?,
    val isFollowed: Boolean = true,
)

data class LibraryState(
    val isLoading: Boolean = true,
    val failed: Boolean = false,
    val playlists: List<Playlists> = emptyList(),
    val series: List<SeriesRow> = emptyList(),
)

/** Where the Library gets its content; only what the Allowlist lets the user see. */
class LibrarySource(
    private val userData: UserDataRepository,
    private val series: SeriesRepository,
) {
    suspend fun playlists(): List<Playlists> = userData.getPlaylists()

    suspend fun series(): List<SeriesRow> {
        val visible = userData.getSeriesList()
        val summaries = attempt {
            series.summaries(userData::getWatchPositions, WatchedRule::isVideoWatched)
        }
        return visible.map { SeriesRow(it, summaries?.get(it.playlistId)) }
    }

    suspend fun setFollowed(series: Series, followed: Boolean) {
        if (followed) online { this.series.follow(series) }
        else this.series.unfollow(series.playlistId)
    }
}

class LibraryController(
    private val scope: CoroutineScope,
    private val source: LibrarySource,
    private val settings: SettingsStore,
    private val isAllowlistOn: () -> Boolean,
) {
    var state by mutableStateOf(LibraryState())
        private set

    var order by
        mutableStateOf(
            PlaylistOrder.of(
                settings.getString(PreferenceKeys.PLAYLISTS_ORDER, PlaylistOrder.OLDEST.key),
            ),
        )
        private set

    private var loadJob: Job? = null
    private var loadedWithAllowlist: Boolean? = null

    /** Call whenever the screen is shown again: the Allowlist or any playlist may have changed. */
    fun reload() {
        val allowlist = isAllowlistOn()
        // never show what was loaded without the Allowlist while it is on
        val previous = if (loadedWithAllowlist == allowlist) state else LibraryState()
        loadJob?.cancel()
        state = previous.copy(isLoading = true)
        loadJob = scope.launch {
            val playlists = attempt { source.playlists() }
            val series = attempt { source.series() }
            state =
                LibraryState(
                    isLoading = false,
                    failed = playlists == null || series == null,
                    playlists = playlists?.let(order::sort) ?: previous.playlists,
                    series = series ?: previous.series,
                )
            loadedWithAllowlist = allowlist
        }
    }

    fun changeOrder(order: PlaylistOrder) {
        this.order = order
        settings.putString(PreferenceKeys.PLAYLISTS_ORDER, order.key)
        reload()
    }

    /** Unfollowed Series stay in the list until the next reload, so this can be undone. */
    fun toggleFollowed(row: SeriesRow) {
        val followed = !row.isFollowed
        state =
            state.copy(
                series =
                    state.series.map {
                        if (it.series.playlistId == row.series.playlistId) {
                            it.copy(isFollowed = followed)
                        } else {
                            it
                        }
                    },
            )
        scope.launch { attempt { source.setFollowed(row.series, followed) } }
    }
}

/** The result of [block], or null if it failed. */
internal suspend fun <T> attempt(block: suspend () -> T): T? = runCatching {
    block()
}
    .onFailure { if (it is CancellationException) throw it }
    .getOrNull()
