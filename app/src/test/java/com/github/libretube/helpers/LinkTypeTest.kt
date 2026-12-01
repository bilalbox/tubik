package com.github.libretube.helpers

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import com.github.libretube.constants.IntentData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LinkTypeTest {
    private fun of(url: String) = IntentHelper.resolveType(url.toUri())

    @Test
    fun `a handle is a channel and not a video`() {
        listOf(
                "https://www.youtube.com/@name",
                "https://youtube.com/@name/videos",
                "https://m.youtube.com/@name/?si=a",
            )
            .forEach {
                val intent = of(it)
                assertEquals(it, "@name", intent.getStringExtra(IntentData.channelName))
                assertNull(it, intent.getStringExtra(IntentData.videoId))
            }
    }

    @Test
    fun `other links lead where they did`() {
        val id = "abcdefghij-"
        listOf("watch?v=$id", "shorts/$id", "live/$id", "embed/$id").forEach {
            val intent = of("https://www.youtube.com/$it")
            assertEquals(it, id, intent.getStringExtra(IntentData.videoId))
            assertNull(it, intent.getStringExtra(IntentData.channelName))
        }
        listOf("c", "user").forEach {
            val intent = of("https://www.youtube.com/$it/name")
            assertEquals("name", intent.getStringExtra(IntentData.channelName))
        }
        val channel = of("https://www.youtube.com/channel/UC1")
        assertEquals("UC1", channel.getStringExtra(IntentData.channelId))
        val playlist = of("https://www.youtube.com/playlist?list=PL1")
        assertEquals("PL1", playlist.getStringExtra(IntentData.playlistId))
        val search = of("https://www.youtube.com/results?search_query=a")
        assertEquals("a", search.getStringExtra(IntentData.query))
        val videos = of("https://www.youtube.com/watch_videos?video_ids=a,b")
        assertEquals(
            listOf("a", "b"),
            videos.getStringArrayExtra(IntentData.videoIds)?.toList(),
        )
    }

    @Test
    fun `other apps can open handles here`() {
        val context = RuntimeEnvironment.getApplication()
        fun handler(uri: Uri) =
            Intent(Intent.ACTION_VIEW, uri)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(context.packageName)
                .resolveActivity(context.packageManager)
        listOf("www.youtube.com", "youtube.com", "m.youtube.com").forEach {
            assertNotNull(it, handler("https://$it/@name".toUri()))
        }
        assertNull(handler("https://www.youtube.com/redirect?q=a".toUri()))
        assertNull(handler("https://a.example/@name".toUri()))
    }
}
