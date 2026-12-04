package com.github.libretube.desktop

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.downloads.DownloadQualityDefaults
import com.github.libretube.downloads.toDownloadItems
import com.github.libretube.enums.FileType
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hermetic coverage for default-quality selection used by [DesktopDownloadStarter] (full enqueue
 * needs live MediaServiceRepository and is covered by smoke/manual runs).
 */
class DesktopDownloadStarterTest {
    @Test
    fun `settings defaults drive DownloadQualityDefaults request`() {
        val settings = InMemorySettingsStore()
        settings.putString(PreferenceKeys.DEFAULT_VIDEO_DOWNLOAD_QUALITY, "720")
        settings.putString(PreferenceKeys.DEFAULT_AUDIO_DOWNLOAD_QUALITY, "best")
        val streams =
            Streams(
                title = "t",
                description = "d",
                uploadTimestamp = Instant.fromEpochMilliseconds(0),
                uploader = "u",
                uploaderUrl = "/channel/UC",
                thumbnailUrl = "https://thumb",
                category = "Music",
                uploaderVerified = false,
                duration = 10,
                videoStreams =
                    listOf(
                        PipedStream(
                            url = "https://v/1080",
                            format = "mp4",
                            quality = "1080p",
                            mimeType = "video/mp4",
                        ),
                        PipedStream(
                            url = "https://v/720",
                            format = "mp4",
                            quality = "720p",
                            mimeType = "video/mp4",
                        ),
                    ),
                audioStreams =
                    listOf(
                        PipedStream(
                            url = "https://a/128",
                            format = "m4a",
                            quality = "128kbps",
                            mimeType = "audio/mp4",
                        ),
                    ),
            )
        val request =
            DownloadQualityDefaults.requestFor(
                videoId = "vid",
                streams = streams,
                videoQualityPref =
                    settings.getString(
                        PreferenceKeys.DEFAULT_VIDEO_DOWNLOAD_QUALITY,
                        DownloadQualityDefaults.DEFAULT_VIDEO_QUALITY,
                    ),
                audioQualityPref =
                    settings.getString(
                        PreferenceKeys.DEFAULT_AUDIO_DOWNLOAD_QUALITY,
                        DownloadQualityDefaults.DEFAULT_AUDIO_QUALITY,
                    ),
            )
        val items = streams.toDownloadItems(request)
        assertEquals("720p", request.videoQuality)
        assertTrue(items.any { it.type == FileType.VIDEO && it.quality == "720p" })
        assertTrue(items.any { it.type == FileType.AUDIO })
    }
}
