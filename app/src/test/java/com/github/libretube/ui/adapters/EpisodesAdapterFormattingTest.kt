package com.github.libretube.ui.adapters

import com.github.libretube.api.obj.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodesAdapterFormattingTest {
    @Test
    fun `episode rows show the Series name, or the channel, with the duration`() {
        assertEquals(
            "Tafsir · 48:12",
            episodeSubtitle(
                StreamItem(seriesName = "Tafsir", uploaderName = "Ch", duration = 2892),
            ),
        )
        assertEquals("Channel", episodeSubtitle(StreamItem(uploaderName = "Channel")))
        assertEquals("1:02:03", formatEpisodeDuration(3723))
        assertEquals("0:05", formatEpisodeDuration(5))
    }
}
