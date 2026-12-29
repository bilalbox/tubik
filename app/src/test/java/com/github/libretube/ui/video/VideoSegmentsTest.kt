package com.github.libretube.ui.video

import android.content.res.Configuration
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.github.libretube.api.obj.Segment
import com.github.libretube.shared.ui.controls.VideoAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VideoSegmentsTest : VideoPlayerFixture() {
    private val controls
        get() = view.controls.state

    private fun segment(start: Float, end: Float, type: String = Segment.TYPE_SKIP) =
        Segment(
            uuid = "$type$start",
            actionType = type,
            category = "sponsor",
            locked = 0,
            segment = listOf(start, end),
            videoDuration = 60.0,
            votes = 1,
        )

    private val sponsor = listOf(segment(0f, 12f))

    private fun tell(videoId: String, segments: List<Segment>? = null) {
        video.tell(videoId, segments)
        settle()
    }

    private fun toggle() {
        view.controls.show()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Toggle SponsorBlock").performClick()
        settle()
    }

    @Test
    fun `a segment can be skipped, unless the user turned that off`() {
        open()
        assertNull(controls.sponsorBlock)
        tell("one", sponsor)
        assertTrue(controls.canSkipSegment)
        assertEquals(true, controls.sponsorBlock)
        assertEquals(listOf(0L..12_000L), controls.marks.segments)
        assertEquals(48_000L, controls.shortenedMillis)
        toggle()
        assertFalse(controls.canSkipSegment)
        assertEquals(false, controls.sponsorBlock)
        toggle()
        view.onAction(VideoAction.SKIP_SEGMENT)
        assertTrue("seek 12000" in video.events)
    }

    @Test
    fun `muted parts, highlights and labels can't be skipped`() {
        open()
        val others = listOf("mute", Segment.TYPE_FULL, Segment.TYPE_HIGHLIGHT)
        tell("one", others.map { segment(0f, 12f, it) })
        assertFalse(controls.canSkipSegment)
        assertNull(controls.sponsorBlock)
        assertEquals("sponsor", checkNotNull(layer.screen).page.details.state.label)
    }

    @Test
    fun `the segments and the switch stay when the same video is loaded again or turned`() {
        open()
        tell("one", sponsor)
        toggle()
        video.load(streams.copy(title = "New link"))
        settle()
        assertEquals(false, controls.sponsorBlock)
        rotate(Configuration.ORIENTATION_LANDSCAPE)
        assertEquals(false, controls.sponsorBlock)
    }

    @Test
    fun `the next video starts without segments and with the switch on`() {
        open()
        tell("one", sponsor)
        toggle()
        tell("two")
        assertNull(controls.sponsorBlock)
        assertFalse(controls.canSkipSegment)
        // they may be known before the rest of the video
        tell("two", sponsor)
        video.load(streams)
        settle()
        assertTrue(controls.canSkipSegment)
    }

    @Test
    fun `the segments of a video that is already playing are shown`() {
        VideoSession.connector = { _, request, onConnected ->
            val playing = FakeVideo(request).also { connections += it }
            playing.tell("one", sponsor)
            onConnected(playing)
        }
        open()
        assertTrue(controls.canSkipSegment)
    }
}
