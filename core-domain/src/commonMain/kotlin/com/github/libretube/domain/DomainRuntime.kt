package com.github.libretube.domain

import com.github.libretube.api.obj.Playlist
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.constants.PreferenceKeys.SELECTED_FEED_FILTERS
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.enums.ContentFilter
import com.github.libretube.enums.PlaylistType

/**
 * Runtime hooks configured by the host application (`:app` on Android, or test/desktop hosts on
 * JVM) to supply database, settings, and playback queue adapters to `:core-domain`.
 */
object DomainRuntime {
    @Volatile
    var databaseProvider: () -> AppDatabase = {
        error("DomainRuntime.databaseProvider is not configured")
    }

    @Volatile
    var settingsProvider: () -> SettingsStore = {
        error("DomainRuntime.settingsProvider is not configured")
    }

    @Volatile var authSettingsProvider: () -> SettingsStore = { settingsProvider() }

    @Volatile
    var isWatchHistoryEnabled: () -> Boolean = {
        settings().getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)
    }

    @Volatile private var inMemoryRepeatMode: Int = 0

    @Volatile var repeatModeReader: () -> Int = { inMemoryRepeatMode }

    @Volatile
    var repeatModeWriter: (Int) -> Unit = { mode ->
        inMemoryRepeatMode = mode
    }

    @Volatile
    var playlistFetcher: suspend (String, PlaylistType) -> Playlist = { _, _ ->
        error("DomainRuntime.playlistFetcher is not configured")
    }

    @Volatile var playlistTypeResolver: (String) -> PlaylistType = { PlaylistType.PUBLIC }

    fun database(): AppDatabase = databaseProvider()

    fun settings(): SettingsStore = settingsProvider()

    fun authSettings(): SettingsStore = authSettingsProvider()
}

/** Reads whether [this] feed content filter is enabled in [settings]. */
fun ContentFilter.isEnabledIn(settings: SettingsStore): Boolean =
    name in enabledFiltersSet(settings)

private fun enabledFiltersSet(settings: SettingsStore): Set<String> {
    return try {
        settings.getStringSet(
            SELECTED_FEED_FILTERS,
            ContentFilter.entries.mapTo(mutableSetOf()) { it.name },
        )
    } catch (_: ClassCastException) {
        val raw = settings.getString(SELECTED_FEED_FILTERS, "")
        settings.remove(SELECTED_FEED_FILTERS)
        val migrated =
            raw.split(',')
                .filter { it.isNotEmpty() }
                .mapTo(mutableSetOf()) {
                    ContentFilter.entries[it.toInt()].name
                }
        settings.putStringSet(SELECTED_FEED_FILTERS, migrated)
        migrated
    }
}
