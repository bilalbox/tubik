package com.github.libretube.data.backup

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.github.libretube.api.JsonHelper
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.constants.YouTubeUrls
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.obj.BackupFile
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.obj.PreferenceItem
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

enum class BackupSection {
    WATCH_HISTORY,
    WATCH_POSITIONS,
    SEARCH_HISTORY,
    LOCAL_SUBSCRIPTIONS,
    SERIES,
    LOCAL_PLAYLISTS,
    SUBSCRIPTION_GROUPS,
    PREFERENCES,
}

object BackupSerializer {
    fun encode(backupFile: BackupFile): String = JsonHelper.json.encodeToString(backupFile)

    fun decode(json: String): BackupFile = JsonHelper.json.decodeFromString(json)

    fun exportPreferences(settings: SettingsStore): List<PreferenceItem> =
        settings.getAll().map { (key, value) ->
            val jsonValue =
                when (value) {
                    is Number -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    is String -> JsonPrimitive(value)
                    is Set<*> -> JsonPrimitive(value.joinToString(","))
                    else -> JsonNull
                }
            PreferenceItem(key, jsonValue)
        }

    fun restorePreferences(settings: SettingsStore, preferences: List<PreferenceItem>?) {
        if (preferences == null) return
        val restored = linkedMapOf<String, Any?>()
        for ((key, jsonValue) in preferences) {
            if (key == null) continue
            val value: Any? = decodePreferenceValue(key, jsonValue)
            if (value != null) {
                restored[key] = value
            }
        }
        settings.putAll(restored, clearFirst = true)
    }

    private fun decodePreferenceValue(key: String, jsonValue: JsonPrimitive): Any? {
        if (jsonValue.isString) {
            val text = jsonValue.content
            return if (key == PreferenceKeys.SELECTED_FEED_FILTERS) {
                text.split(",").toSet()
            } else {
                text
            }
        }
        val raw: Any? =
            jsonValue.booleanOrNull
                ?: jsonValue.intOrNull
                ?: jsonValue.longOrNull
                ?: jsonValue.floatOrNull
        return when (raw) {
            is Int ->
                if (key == PreferenceKeys.START_FRAGMENT || "_color" in key) {
                    raw
                } else {
                    raw.toLong()
                }
            else -> raw
        }
    }

    suspend fun createBackup(
        database: AppDatabase,
        settings: SettingsStore,
        sections: Set<BackupSection> = BackupSection.entries.toSet(),
    ): BackupFile {
        val backup = BackupFile()
        if (BackupSection.WATCH_HISTORY in sections) {
            backup.watchHistory = database.watchHistoryDao().getAll()
        }
        if (BackupSection.WATCH_POSITIONS in sections) {
            backup.watchPositions = database.watchPositionDao().getAll()
        }
        if (BackupSection.SEARCH_HISTORY in sections) {
            backup.searchHistory = database.searchHistoryDao().getAll()
        }
        if (BackupSection.LOCAL_SUBSCRIPTIONS in sections) {
            backup.subscriptions = database.localSubscriptionDao().getAll()
        }
        if (BackupSection.SERIES in sections) {
            backup.playlistBookmarks = database.seriesDao().getAll()
            backup.seriesVideos = database.seriesVideoDao().getAll()
        }
        if (BackupSection.LOCAL_PLAYLISTS in sections) {
            val localPlaylists = database.localPlaylistsDao().getAll()
            backup.localPlaylists = localPlaylists
            backup.playlists = localPlaylists.map { (playlist, playlistVideos) ->
                val videos = playlistVideos.map { item ->
                    "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/watch?v=${item.videoId}"
                }
                PipedImportPlaylist(playlist.name, "playlist", "private", videos)
            }
        }
        if (BackupSection.SUBSCRIPTION_GROUPS in sections) {
            backup.groups = database.subscriptionGroupsDao().getAll()
        }
        if (BackupSection.PREFERENCES in sections) {
            backup.preferences = exportPreferences(settings)
        }
        return backup
    }

    /** Restores everything or, if a table can't be written, nothing. */
    suspend fun restoreBackup(
        database: AppDatabase,
        settings: SettingsStore,
        backupFile: BackupFile,
    ) {
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction { restoreTables(database, backupFile) }
        }
        restorePreferences(settings, backupFile.preferences)
    }

    private suspend fun restoreTables(database: AppDatabase, backupFile: BackupFile) {
        database.watchHistoryDao().insertAll(backupFile.watchHistory.orEmpty())
        database.searchHistoryDao().insertAll(backupFile.searchHistory.orEmpty())
        database.watchPositionDao().insertAll(backupFile.watchPositions.orEmpty())
        database.localSubscriptionDao().insertAll(backupFile.subscriptions.orEmpty())
        database.seriesDao().insertAll(backupFile.playlistBookmarks.orEmpty())
        // Older backups without Series videos restore Series without a baseline.
        database.seriesVideoDao().insertAll(backupFile.seriesVideos.orEmpty())
        database.subscriptionGroupsDao().insertAll(backupFile.groups.orEmpty())

        backupFile.localPlaylists?.forEach { localPlaylist ->
            val playlistId =
                database.localPlaylistsDao().createPlaylist(localPlaylist.playlist.copy(id = 0))
            localPlaylist.videos.forEach { playlistItem ->
                playlistItem.playlistId = playlistId.toInt()
                database.localPlaylistsDao().addPlaylistVideo(playlistItem.copy(id = 0))
            }
        }
    }
}
