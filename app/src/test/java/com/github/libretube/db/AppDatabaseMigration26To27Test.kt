package com.github.libretube.db

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.github.libretube.api.JsonHelper
import com.github.libretube.obj.BackupFile
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AppDatabaseMigration26To27Test {
    private val context
        get() = RuntimeEnvironment.getApplication()

    private fun createDatabaseAtVersion26(name: String, seed: SQLiteDatabase.() -> Unit) {
        val schema =
            Json.parseToJsonElement(
                    File("../core-data/schemas/com.github.libretube.db.AppDatabase/26.json")
                        .readText(),
                )
                .jsonObject
                .getValue("database")
                .jsonObject
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            schema.getValue("entities").jsonArray.forEach { entity ->
                val obj = entity.jsonObject
                val table = obj.getValue("tableName").jsonPrimitive.content
                db.execSQL(
                    obj.getValue("createSql")
                        .jsonPrimitive
                        .content
                        .replace("\${TABLE_NAME}", table),
                )
                obj["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject
                            .getValue("createSql")
                            .jsonPrimitive
                            .content
                            .replace("\${TABLE_NAME}", table),
                    )
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach {
                db.execSQL(it.jsonPrimitive.content)
            }
            db.seed()
            db.version = 26
        }
    }

    private fun indexColumns(db: SQLiteDatabase, table: String): Set<List<String>> {
        val result = mutableSetOf<List<String>>()
        db.rawQuery("PRAGMA index_list(`$table`)", null).use { listCursor ->
            val nameIdx = listCursor.getColumnIndexOrThrow("name")
            while (listCursor.moveToNext()) {
                val indexName = listCursor.getString(nameIdx)
                val cols = mutableListOf<String>()
                db.rawQuery("PRAGMA index_info(`$indexName`)", null).use { infoCursor ->
                    val colIdx = infoCursor.getColumnIndexOrThrow("name")
                    while (infoCursor.moveToNext()) {
                        cols.add(infoCursor.getString(colIdx))
                    }
                }
                result.add(cols)
            }
        }
        return result
    }

    @Test
    fun `migration 26 to 27 drops customInstance, adds indexes and sabrNextSegmentNumber`() =
        runBlocking {
            val name = "migration-26-to-27.db"
            createDatabaseAtVersion26(name) {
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
                    "INSERT INTO downloadItem (type, videoId, fileName, path, downloadSize) " +
                        "VALUES ('VIDEO', 'vid1', 'vid1.mp4', '/tmp/vid1.mp4', 1024)",
                )
            }

            val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
            try {
                val items = roomDb.downloadDao().findById("vid1")!!.downloadItems
                assertEquals(1, items.size)
                assertNull(items.single().sabrNextSegmentNumber)

                val sqlite = roomDb.openHelper.writableDatabase
                sqlite
                    .query(
                        "SELECT name FROM sqlite_master WHERE type='table' AND name='customInstance'",
                    )
                    .use { cursor -> assertFalse(cursor.moveToFirst()) }
            } finally {
                roomDb.close()
            }

            SQLiteDatabase.openDatabase(
                    context.getDatabasePath(name).path,
                    null,
                    SQLiteDatabase.OPEN_READONLY,
                )
                .use { db ->
                    assertTrue(indexColumns(db, "downloadItem").contains(listOf("videoId")))
                    assertTrue(indexColumns(db, "downloadChapters").contains(listOf("videoId")))
                    assertTrue(
                        indexColumns(db, "downloadSponsorBlockSegment").contains(listOf("videoId")),
                    )
                    val feedIndexes = indexColumns(db, "feedItem")
                    assertTrue(feedIndexes.contains(listOf("uploaded")))
                    assertTrue(feedIndexes.contains(listOf("uploaderUrl")))
                    val playlistIndexes = indexColumns(db, "LocalPlaylistItem")
                    assertTrue(playlistIndexes.contains(listOf("playlistId")))
                    assertTrue(playlistIndexes.contains(listOf("playlistId", "videoId")))
                }
        }

    @Test
    fun `legacy BackupFile JSON with customInstances still decodes cleanly`() {
        val legacyJson =
            """{"format":"Piped","version":1,"customInstances":[{"name":"Old","apiUrl":"https://a.test","frontendUrl":"https://b.test"}]}"""
        val decoded = JsonHelper.json.decodeFromString<BackupFile>(legacyJson)
        assertEquals("Piped", decoded.format)
        assertEquals(1, decoded.version)
    }
}
