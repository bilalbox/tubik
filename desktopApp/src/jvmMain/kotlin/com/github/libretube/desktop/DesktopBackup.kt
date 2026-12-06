package com.github.libretube.desktop

import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.backup.BackupSerializer
import com.github.libretube.data.backup.ImportParser
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.shared.ui.settings.BackupAction
import com.github.libretube.shared.ui.settings.BackupRequest
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles desktop Backup/Restore and subscription/playlist/history import-export via [FileDialog].
 */
internal class DesktopBackup(
    private val settings: SettingsStore,
    private val database: () -> AppDatabase,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val ui: CoroutineDispatcher = Dispatchers.Main,
    private val onAppearanceChanged: () -> Unit = {},
) {
    suspend fun execute(request: BackupRequest): String =
        when (request.action) {
            BackupAction.BACKUP -> exportBackup(request)
            BackupAction.RESTORE -> restoreBackup()
            BackupAction.EXPORT_SUBSCRIPTIONS -> exportSubscriptions(request)
            BackupAction.IMPORT_SUBSCRIPTIONS -> importSubscriptions(request)
            BackupAction.EXPORT_PLAYLISTS -> exportPlaylists(request)
            BackupAction.IMPORT_PLAYLISTS -> importPlaylists(request)
            BackupAction.IMPORT_WATCH_HISTORY -> importWatchHistory(request)
        }

    private suspend fun exportBackup(request: BackupRequest): String {
        val file =
            pickFile(save = true, title = "Save Backup", defaultName = defaultFileName(request))
                ?: return CANCELLED
        val json =
            withContext(io) {
                val backup = BackupSerializer.createBackup(database(), settings, request.sections)
                BackupSerializer.encode(backup)
            }
        withContext(io) { file.writeText(json) }
        return "Backup saved to ${file.name}"
    }

    private suspend fun restoreBackup(): String {
        val file = pickFile(save = false, title = "Restore Backup") ?: return CANCELLED
        withContext(io) {
            val backup = BackupSerializer.decode(file.readText())
            BackupSerializer.restoreBackup(database(), settings, backup)
        }
        onAppearanceChanged()
        return "Backup restored from ${file.name}"
    }

    private suspend fun exportSubscriptions(request: BackupRequest): String {
        val format = request.format ?: error("Export format is required")
        val file =
            pickFile(
                save = true,
                title = "Export Subscriptions",
                defaultName = defaultFileName(request),
            ) ?: return CANCELLED
        val text =
            withContext(io) {
                val subs = SubscriptionHelper.getSubscriptions()
                ImportParser.formatSubscriptions(subs, format)
            }
        withContext(io) { file.writeText(text) }
        return "Subscriptions exported to ${file.name}"
    }

    private suspend fun importSubscriptions(request: BackupRequest): String {
        val format = request.format ?: error("Import format is required")
        val file = pickFile(save = false, title = "Import Subscriptions") ?: return CANCELLED
        val count =
            withContext(io) {
                val ids = ImportParser.parseSubscriptions(file.readText(), format)
                SubscriptionHelper.importSubscriptions(ids)
                ids.size
            }
        return "Imported $count subscriptions"
    }

    private suspend fun exportPlaylists(request: BackupRequest): String {
        val format = request.format ?: error("Export format is required")
        val file =
            pickFile(
                save = true,
                title = "Export Playlists",
                defaultName = defaultFileName(request),
            ) ?: return CANCELLED
        val text =
            withContext(io) {
                val playlists =
                    database().localPlaylistsDao().getAll().map { (playlist, videos) ->
                        Playlist(
                            name = playlist.name,
                            description = playlist.description,
                            relatedStreams =
                                videos.map { v -> StreamItem(url = v.videoId, title = v.title) },
                        )
                    }
                ImportParser.formatPlaylists(playlists, format)
            }
        withContext(io) { file.writeText(text) }
        return "Playlists exported to ${file.name}"
    }

    private suspend fun importPlaylists(request: BackupRequest): String {
        val format = request.format ?: error("Import format is required")
        val file = pickFile(save = false, title = "Import Playlists") ?: return CANCELLED
        val count =
            withContext(io) {
                val imported =
                    ImportParser.parsePlaylists(
                        content = file.readText(),
                        format = format,
                        fallbackName = file.nameWithoutExtension.ifBlank { "Imported playlist" },
                        extractVideoIdFromUrl = ::youtubeVideoId,
                    )
                val dao = database().localPlaylistsDao()
                imported.forEach { playlist ->
                    val name = playlist.name?.takeIf { it.isNotBlank() } ?: "Imported playlist"
                    val playlistId = dao.createPlaylist(LocalPlaylist(name = name)).toInt()
                    playlist.videos.forEach { videoId ->
                        dao.addPlaylistVideo(
                            LocalPlaylistItem(playlistId = playlistId, videoId = videoId),
                        )
                    }
                }
                imported.size
            }
        return "Imported $count playlists"
    }

    private suspend fun importWatchHistory(request: BackupRequest): String {
        val format = request.format ?: error("Import format is required")
        val file = pickFile(save = false, title = "Import Watch History") ?: return CANCELLED
        val count =
            withContext(io) {
                val items = ImportParser.parseWatchHistory(file.readText(), format)
                database().watchHistoryDao().insertAll(items)
                items.size
            }
        return "Imported $count watch history items"
    }

    private suspend fun pickFile(
        save: Boolean,
        title: String,
        defaultName: String? = null,
    ): File? =
        withContext(ui) {
            val mode = if (save) FileDialog.SAVE else FileDialog.LOAD
            val dialog = FileDialog(null as Frame?, title, mode)
            if (defaultName != null) dialog.file = defaultName
            dialog.isVisible = true
            val dir = dialog.directory
            val name = dialog.file
            if (dir != null && name != null) File(dir, name) else null
        }

    companion object {
        const val CANCELLED = "Cancelled"
        private val TimestampFormat: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        fun defaultFileName(
            request: BackupRequest,
            now: LocalDateTime = LocalDateTime.now(),
        ): String {
            val base =
                when (request.action) {
                    BackupAction.BACKUP -> "tubik-backup"
                    BackupAction.EXPORT_SUBSCRIPTIONS -> "tubik-subscriptions"
                    BackupAction.EXPORT_PLAYLISTS -> "tubik-playlists"
                    else -> "tubik-export"
                }
            val ext = request.format?.fileExtension ?: "json"
            val suffix = if (request.includeTimestamp) "-${now.format(TimestampFormat)}" else ""
            return "$base$suffix.$ext"
        }
    }
}
