package com.github.libretube.shared.ui.channel

import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.ChannelTab
import com.github.libretube.api.obj.ChannelTabResponse
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.FakeYouTube
import com.github.libretube.shared.ui.browse.settle
import com.github.libretube.shared.ui.browse.uiScope
import com.github.libretube.shared.ui.browse.video
import com.github.libretube.shared.ui.browse.whileHeld
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelControllerTest {
    private val fixture = BrowseFixture()
    private val youTube = FakeYouTube(fixture)
    private val scope = uiScope()
    private val source =
        ChannelSource({ youTube.filtered }, fixture.userData, fixture.accessControl) { ids ->
            ids.map { it == "downloaded" }
        }

    @After fun tearDown() = fixture.close()

    private fun controller(id: String? = AllowedChannel, name: String? = null) =
        ChannelController(scope, source, ChannelQuery(id, name))

    private val controller = controller()

    private fun answer(channel: String = AllowedChannel, vararg videos: StreamItem) {
        youTube.answers["getChannel $channel"] =
            Channel(
                channel,
                "Name",
                relatedStreams = videos.toList(),
                tabs = listOf(ChannelTab("playlists", "data")),
            )
    }

    private fun ChannelController.show() {
        onShown()
        scope.settle()
    }

    private fun ids() = controller.tab?.state?.rows.orEmpty().map { it.id }

    private fun item(id: String, owner: String?, type: String = StreamItem.TYPE_PLAYLIST) =
        ContentItem(id, type, "", name = id, uploaderUrl = owner)

    private fun answerTab(next: String?, vararg items: ContentItem, page: String? = null) {
        val request = listOfNotNull("getChannelTab data", page).joinToString(" ")
        youTube.answers[request] = ChannelTabResponse(items.toList(), next)
    }

    @Test
    fun `a channel that isn't allowed shows nothing of itself`() {
        fixture.storage.allowlistEnabled = true
        answer(BlockedChannel, video("bad", BlockedChannel))
        val blocked = controller(BlockedChannel)
        blocked.show()
        assertTrue(blocked.state.isNotAllowed)
        assertNull(blocked.state.details)
        assertNull(blocked.tab)
    }

    @Test
    fun `a channel found by name must be allowed too`() {
        fixture.storage.allowlistEnabled = true
        youTube.answers["getChannelByName name"] = Channel(BlockedChannel, "Name")
        val blocked = controller(id = null, name = "name")
        blocked.show()
        assertTrue(blocked.state.isNotAllowed)
    }

    @Test
    fun `turning on the Allowlist hides the channel at once`() {
        answer(BlockedChannel, video("bad", BlockedChannel))
        val blocked = controller(BlockedChannel)
        blocked.show()
        assertEquals(1, blocked.tab?.state?.rows?.size)
        fixture.storage.allowlistEnabled = true
        scope.whileHeld {
            blocked.onShown()
            assertNull(blocked.state.details)
            assertNull(blocked.tab)
        }
        scope.settle()
        assertTrue(blocked.state.isNotAllowed)
    }

    @Test
    fun `a channel disappears when it is no longer an Allowed Channel, and can come back`() {
        fixture.storage.allowlistEnabled = true
        answer(AllowedChannel, video("a"))
        controller.show()
        assertEquals(listOf("a"), ids())
        fixture.allowedChannels -= AllowedChannel
        controller.show()
        assertTrue(controller.state.isNotAllowed)
        assertNull(controller.state.details)
        fixture.allowedChannels += AllowedChannel
        controller.show()
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `videos of other channels are hidden, the channel's own without an uploader are not`() {
        fixture.storage.allowlistEnabled = true
        answer(AllowedChannel, video("a"), video("own", null), video("bad", BlockedChannel))
        controller.show()
        assertEquals(listOf("a", "own"), ids())
        controller.show()
        assertEquals(listOf("a", "own"), ids())
        // what the audio-only default of the channel goes by
        assertEquals(AllowedChannel, controller.tab!!.state.rows.last().item.uploaderUrl)
    }

    @Test
    fun `other tabs are filtered, also after more was loaded or a channel was unsubscribed`() {
        fixture.storage.allowlistEnabled = true
        fixture.allowedChannels += "UC_OTHER"
        answer()
        answerTab(
            "2",
            item("own", null),
            item("other", "UC_OTHER"),
            item("bad", BlockedChannel),
            item(BlockedChannel, null, StreamItem.TYPE_CHANNEL),
        )
        answerTab(null, item("more", null), item("bad2", BlockedChannel), page = "2")
        controller.show()
        controller.selectTab(1)
        scope.settle()
        assertEquals(listOf("own", "other"), ids())
        controller.tab!!.loadMore()
        scope.settle()
        assertEquals(listOf("own", "other", "more"), ids())
        fixture.allowedChannels -= "UC_OTHER"
        controller.show()
        assertEquals(listOf("own", "more"), ids())
    }

    @Test
    fun `pages the Allowlist hides completely are skipped, but not forever`() {
        fixture.storage.allowlistEnabled = true
        answer()
        answerTab("2", item("bad", BlockedChannel))
        answerTab("2", item("bad", BlockedChannel), page = "2")
        controller.show()
        controller.selectTab(1)
        scope.settle()
        assertEquals(3, youTube.requests.count { it.startsWith("getChannelTab") })
        controller.tab!!.loadMore()
        scope.settle()
        assertEquals(3, youTube.requests.count { it.startsWith("getChannelTab") })
    }

    @Test
    fun `rules are kept under the channel's ID, never under a handle`() {
        youTube.answers["getChannel @handle"] = Channel(AllowedChannel, "Name")
        val byHandle = controller("@handle")
        scope.whileHeld {
            byHandle.onShown()
            assertNull(byHandle.state.details)
        }
        scope.settle()
        assertEquals(AllowedChannel, byHandle.state.details?.id)
        assertEquals(AllowedChannel, byHandle.state.details?.info?.id)

        youTube.answers["getChannel @handle"] = Channel(null, "Name")
        val unknown = controller("@handle")
        unknown.show()
        assertNull(unknown.state.details)
        assertTrue(unknown.state.hasFailed)
    }

    @Test
    fun `a failure can be retried and doesn't remove what is shown`() {
        controller.show()
        assertTrue(controller.state.hasFailed)
        answer(AllowedChannel, video("a"))
        controller.refresh()
        scope.settle()
        assertFalse(controller.state.hasFailed)
        youTube.answers.clear()
        controller.refresh()
        scope.settle()
        assertEquals(listOf("a"), ids())
        assertFalse(controller.state.isLoading)
    }

    @Test
    fun `a tab that failed can be retried and stays selected when refreshing`() {
        answer()
        controller.show()
        controller.selectTab(1)
        scope.settle()
        assertTrue(controller.tab!!.state.hasFailed)
        answerTab(null, item("a", null))
        controller.tab!!.retry()
        scope.settle()
        assertEquals(listOf("a"), ids())
        controller.refresh()
        scope.settle()
        assertEquals(1, controller.state.selectedTab)
        controller.selectTab(7)
        assertEquals(1, controller.state.selectedTab)
    }

    @Test
    fun `more videos are loaded without an uploader too`() {
        answer(AllowedChannel, video("a"))
        val first = youTube.answers.getValue("getChannel $AllowedChannel") as Channel
        youTube.answers["getChannel $AllowedChannel"] = first.copy(nextpage = "2")
        youTube.answers["getChannelNextPage $AllowedChannel 2"] =
            Channel(relatedStreams = listOf(video("b", null), video("a")))
        controller.show()
        controller.tab!!.loadMore()
        scope.settle()
        assertEquals(listOf("a", "b"), ids())
        controller.tab!!.loadMore()
        scope.settle()
        assertEquals(2, youTube.requests.size)
    }

    @Test
    fun `rows know what was watched and downloaded`() {
        answer(AllowedChannel, video("a"), video("downloaded"))
        controller.show()
        assertEquals(listOf(false, true), controller.tab!!.state.rows.map { it.isDownloaded })
        runBlocking { fixture.database.watchPositionDao().insert(WatchPosition("a", 5)) }
        controller.onWatchedChanged()
        scope.settle()
        assertEquals(5L, controller.tab!!.state.rows.first().positionMillis)
    }

    @Test
    fun `requests don't block the screen's thread`() {
        answer()
        runBlocking { source.channel(ChannelQuery(AllowedChannel, null)) }
        assertFalse(Thread.currentThread() in youTube.threads)
    }
}
