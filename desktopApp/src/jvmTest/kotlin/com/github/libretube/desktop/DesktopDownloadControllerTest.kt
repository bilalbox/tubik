package com.github.libretube.desktop

import com.github.libretube.db.createJvmAppDatabase
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.downloads.DownloadEngine
import com.github.libretube.enums.FileType
import com.github.libretube.obj.DownloadStatus
import com.github.libretube.shared.ui.downloads.DownloadEvent
import com.github.libretube.shared.ui.downloads.DownloadOption
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.writeBytes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopDownloadControllerTest {
    private val temp = Files.createTempDirectory("desktop-download-controller")

    @Test
    fun `bytes reports on-disk sizes`() =
        runTest(UnconfinedTestDispatcher()) {
            val file = temp.resolve("a.bin").also { it.writeBytes(ByteArray(4)) }
            val entry =
                DownloadWithItems(
                    Download("vid"),
                    listOf(item(1, file.toString())),
                )
            val controller = DesktopDownloadController(FakeEngine(), backgroundScope)

            assertEquals(mapOf(1 to 4L), controller.bytes(entry))
        }

    @Test
    fun `toggle pauses when any item is downloading, else resumes`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = FakeEngine(downloading = setOf(2))
            val controller = DesktopDownloadController(engine, backgroundScope)

            controller.toggle(listOf(1, 2))
            assertEquals(listOf(1, 2), engine.paused)
            assertTrue(engine.resumed.isEmpty())

            engine.downloading = emptySet()
            engine.paused.clear()
            controller.toggle(listOf(1, 2))
            assertEquals(listOf(1, 2), engine.resumed)
        }

    @Test
    fun `resumeAll delegates to the engine`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = FakeEngine()
            DesktopDownloadController(engine, backgroundScope).resumeAll()
            assertTrue(engine.resumeAllCalled)
        }

    @Test
    fun `delete removes files, pauses running items, and clears the dao row`() =
        runTest(UnconfinedTestDispatcher()) {
            val file = temp.resolve("gone.bin").also { it.writeBytes(ByteArray(2)) }
            val thumb = temp.resolve("thumb.jpg").also { it.writeBytes(ByteArray(1)) }
            val db = createJvmAppDatabase(temp.resolve("tubik.db").toString())
            val download = Download("vid", thumbnailPath = thumb.toString())
            db.downloadDao().insertDownload(download)
            val entry = DownloadWithItems(download, listOf(item(9, file.toString())))
            val engine = FakeEngine(downloading = setOf(9))
            val controller = DesktopDownloadController(engine, backgroundScope) { db.downloadDao() }

            controller.delete(entry)

            assertFalse(file.exists())
            assertFalse(thumb.exists())
            assertEquals(listOf(9), engine.paused)
            assertNull(db.downloadDao().getDownloadById("vid"))
        }

    @Test
    fun `start forwards engine progress as running events`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = FakeEngine()
            val controller = DesktopDownloadController(engine, backgroundScope)
            val received = mutableListOf<DownloadEvent>()
            backgroundScope.launch { controller.events.collect { received += it } }

            controller.start()
            engine.emit(3 to DownloadStatus.Progress(1, 1, 10))
            advanceUntilIdle()
            engine.emit(3 to DownloadStatus.Paused)
            advanceUntilIdle()

            assertEquals(listOf(DownloadEvent(3, true), DownloadEvent(3, false)), received)
            controller.stop()
        }

    @Test
    fun `desktop options omit export and play on background`() {
        val options = desktopDownloadOptions(canQueue = true)
        assertFalse(DownloadOption.EXPORT in options)
        assertFalse(DownloadOption.PLAY_ON_BACKGROUND in options)
        assertTrue(DownloadOption.DELETE in options)
        assertTrue(DownloadOption.GO_TO_VIDEO in options)
        assertTrue(DownloadOption.PLAY_NEXT in options)
    }

    @Test
    fun `download play requests prefer offline files`() {
        val request =
            downloadPlayRequest(
                videoId = "vid",
                ownerChannelId = "chan",
                playlistId = "pl",
                keepQueue = true,
                audioOnly = false,
            )
        assertTrue(request.preferOffline)
        assertEquals("vid", request.videoId)
        assertEquals("chan", request.ownerChannelId)
        assertEquals("pl", request.playlistId)
        assertTrue(request.keepQueue)
        assertFalse(request.audioOnly)
    }

    @Test
    fun `download AUDIO tab play requests set audioOnly`() {
        val request = downloadPlayRequest(videoId = "a1", audioOnly = true)
        assertTrue(request.preferOffline)
        assertTrue(request.audioOnly)
    }

    private fun item(id: Int, path: String) =
        DownloadItem(
            id = id,
            type = FileType.VIDEO,
            videoId = "vid",
            fileName = "file-$id",
            path = path,
        )

    private class FakeEngine(var downloading: Set<Int> = emptySet()) : DownloadEngine {
        val paused = mutableListOf<Int>()
        val resumed = mutableListOf<Int>()
        var resumeAllCalled = false
        private val _events = MutableSharedFlow<Pair<Int, DownloadStatus>>(extraBufferCapacity = 8)
        override val events: SharedFlow<Pair<Int, DownloadStatus>> = _events

        suspend fun emit(event: Pair<Int, DownloadStatus>) {
            _events.emit(event)
        }

        override fun startItem(item: DownloadItem) = Unit

        override fun resume(id: Int) {
            resumed += id
        }

        override fun pause(id: Int) {
            paused += id
        }

        override fun stop(id: Int) = Unit

        override fun resumeAll() {
            resumeAllCalled = true
        }

        override fun isDownloading(id: Int): Boolean = id in downloading

        override fun stopIfIdle() = Unit

        override fun clear() = Unit
    }
}
