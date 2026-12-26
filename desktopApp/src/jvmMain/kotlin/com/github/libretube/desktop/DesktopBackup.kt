package com.github.libretube.desktop

import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.domain.backup.TransferOutcome
import com.github.libretube.domain.backup.UserDataTransfer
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

/** Thin [FileDialog] I/O adapter delegating all transfer workflows to [UserDataTransfer]. */
internal class DesktopBackup(
    settings: SettingsStore,
    database: () -> AppDatabase,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val ui: CoroutineDispatcher = Dispatchers.Main,
    private val onAppearanceChanged: () -> Unit = {},
    private val transfer: UserDataTransfer = UserDataTransfer(settings, database),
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
        val json = withContext(io) { transfer.createBackup(request.sections) }
        withContext(io) { file.writeText(json) }
        return "Backup saved to ${file.name}"
    }

    private suspend fun restoreBackup(): String {
        val file = pickFile(save = false, title = "Restore Backup") ?: return CANCELLED
        withContext(io) { transfer.restoreBackup(file.readText()) }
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
        val text = withContext(io) { transfer.exportSubscriptions(format) }
        withContext(io) { file.writeText(text) }
        return "Subscriptions exported to ${file.name}"
    }

    private suspend fun importSubscriptions(request: BackupRequest): String {
        val format = request.format ?: error("Import format is required")
        val file = pickFile(save = false, title = "Import Subscriptions") ?: return CANCELLED
        val outcome = withContext(io) { transfer.importSubscriptions(file.readText(), format) }
        return formatOutcome(outcome, "subscriptions")
    }

    private suspend fun exportPlaylists(request: BackupRequest): String {
        val format = request.format ?: error("Export format is required")
        val file =
            pickFile(
                save = true,
                title = "Export Playlists",
                defaultName = defaultFileName(request),
            ) ?: return CANCELLED
        val text = withContext(io) { transfer.exportPlaylists(format) }
        withContext(io) { file.writeText(text) }
        return "Playlists exported to ${file.name}"
    }

    private suspend fun importPlaylists(request: BackupRequest): String {
        val format = request.format ?: error("Import format is required")
        val file = pickFile(save = false, title = "Import Playlists") ?: return CANCELLED
        val fallbackName = file.nameWithoutExtension.ifBlank { "Imported playlist" }
        val outcome =
            withContext(io) {
                transfer.importPlaylists(
                    content = file.readText(),
                    format = format,
                    fallbackName = fallbackName,
                    extractVideoId = ::youtubeVideoId,
                )
            }
        return formatOutcome(outcome, "playlists")
    }

    private suspend fun importWatchHistory(request: BackupRequest): String {
        val format = request.format ?: error("Import format is required")
        val file = pickFile(save = false, title = "Import Watch History") ?: return CANCELLED
        val outcome = withContext(io) { transfer.importWatchHistory(file.readText(), format) }
        return formatOutcome(outcome, "watch history items")
    }

    private fun formatOutcome(outcome: TransferOutcome, noun: String): String =
        when (outcome) {
            is TransferOutcome.Imported -> "Imported ${outcome.count} $noun"
            TransferOutcome.Empty -> "Nothing to import"
            is TransferOutcome.UnsupportedFormat ->
                outcome.cause.message ?: "Unsupported file format"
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
            return UserDataTransfer.defaultExportFileName(
                baseName = base,
                format = request.format,
                includeTimestamp = request.includeTimestamp,
                timestamp = now.format(TimestampFormat),
            )
        }
    }
}
