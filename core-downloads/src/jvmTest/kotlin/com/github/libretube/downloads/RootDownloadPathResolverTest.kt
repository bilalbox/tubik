package com.github.libretube.downloads

import com.github.libretube.enums.FileType
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RootDownloadPathResolverTest {
    private val root = Files.createTempDirectory("tubik-download-root")

    @Test
    fun `paths land under video audio and subtitle subdirs`() {
        val resolver = RootDownloadPathResolver(root)

        val video = resolver.path(FileType.VIDEO, "clip.mp4")
        val audio = resolver.path(FileType.AUDIO, "track.m4a")
        val subtitle = resolver.path(FileType.SUBTITLE, "en.srt")

        assertEquals(root.resolve("video").resolve("clip.mp4"), video)
        assertEquals(root.resolve("audio").resolve("track.m4a"), audio)
        assertEquals(root.resolve("subtitle").resolve("en.srt"), subtitle)
        assertTrue(root.resolve("video").isDirectory())
        assertTrue(root.resolve("audio").exists())
        assertTrue(root.resolve("subtitle").exists())
    }
}
