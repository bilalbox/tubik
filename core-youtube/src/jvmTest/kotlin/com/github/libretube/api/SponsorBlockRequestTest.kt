package com.github.libretube.api

import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.SegmentData
import com.github.libretube.extensions.sha256Sum
import java.lang.reflect.Proxy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockRequestTest {
    private val sponsor =
        Segment(
            uuid = "s",
            actionType = "skip",
            category = "sponsor",
            locked = 0,
            segment = listOf(1f, 2f),
            videoDuration = 60.0,
            votes = 1,
        )
    private var asked = emptyList<Any?>()

    private fun server(vararg answer: SegmentData) =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(ExternalApi::class.java),
        ) { _, _, args ->
            // the last one is the continuation
            asked = args.dropLast(1)
            answer.toList()
        } as ExternalApi

    @Test
    fun `asks for what can be skipped, the highlight and the label, without naming the video`() =
        runTest {
            val other = SegmentData(videoID = "other", segments = listOf(sponsor.copy(uuid = "o")))
            val server = server(other, SegmentData(videoID = "video", segments = listOf(sponsor)))
            assertEquals(listOf("s"), server.segmentsOf("video").map { it.uuid })
            val (prefix, categories, types) = asked
            assertEquals("video".sha256Sum().take(4), prefix)
            assertTrue((categories as List<*>).containsAll(listOf("sponsor", "poi_highlight")))
            assertEquals(listOf("skip", "poi", "full"), types)
        }

    @Test
    fun `most videos have no segments`() = runTest {
        assertEquals(emptyList<Segment>(), server().segmentsOf("video"))
        val other = SegmentData(videoID = "other", segments = listOf(sponsor))
        assertEquals(emptyList<Segment>(), server(other).segmentsOf("video"))
    }
}
