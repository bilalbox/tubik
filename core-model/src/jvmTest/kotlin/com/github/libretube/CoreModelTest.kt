package com.github.libretube

import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.constants.WatchedRule
import com.github.libretube.extensions.isChannelHandle
import com.github.libretube.extensions.toChannelUrl
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toNamedChannelUrl
import com.github.libretube.json.SafeInstantSerializer
import com.github.libretube.obj.FreetubeSubscription
import com.github.libretube.obj.FreetubeSubscriptions
import com.github.libretube.obj.NewPipeSubscription
import com.github.libretube.obj.NewPipeSubscriptions
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.obj.PipedPlaylistFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.serialization.Serializable

class CoreModelTest {
    @Serializable
    private data class InstantWrapper(
        @Serializable(SafeInstantSerializer::class) val uploaded: Instant,
    )

    @Test
    fun `toID and toChannelUrl normalize YouTube URLs`() {
        assertEquals("dQw4w9WgXcQ", "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12".toID())
        assertEquals("UC1234567890", "https://www.youtube.com/channel/UC1234567890/videos".toID())
        assertEquals("dQw4w9WgXcQ", "https://youtu.be/dQw4w9WgXcQ?si=abc".toID())
        assertEquals(
            "https://www.youtube.com/channel/UC1234567890",
            "UC1234567890".toChannelUrl(),
        )
        assertEquals("https://www.youtube.com/@handle", "@handle".toChannelUrl())
    }

    @Test
    fun `WatchedRule matches near-end and percentage thresholds`() {
        val twoHours = 2 * 60 * 60L
        assertTrue(WatchedRule.isVideoWatched((twoHours - 45) * 1000L, twoHours))
        assertFalse(WatchedRule.isVideoWatched((twoHours - 7 * 60) * 1000L, twoHours))
        assertFalse(WatchedRule.isVideoWatched(10_000L, 0L))
        assertFalse(WatchedRule.isVideoWatched(10_000L, null))
    }

    @Test
    fun `SafeInstantSerializer parses ISO timestamps and date-only strings`() {
        val iso =
            JsonHelper.json.decodeFromString<InstantWrapper>(
                """{"uploaded":"2025-01-15T12:00:00Z"}""",
            )
        assertEquals(Instant.parse("2025-01-15T12:00:00Z"), iso.uploaded)

        val dateOnly =
            JsonHelper.json.decodeFromString<InstantWrapper>("""{"uploaded":"2025-01-15"}""")
        assertTrue(dateOnly.uploaded.toEpochMilliseconds() > 0L)
    }

    @Test
    fun `StreamItem live, upcoming, and watch history entry helpers work`() {
        val now = Clock.System.now().toEpochMilliseconds()
        val live = StreamItem(url = "/watch?v=abc", duration = 0L, isShort = false)
        assertTrue(live.isLive)

        val upcoming = StreamItem(url = "/watch?v=abc", duration = 120L, uploaded = now + 60_000L)
        assertTrue(upcoming.isUpcoming)

        val entry =
            StreamItem(url = "/watch?v=vid123", duration = 100L).toWatchHistoryEntry(90_000L)
        assertEquals("vid123", entry.metadata.videoId)
        assertTrue(entry.metadata.finished)
    }

    @Test
    fun `Segment decodes SponsorBlock JSON`() {
        val segmentJson =
            """{"UUID":"u1","actionType":"skip","category":"sponsor",""" +
                """"locked":0,"segment":[1.5,5.0],"videoDuration":60.0,"votes":2}"""
        val segment = JsonHelper.json.decodeFromString<Segment>(segmentJson)
        assertEquals(1.5f, segment.segmentStartAndEnd.first)
        assertEquals(5.0f, segment.segmentStartAndEnd.second)
    }

    @Test
    fun `Streams, Channel, and import DTOs round-trip cleanly`() {
        val streams =
            Streams(
                title = "T",
                description = "D",
                uploader = "U",
                uploaderUrl = "/channel/UC1",
                thumbnailUrl = "https://img.test/t.jpg",
                category = "Education",
                uploaderVerified = true,
                duration = 120L,
            )
        assertEquals(
            streams,
            JsonHelper.json.decodeFromString<Streams>(JsonHelper.json.encodeToString(streams)),
        )

        val channel = Channel(id = "UC1", name = "Test")
        assertEquals(
            channel,
            JsonHelper.json.decodeFromString<Channel>(JsonHelper.json.encodeToString(channel)),
        )

        val piped =
            PipedPlaylistFile(
                playlists = listOf(PipedImportPlaylist(name = "P", videos = listOf("v1"))),
            )
        assertEquals(
            piped,
            JsonHelper.json.decodeFromString<PipedPlaylistFile>(
                JsonHelper.json.encodeToString(piped),
            ),
        )

        val newpipe =
            NewPipeSubscriptions(
                subscriptions =
                    listOf(
                        NewPipeSubscription(
                            serviceId = 0,
                            url = "https://youtube.com/channel/UC1",
                            name = "N",
                        ),
                    ),
            )
        assertEquals(
            newpipe,
            JsonHelper.json.decodeFromString<NewPipeSubscriptions>(
                JsonHelper.json.encodeToString(newpipe),
            ),
        )

        val freetube =
            FreetubeSubscriptions(
                subscriptions = listOf(FreetubeSubscription(name = "F", channelId = "UC1")),
            )
        assertEquals(
            freetube,
            JsonHelper.json.decodeFromString<FreetubeSubscriptions>(
                JsonHelper.json.encodeToString(freetube),
            ),
        )
    }

    @Test
    fun `a channel's name leads to its page`() {
        assertEquals("https://www.youtube.com/@handle", "@handle".toNamedChannelUrl())
        assertEquals("https://www.youtube.com/c/name", "name".toNamedChannelUrl())
    }

    @Test
    fun `only handles are handles`() {
        listOf("@name", "@a.b_c-1", "@\u05d0\u05d1\u05d2").forEach {
            assertTrue(it.isChannelHandle(), it)
        }
        listOf("", "@", "name", "@a/b", "@a?b", "@a b", "@a@b", "a@b", "@..").forEach {
            assertFalse(it.isChannelHandle(), it)
        }
    }
}
