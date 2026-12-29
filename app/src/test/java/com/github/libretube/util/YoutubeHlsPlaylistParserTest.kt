package com.github.libretube.util

import android.net.Uri
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.github.libretube.extensions.updateParameters
import com.github.libretube.helpers.PreferenceHelper
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class YoutubeHlsPlaylistParserTest {
    @Test
    fun `parses multivariant HLS playlist and keeps audio renditions`() {
        val manifest =
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=YES,URI="https://example.com/audio/acont=dubbed"
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720,AUDIO="aud"
            https://example.com/video.m3u8
            """
                .trimIndent()

        val parsed =
            YoutubeHlsPlaylistParser.Factory()
                .createPlaylistParser()
                .parse(
                    Uri.parse("https://example.com/master.m3u8"),
                    ByteArrayInputStream(manifest.toByteArray()),
                )

        assertTrue(parsed is HlsMultivariantPlaylist)
        val multi = parsed as HlsMultivariantPlaylist
        assertEquals(1, multi.variants.size)
        assertEquals(1, multi.audios.size)
        // no sgoap xtags in the URL, so no extra role flags are added
        assertEquals(0, multi.audios.first().format.roleFlags and C.ROLE_FLAG_DUB)
    }

    /** The lines are as YouTube wrote them on 2026-12-29, with shorter links. */
    @Test
    @Config(qualifiers = "ar")
    fun `the original language plays unless the user picks a dub`() {
        val manifest =
            """
            #EXTM3U
            ${dub("233", "ar", "dubbed", "العربية - dubbed")}
            ${dub("233", "en-US", "original", "American English - original")}
            ${dub("234", "ar", "dubbed", "العربية - dubbed")}
            ${dub("234", "en-US", "original", "American English - original")}
            #EXT-X-STREAM-INF:BANDWIDTH=2316916,CODECS="avc1.4D401F,mp4a.40.2",RESOLUTION=1280x720,AUDIO="234"
            https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/232/index.m3u8
            """
                .trimIndent()
        val playlist = parse(manifest)
        // as Media3 groups them, with the format it takes from the video's codecs
        val groups =
            playlist.audios
                .groupBy { it.name }
                .map { (name, tracks) ->
                    val formats = tracks.map {
                        it.format.buildUpon().setSampleMimeType(MimeTypes.AUDIO_AAC).build()
                    }
                    TrackGroup(name, *formats.toTypedArray())
                }

        val context = RuntimeEnvironment.getApplication()
        PreferenceHelper.initialize(context)
        val selector = DefaultTrackSelectorWithAudioQualitySupport(context)
        selector.init({}, NoBandwidthMeter)
        assertEquals("en-us", selector.languageOf(groups))

        // as the player's language menu does
        selector.updateParameters {
            setPreferredAudioLanguage("ar")
            setPreferredAudioRoleFlags(C.ROLE_FLAG_DUB)
        }
        // the player does this
        selector.onParametersActivated(selector.parameters)
        assertEquals("ar", selector.languageOf(groups))
    }

    private fun dub(group: String, language: String, kind: String, name: String) =
        """#EXT-X-MEDIA:URI="https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/$group""" +
            """/sgoap/clen%3D1%3Bitag%3D140%3Bxtags%3Dacont%3D$kind:lang%3D$language/index.m3u8",""" +
            """TYPE=AUDIO,GROUP-ID="$group",LANGUAGE="$language",NAME="$name",""" +
            """DEFAULT=NO,AUTOSELECT=YES"""

    private fun DefaultTrackSelector.languageOf(groups: List<TrackGroup>): String? =
        selectTracks(
                arrayOf(AudioCapabilities),
                TrackGroupArray(*groups.toTypedArray()),
                MediaSource.MediaPeriodId(Any()),
                Timeline.EMPTY,
            )
            .selections
            .single()
            ?.selectedFormat
            ?.language

    private fun parse(manifest: String) =
        YoutubeHlsPlaylistParser.Factory()
            .createPlaylistParser()
            .parse(
                Uri.parse("https://example.com/master.m3u8"),
                ByteArrayInputStream(manifest.toByteArray()),
            ) as HlsMultivariantPlaylist

    private object AudioCapabilities : RendererCapabilities {
        override fun getName() = "audio"

        override fun getTrackType() = C.TRACK_TYPE_AUDIO

        override fun supportsFormat(format: Format) = RendererCapabilities.create(C.FORMAT_HANDLED)

        override fun supportsMixedMimeTypeAdaptation() = RendererCapabilities.ADAPTIVE_NOT_SUPPORTED
    }

    private object NoBandwidthMeter : BandwidthMeter {
        override fun getBitrateEstimate() = 1_000_000L

        override fun getTransferListener() = null

        override fun addEventListener(handler: Handler, listener: BandwidthMeter.EventListener) =
            Unit

        override fun removeEventListener(listener: BandwidthMeter.EventListener) = Unit
    }
}
