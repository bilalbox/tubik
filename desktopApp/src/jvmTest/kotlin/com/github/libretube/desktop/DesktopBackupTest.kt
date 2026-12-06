package com.github.libretube.desktop

import com.github.libretube.enums.ImportFormat
import com.github.libretube.shared.ui.settings.BackupAction
import com.github.libretube.shared.ui.settings.BackupRequest
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopBackupTest {
    private val fixedTime = LocalDateTime.of(2026, 4, 2, 9, 5, 3)

    @Test
    fun `defaultFileName builds plain and timestamped names`() {
        assertEquals(
            "tubik-backup.json",
            DesktopBackup.defaultFileName(BackupRequest(BackupAction.BACKUP), fixedTime),
        )
        assertEquals(
            "tubik-subscriptions-20260402-090503.json",
            DesktopBackup.defaultFileName(
                BackupRequest(
                    BackupAction.EXPORT_SUBSCRIPTIONS,
                    ImportFormat.NEWPIPE,
                    includeTimestamp = true,
                ),
                fixedTime,
            ),
        )
        assertEquals(
            "tubik-playlists.db",
            DesktopBackup.defaultFileName(
                BackupRequest(BackupAction.EXPORT_PLAYLISTS, ImportFormat.FREETUBE),
                fixedTime,
            ),
        )
    }
}
