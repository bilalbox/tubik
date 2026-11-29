package com.github.libretube.db

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SeriesOrder
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AppDatabaseMigrationJvmTest {
    private fun createDatabaseAtVersion(
        version: Int,
        seed: androidx.sqlite.SQLiteConnection.() -> Unit = {},
    ): File {
        val dir = createTempDirectory("tubik-migration-test-$version").toFile()
        dir.deleteOnExit()
        val dbFile = File(dir, "test-$version.db")
        val schema =
            Json.parseToJsonElement(
                    File("schemas/com.github.libretube.db.AppDatabase/$version.json").readText(),
                )
                .jsonObject
                .getValue("database")
                .jsonObject
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        try {
            schema.getValue("entities").jsonArray.forEach { entity ->
                val obj = entity.jsonObject
                val table = obj.getValue("tableName").jsonPrimitive.content
                conn.execSQL(
                    obj.getValue("createSql")
                        .jsonPrimitive
                        .content
                        .replace("\${TABLE_NAME}", table),
                )
                obj["indices"]?.jsonArray?.forEach { index ->
                    conn.execSQL(
                        index.jsonObject
                            .getValue("createSql")
                            .jsonPrimitive
                            .content
                            .replace("\${TABLE_NAME}", table),
                    )
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach {
                conn.execSQL(it.jsonPrimitive.content)
            }
            conn.seed()
            conn.execSQL("PRAGMA user_version = $version")
        } finally {
            conn.close()
        }
        return dbFile
    }

    private fun indexColumns(dbPath: String, table: String): Set<List<String>> {
        val result = mutableSetOf<List<String>>()
        val conn = BundledSQLiteDriver().open(dbPath)
        try {
            val listStmt = conn.prepare("PRAGMA index_list(`$table`)")
            val indexNames = mutableListOf<String>()
            try {
                while (listStmt.step()) {
                    indexNames.add(listStmt.getText(1))
                }
            } finally {
                listStmt.close()
            }
            for (indexName in indexNames) {
                val cols = mutableListOf<String>()
                val infoStmt = conn.prepare("PRAGMA index_info(`$indexName`)")
                try {
                    while (infoStmt.step()) {
                        cols.add(infoStmt.getText(2))
                    }
                } finally {
                    infoStmt.close()
                }
                result.add(cols)
            }
        } finally {
            conn.close()
        }
        return result
    }

    private fun tableExists(dbPath: String, tableName: String): Boolean {
        val conn = BundledSQLiteDriver().open(dbPath)
        return try {
            val stmt =
                conn.prepare(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='$tableName'",
                )
            try {
                stmt.step()
            } finally {
                stmt.close()
            }
        } finally {
            conn.close()
        }
    }

    @Test
    fun `migration 7 to 27 runs full chain cleanly`() = runBlocking {
        val dbFile = createDatabaseAtVersion(7)
        val db = createJvmAppDatabase(dbFile.absolutePath)
        try {
            assertTrue(db.watchHistoryDao().getAll().isEmpty())
            assertTrue(db.seriesDao().getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 25 to 27 preserves playlistBookmark rows as Series`() = runBlocking {
        val dbFile =
            createDatabaseAtVersion(25) {
                execSQL(
                    "INSERT INTO playlistBookmark (playlistId, playlistName, thumbnailUrl, " +
                        "uploader, uploaderUrl, uploaderAvatar, videos) VALUES " +
                        "('PL1', 'Tafsir', 'thumb', 'Teacher', '/channel/UC1', 'avatar', 42)",
                )
            }
        val db = createJvmAppDatabase(dbFile.absolutePath)
        try {
            val series = db.seriesDao().getAll().single()
            assertEquals(
                Series(
                    playlistId = "PL1",
                    playlistName = "Tafsir",
                    thumbnailUrl = "thumb",
                    uploader = "Teacher",
                    uploaderUrl = "/channel/UC1",
                    uploaderAvatar = "avatar",
                    videos = 42,
                ),
                series,
            )
            assertEquals(SeriesOrder.PLAYLIST, series.order)
            assertFalse(series.hasBaseline)
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 26 to 27 drops customInstance, adds indexes and sabrNextSegmentNumber`() =
        runBlocking {
            val dbFile =
                createDatabaseAtVersion(26) {
                    execSQL(
                        "INSERT INTO customInstance (name, apiUrl, frontendUrl) " +
                            "VALUES ('Legacy', 'https://example.com', 'https://example.com')",
                    )
                    execSQL(
                        "INSERT INTO download (videoId, title, description, uploader, duration, " +
                            "uploadDate, thumbnailPath, views, likes, dislikes) " +
                            "VALUES ('vid1', 'Title', '', 'Uploader', 60, NULL, NULL, 0, 0, 0)",
                    )
                    execSQL(
                        "INSERT INTO downloadItem " +
                            "(type, videoId, fileName, path, downloadSize) " +
                            "VALUES ('VIDEO', 'vid1', 'vid1.mp4', '/tmp/vid1.mp4', 1024)",
                    )
                }

            val db = createJvmAppDatabase(dbFile.absolutePath)
            try {
                val items = db.downloadDao().findById("vid1")!!.downloadItems
                assertEquals(1, items.size)
                assertNull(items.single().sabrNextSegmentNumber)
            } finally {
                db.close()
            }

            assertFalse(tableExists(dbFile.absolutePath, "customInstance"))
            assertTrue(
                indexColumns(dbFile.absolutePath, "downloadItem").contains(listOf("videoId")),
            )
            assertTrue(
                indexColumns(dbFile.absolutePath, "downloadChapters").contains(listOf("videoId")),
            )
            assertTrue(
                indexColumns(dbFile.absolutePath, "downloadSponsorBlockSegment")
                    .contains(listOf("videoId")),
            )
            val feedIndexes = indexColumns(dbFile.absolutePath, "feedItem")
            assertTrue(feedIndexes.contains(listOf("uploaded")))
            assertTrue(feedIndexes.contains(listOf("uploaderUrl")))
            val playlistIndexes = indexColumns(dbFile.absolutePath, "LocalPlaylistItem")
            assertTrue(playlistIndexes.contains(listOf("playlistId")))
            assertTrue(playlistIndexes.contains(listOf("playlistId", "videoId")))
        }
}
