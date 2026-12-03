package com.github.libretube.desktop.player

import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import java.io.File
import java.nio.file.Files
import kotlin.io.path.writeBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopOfflineMediaTest {
    private val temp = Files.createTempDirectory("desktop-offline-media")

    @Test
    fun `separate video and audio files become a local adaptive pair`() {
        val video = temp.resolve("clip.video").also { it.writeBytes(ByteArray(8)) }
        val audio = temp.resolve("clip.audio").also { it.writeBytes(ByteArray(4)) }
        val entry =
            DownloadWithItems(
                Download("vid", title = "Clip", duration = 12),
                listOf(
                    item(1, FileType.VIDEO, video.toString(), size = 8),
                    item(2, FileType.AUDIO, audio.toString(), size = 4),
                ),
            )

        val media = DesktopOfflineMedia.mediaItem(entry, channelOptOut = true)

        assertEquals("vid", media.id)
        assertEquals("Clip", media.title)
        assertEquals(12_000L, media.durationMs)
        assertTrue(media.channelOptOut)
        assertEquals(File(video.toString()), media.localVideo)
        assertEquals(File(audio.toString()), media.localAudio)
        assertNotEquals(media.localVideo, media.localAudio)
        assertTrue(!media.isAudioOnly)
    }

    @Test
    fun `video-only download uses the same muxed file for both grabbers`() {
        val video = temp.resolve("muxed.mp4").also { it.writeBytes(ByteArray(6)) }
        val entry =
            DownloadWithItems(
                Download("mux", title = "Muxed"),
                listOf(item(1, FileType.VIDEO, video.toString(), size = 6)),
            )

        val media = DesktopOfflineMedia.mediaItem(entry)

        assertEquals(File(video.toString()), media.localVideo)
        assertEquals(File(video.toString()), media.localAudio)
    }

    @Test
    fun `incomplete files fail closed without a media item`() {
        val video = temp.resolve("partial.video").also { it.writeBytes(ByteArray(2)) }
        val audio = temp.resolve("partial.audio").also { it.writeBytes(ByteArray(4)) }
        val entry =
            DownloadWithItems(
                Download("partial"),
                listOf(
                    item(1, FileType.VIDEO, video.toString(), size = 10),
                    item(2, FileType.AUDIO, audio.toString(), size = 4),
                ),
            )

        val error =
            runCatching { DesktopOfflineMedia.mediaItem(entry) }.exceptionOrNull()
                as? IllegalStateException
        assertEquals(DesktopOfflineMedia.INCOMPLETE_MESSAGE, error?.message)
    }

    @Test
    fun `missing files fail closed`() {
        val entry =
            DownloadWithItems(
                Download("gone"),
                listOf(
                    item(1, FileType.VIDEO, temp.resolve("missing.video").toString(), size = 4),
                    item(2, FileType.AUDIO, temp.resolve("missing.audio").toString(), size = 4),
                ),
            )

        val error =
            runCatching { DesktopOfflineMedia.mediaItem(entry) }.exceptionOrNull()
                as? IllegalStateException
        assertEquals(DesktopOfflineMedia.INCOMPLETE_MESSAGE, error?.message)
    }

    @Test
    fun `audio-only download becomes a local audio item`() {
        val audio = temp.resolve("track.m4a").also { it.writeBytes(ByteArray(3)) }
        val entry =
            DownloadWithItems(
                Download("audio", title = "Track", duration = 40),
                listOf(item(1, FileType.AUDIO, audio.toString(), size = 3)),
            )

        val media = DesktopOfflineMedia.mediaItem(entry, channelOptOut = true)

        assertEquals("audio", media.id)
        assertEquals("Track", media.title)
        assertEquals(40_000L, media.durationMs)
        assertTrue(media.channelOptOut)
        assertNull(media.localVideo)
        assertEquals(File(audio.toString()), media.localAudio)
        assertTrue(media.isAudioOnly)
    }

    @Test
    fun `audioOnly prefers the audio file when a video pair is present`() {
        val video = temp.resolve("pair.video").also { it.writeBytes(ByteArray(8)) }
        val audio = temp.resolve("pair.audio").also { it.writeBytes(ByteArray(4)) }
        val entry =
            DownloadWithItems(
                Download("pair", title = "Pair"),
                listOf(
                    item(1, FileType.VIDEO, video.toString(), size = 8),
                    item(2, FileType.AUDIO, audio.toString(), size = 4),
                ),
            )

        val media = DesktopOfflineMedia.mediaItem(entry, audioOnly = true)

        assertNull(media.localVideo)
        assertEquals(File(audio.toString()), media.localAudio)
        assertTrue(media.isAudioOnly)
    }

    @Test
    fun `audioOnly uses muxed video file when there is no separate audio`() {
        val video = temp.resolve("mux-audio.mp4").also { it.writeBytes(ByteArray(6)) }
        val entry =
            DownloadWithItems(
                Download("mux-a"),
                listOf(item(1, FileType.VIDEO, video.toString(), size = 6)),
            )

        val media = DesktopOfflineMedia.mediaItem(entry, audioOnly = true)

        assertNull(media.localVideo)
        assertEquals(File(video.toString()), media.localAudio)
        assertTrue(media.isAudioOnly)
    }

    private fun item(id: Int, type: FileType, path: String, size: Long) =
        DownloadItem(
            id = id,
            type = type,
            videoId = "vid",
            fileName = "file-$id",
            path = path,
            downloadSize = size,
        )
}
