package com.github.libretube.downloads

import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import java.nio.file.Files
import kotlin.io.path.writeBytes
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadReadinessTest {
    private val temp = Files.createTempDirectory("download-readiness")

    @After
    fun tearDown() {
        temp.toFile().deleteRecursively()
    }

    @Test
    fun `complete muxed video is ready for video and audioOnly playback`() {
        val entry = entry(item(FileType.VIDEO, "v.mp4", bytes = 16, expected = 16))
        assertTrue(entry.isReadyOnDisk(audioOnly = false))
        assertTrue(entry.isReadyOnDisk(audioOnly = true))
    }

    @Test
    fun `separate video and audio require both ready for video playback`() {
        val bothReady =
            entry(
                item(FileType.VIDEO, "v.mp4", bytes = 16, expected = 16),
                item(FileType.AUDIO, "a.m4a", bytes = 12, expected = 12),
            )
        assertTrue(bothReady.isReadyOnDisk(audioOnly = false))
        assertTrue(bothReady.isReadyOnDisk(audioOnly = true))

        val partialVideo =
            entry(
                item(FileType.VIDEO, "v.mp4", bytes = 8, expected = 16),
                item(FileType.AUDIO, "a.m4a", bytes = 12, expected = 12),
            )
        assertFalse(partialVideo.isReadyOnDisk(audioOnly = false))
        assertTrue(partialVideo.isReadyOnDisk(audioOnly = true))

        val partialAudio =
            entry(
                item(FileType.VIDEO, "v.mp4", bytes = 16, expected = 16),
                item(FileType.AUDIO, "a.m4a", bytes = 4, expected = 12),
            )
        assertFalse(partialAudio.isReadyOnDisk(audioOnly = false))
        assertFalse(partialAudio.isReadyOnDisk(audioOnly = true))
    }

    @Test
    fun `audio-only download is ready for both modes`() {
        val entry = entry(item(FileType.AUDIO, "a.m4a", bytes = 10, expected = 10))
        assertTrue(entry.isReadyOnDisk(audioOnly = false))
        assertTrue(entry.isReadyOnDisk(audioOnly = true))
    }

    @Test
    fun `missing, empty, or subtitle-only entries are not ready`() {
        val missing =
            entry(
                DownloadItem(
                    id = 1,
                    type = FileType.VIDEO,
                    videoId = "v1",
                    fileName = "missing.mp4",
                    path = temp.resolve("missing.mp4").toString(),
                    downloadSize = 10,
                ),
            )
        assertFalse(missing.isReadyOnDisk())

        val empty = entry(item(FileType.VIDEO, "empty.mp4", bytes = 0, expected = 0))
        assertFalse(empty.isReadyOnDisk())

        val subOnly = entry(item(FileType.SUBTITLE, "s.ttml", bytes = 8, expected = 8))
        assertFalse(subOnly.isReadyOnDisk())
    }

    @Test
    fun `non-empty file with unknown downloadSize is ready`() {
        val entry = entry(item(FileType.VIDEO, "unknown.mp4", bytes = 12, expected = 0))
        assertTrue(entry.isReadyOnDisk())
    }

    private fun item(type: FileType, name: String, bytes: Int, expected: Long): DownloadItem {
        val file = temp.resolve(name).also { it.writeBytes(ByteArray(bytes)) }
        return DownloadItem(
            id = 1,
            type = type,
            videoId = "v1",
            fileName = name,
            path = file.toString(),
            downloadSize = expected,
        )
    }

    private fun entry(vararg items: DownloadItem) =
        DownloadWithItems(Download(videoId = "v1", title = "Title"), items.toList())
}
