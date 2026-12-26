package com.github.libretube.domain.backup

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.Subscription
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.data.backup.BackupSerializer
import com.github.libretube.data.backup.ImportParser
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.ImportFormat
import com.github.libretube.enums.PlaylistType
import com.github.libretube.repo.UserDataRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Typed outcome returned by import operations in [UserDataTransfer]. */
sealed interface TransferOutcome {
    data class Imported(val count: Int) : TransferOutcome

    data object Empty : TransferOutcome

    data class UnsupportedFormat(val cause: IllegalArgumentException) : TransferOutcome
}

/**
 * Deep module owning all seven backup, restore, import, and export workflows across Android and
 * Desktop. Platform shells stay thin file-I/O adapters mapping [TransferOutcome] to UI copy.
 *
 * Playlist export always reads through [userData] / [MediaServiceRepository] so the **Allowlist**
 * filters non-Allowed Channel items identically on every platform, and playlist import always
 * routes through [UserDataRepository.importPlaylists] so channel metadata is preserved.
 */
class UserDataTransfer(
    private val settings: SettingsStore,
    private val database: () -> AppDatabase = DomainRuntime::database,
    private val userData: () -> UserDataRepository = { UserDataRepository.instance },
    private val readSubscriptions: suspend () -> List<Subscription> =
        SubscriptionHelper::getSubscriptions,
    private val writeSubscriptions: suspend (List<String>) -> Unit =
        SubscriptionHelper::importSubscriptions,
    private val readPublicPlaylist: suspend (String) -> Playlist = { id ->
        MediaServiceRepository.instance.getPlaylist(id)
    },
    private val writeWatchHistory: suspend (List<WatchHistoryItem>) -> Unit = { items ->
        database().watchHistoryDao().insertAll(items)
    },
) {
    suspend fun createBackup(sections: Set<BackupSection>): String {
        val backup = BackupSerializer.createBackup(database(), settings, sections)
        return BackupSerializer.encode(backup)
    }

    suspend fun restoreBackup(json: String) {
        val backup = BackupSerializer.decode(json)
        BackupSerializer.restoreBackup(database(), settings, backup)
    }

    suspend fun exportSubscriptions(format: ImportFormat): String =
        ImportParser.formatSubscriptions(readSubscriptions(), format)

    suspend fun importSubscriptions(content: String, format: ImportFormat): TransferOutcome {
        val channelIds =
            try {
                ImportParser.parseSubscriptions(content, format)
            } catch (e: IllegalArgumentException) {
                return TransferOutcome.UnsupportedFormat(e)
            }
        return if (channelIds.isEmpty()) {
            TransferOutcome.Empty
        } else {
            writeSubscriptions(channelIds)
            TransferOutcome.Imported(channelIds.size)
        }
    }

    suspend fun exportPlaylists(
        format: ImportFormat,
        selectedPlaylistIds: List<String>? = null,
    ): String {
        val repo = userData()
        val ids = selectedPlaylistIds ?: repo.getPlaylists().mapNotNull { it.id }
        val playlists = coroutineScope {
            ids.map { id ->
                    async {
                        if (playlistTypeFor(id) == PlaylistType.PUBLIC) {
                            readPublicPlaylist(id)
                        } else {
                            repo.getPlaylist(id)
                        }
                    }
                }
                .map { it.await() }
        }
        return ImportParser.formatPlaylists(playlists, format)
    }

    suspend fun importPlaylists(
        content: String,
        format: ImportFormat,
        fallbackName: String,
        extractVideoId: (String) -> String?,
    ): TransferOutcome {
        val imported =
            try {
                ImportParser.parsePlaylists(
                    content = content,
                    format = format,
                    fallbackName = fallbackName,
                    extractVideoIdFromUrl = extractVideoId,
                )
            } catch (e: IllegalArgumentException) {
                return TransferOutcome.UnsupportedFormat(e)
            }
        return if (imported.isEmpty()) {
            TransferOutcome.Empty
        } else {
            userData().importPlaylists(imported)
            TransferOutcome.Imported(imported.size)
        }
    }

    suspend fun importWatchHistory(content: String, format: ImportFormat): TransferOutcome {
        val items =
            try {
                ImportParser.parseWatchHistory(content, format)
            } catch (e: IllegalArgumentException) {
                return TransferOutcome.UnsupportedFormat(e)
            }
        writeWatchHistory(items)
        return if (items.isEmpty()) {
            TransferOutcome.Empty
        } else {
            TransferOutcome.Imported(items.size)
        }
    }

    companion object {
        private val csvPlaylistNameRegex = Regex("""(.*)-(\w+)\.csv""")
        private const val YOUTUBE_PLAYLIST_ID_LENGTH = 34

        fun playlistTypeFor(playlistId: String): PlaylistType =
            if (playlistId.startsWith("PL") && playlistId.length == YOUTUBE_PLAYLIST_ID_LENGTH) {
                PlaylistType.PUBLIC
            } else {
                PlaylistType.PRIVATE
            }

        fun extractYouTubeCsvPlaylistName(fileName: String?): String? =
            csvPlaylistNameRegex.find(fileName.orEmpty())?.groupValues?.getOrNull(1)
                ?: fileName?.removeSuffix(".csv")

        fun defaultExportFileName(
            baseName: String,
            format: ImportFormat?,
            includeTimestamp: Boolean,
            timestamp: String,
        ): String {
            val ext = format?.fileExtension ?: "json"
            val suffix = if (includeTimestamp) "-$timestamp" else ""
            return "$baseName$suffix.$ext"
        }
    }
}
