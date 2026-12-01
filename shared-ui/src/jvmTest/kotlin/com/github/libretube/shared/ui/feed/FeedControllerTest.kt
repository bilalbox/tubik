package com.github.libretube.shared.ui.feed

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.enums.ContentFilter
import com.github.libretube.repo.FeedRefresh
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.uiScope
import com.github.libretube.shared.ui.browse.whileHeld
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedControllerTest {
    private val fixture = BrowseFixture()
    private val settings = InMemorySettingsStore()
    private val scope = uiScope(Job())
    private val source = FeedSource(fixture.userData, fixture.accessControl, fixture.watchState)
    private val controller = FeedController(scope, source, settings)
    private val future = System.currentTimeMillis() + 1_000_000

    @After fun tearDown() = fixture.close()

    private fun settle() = runBlocking {
        while (scope.coroutineContext.job.children.any()) {
            scope.coroutineContext.job.children.forEach { it.join() }
        }
    }

    private fun video(
        id: String,
        channel: String = AllowedChannel,
        uploaded: Long = 100,
        series: String? = null,
        duration: Long = 100,
    ) =
        StreamItem(
            url = id,
            type = StreamItem.TYPE_STREAM,
            title = id,
            uploaderName = channel,
            uploaderUrl = channel,
            uploaded = uploaded,
            duration = duration,
            seriesId = series,
            views = id.length.toLong(),
        )

    private fun load(vararg videos: StreamItem, seenUntil: Long = 0) {
        controller.onFeed(videos.toList(), seenUntil)
        settle()
    }

    private fun change(block: FeedChoices.() -> FeedChoices) {
        controller.change(controller.choices.block())
        settle()
    }

    private fun ids() = controller.shown.rows.map { it.videoId }

    private fun setPosition(id: String, millis: Long) = runBlocking {
        fixture.database.watchPositionDao().insert(WatchPosition(id, millis))
    }

    private fun position(id: String) = runBlocking {
        fixture.database.watchPositionDao().findById(id)?.position
    }

    @Test
    fun `with the Allowlist on neither videos nor Episodes of other channels are visible`() {
        fixture.storage.allowlistEnabled = true
        load(video("good"), video("bad", BlockedChannel), video("series", BlockedChannel, 1, "s"))
        assertEquals(listOf("good"), ids())
        change { copy(episodes = true) }
        assertEquals(listOf("good"), ids())
        change { copy(seriesOnly = true) }
        assertEquals(emptyList<String>(), ids())
    }

    @Test
    fun `videos without a known channel are hidden while the Allowlist is on`() {
        fixture.storage.allowlistEnabled = true
        load(video("unknown").copy(uploaderUrl = null))
        assertEquals(emptyList<String>(), ids())
    }

    @Test
    fun `a feed cached without the Allowlist is filtered as soon as it is on`() {
        load(video("good"), video("bad", BlockedChannel))
        assertEquals(listOf("good", "bad"), ids())
        fixture.storage.allowlistEnabled = true
        scope.whileHeld {
            controller.onShown()
            // at once, before the cached feed has been filtered again
            assertFalse("bad" in ids())
        }
        settle()
        assertEquals(listOf("good"), ids())
    }

    @Test
    fun `videos leave when their channel is unsubscribed`() {
        fixture.storage.allowlistEnabled = true
        fixture.allowedChannels += BlockedChannel
        load(video("a"), video("b", BlockedChannel))
        assertEquals(listOf("a", "b"), ids())
        fixture.allowedChannels -= BlockedChannel
        controller.onShown()
        settle()
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `playing a group plays allowed videos only`() = runBlocking {
        fixture.storage.allowlistEnabled = true
        load(video("good"), video("bad", BlockedChannel))
        assertEquals(listOf("good"), controller.queueOf(FeedGroups.ALL).map { it.url })
    }

    @Test
    fun `a channel name alone doesn't let a blocked video through a group`() {
        fixture.storage.allowlistEnabled = true
        controller.onGroups(
            FeedGroups(listOf(SubscriptionGroup("g", listOf(BlockedChannel, AllowedChannel)))),
        )
        load(video("good"), video("bad", BlockedChannel))
        change { copy(group = 0) }
        assertEquals(listOf("good"), ids())
        assertFalse(controller.shown.hasUngrouped)
    }

    @Test
    fun `groups and ungrouped channels are told apart`() {
        load(video("a", "UC_A"), video("b", "UC_B"))
        assertFalse(controller.shown.hasUngrouped)
        controller.onGroups(FeedGroups(listOf(SubscriptionGroup("g", listOf("UC_A")))))
        settle()
        assertTrue(controller.shown.hasUngrouped)
        change { copy(group = 0) }
        assertEquals(listOf("a"), ids())
        change { copy(group = FeedGroups.UNGROUPED) }
        assertEquals(listOf("b"), ids())
    }

    @Test
    fun `a deleted group falls back to all videos`() {
        settings.putInt(PreferenceKeys.SELECTED_CHANNEL_GROUP, 3)
        val restored = FeedController(scope, source, settings)
        restored.onGroups(FeedGroups(listOf(SubscriptionGroup("g", emptyList()))))
        assertEquals(FeedGroups.ALL, restored.choices.group)
        assertEquals(FeedGroups.ALL, settings.getInt(PreferenceKeys.SELECTED_CHANNEL_GROUP, 9))
        assertEquals(FeedGroups.ALL, FeedGroups().valid(FeedGroups.UNGROUPED))
    }

    @Test
    fun `refreshing fetches only what is shown`() {
        val groups = FeedGroups(listOf(SubscriptionGroup("g", listOf("UC_A"))))
        val subscriptions = listOf(Subscription("/channel/UC_B", "b", verified = false))
        fun channels(refresh: FeedRefresh) = (refresh as FeedRefresh.OnlySome).channelIds.toList()
        assertEquals(FeedRefresh.All, groups.refreshOf(FeedGroups.ALL, subscriptions))
        assertEquals(listOf("UC_A"), channels(groups.refreshOf(0, subscriptions)))
        assertEquals(
            listOf("UC_B"),
            channels(groups.refreshOf(FeedGroups.UNGROUPED, subscriptions)),
        )
        assertEquals(FeedRefresh.All, groups.refreshOf(FeedGroups.UNGROUPED, null))
    }

    @Test
    fun `the chosen sort order and filters apply`() {
        val live = video("live", duration = -1)
        val short = video("short", duration = 20).copy(isShort = true)
        val soon = video("soon", uploaded = future)
        load(soon, video("aa", "C"), video("b", "D"), live, short)
        assertEquals(listOf("soon", "aa", "b", "live", "short"), ids())
        change { copy(showUpcoming = false, content = setOf(ContentFilter.VIDEOS)) }
        assertEquals(listOf("aa", "b"), ids())
        val expected =
            mapOf(
                FeedSort.NEWEST to listOf("aa", "b"),
                FeedSort.OLDEST to listOf("b", "aa"),
                FeedSort.MOST_VIEWS to listOf("aa", "b"),
                FeedSort.LEAST_VIEWS to listOf("b", "aa"),
                FeedSort.CHANNEL to listOf("aa", "b"),
                FeedSort.CHANNEL_REVERSED to listOf("b", "aa"),
            )
        expected.forEach { (sort, order) ->
            change { copy(sort = sort) }
            assertEquals(sort.name, order, ids())
        }
        change { copy(content = setOf(ContentFilter.LIVESTREAMS)) }
        assertEquals(listOf("live"), ids())
        change { copy(content = setOf(ContentFilter.SHORTS)) }
        assertEquals(listOf("short"), ids())
    }

    @Test
    fun `choices are stored under the keys the old screen used`() {
        change {
            copy(FeedSort.LEAST_VIEWS, true, false, setOf(ContentFilter.SHORTS), true, true)
        }
        assertEquals(3, settings.getInt(PreferenceKeys.FEED_SORT_ORDER, 0))
        assertTrue(settings.getBoolean(PreferenceKeys.HIDE_WATCHED_FROM_FEED, false))
        assertFalse(settings.getBoolean(PreferenceKeys.SHOW_UPCOMING_IN_FEED, true))
        assertTrue(settings.getBoolean(PreferenceKeys.FEED_EPISODES_MODE, false))
        assertTrue(settings.getBoolean(PreferenceKeys.EPISODES_SERIES_ONLY, false))
        assertEquals(
            setOf("SHORTS"),
            settings.getStringSet(PreferenceKeys.SELECTED_FEED_FILTERS, emptySet()),
        )
        assertEquals(controller.choices, FeedChoices.read(settings))
    }

    @Test
    fun `watched videos are hidden only when asked to`() {
        setPosition("seen", 100_000)
        load(video("seen"), video("new"))
        assertEquals(listOf("seen", "new"), ids())
        assertEquals(100_000L, controller.shown.rows.first().positionMillis)
        change { copy(hideWatched = true) }
        assertEquals(listOf("new"), ids())
    }

    @Test
    fun `a video in the channel feed and in a Series is listed once`() {
        load(video("twice"), video("twice", series = "s"))
        assertEquals(listOf("twice"), ids())
    }

    @Test
    fun `the caught up mark is above the newest video that was seen`() {
        load(video("new", uploaded = 300), video("seen", uploaded = 200), seenUntil = 200)
        assertEquals(1, controller.shown.caughtUpIndex)
        change { copy(sort = FeedSort.OLDEST) }
        assertNull(controller.shown.caughtUpIndex)
        change { copy(sort = FeedSort.NEWEST, episodes = true) }
        assertNull(controller.shown.caughtUpIndex)
        change { copy(episodes = false) }
        load(video("seen", uploaded = 200), seenUntil = 200)
        assertNull(controller.shown.caughtUpIndex)
        load(video("soon", uploaded = future), video("seen", uploaded = 200), seenUntil = 200)
        assertNull(controller.shown.caughtUpIndex)
    }

    @Test
    fun `Episodes are unwatched, newest first and neither live, short nor upcoming`() {
        setPosition("seen", 100_000)
        load(
            video("old", uploaded = 1),
            video("new", uploaded = 2),
            video("seen", uploaded = 3),
            video("live", uploaded = 4, duration = -1),
            video("soon", uploaded = future),
            video("short", uploaded = 5).copy(isShort = true),
            video("series", uploaded = 6, series = "s"),
        )
        change { copy(episodes = true) }
        assertEquals(listOf("series", "new", "old"), ids())
        change { copy(seriesOnly = true) }
        assertEquals(listOf("series"), ids())
    }

    @Test
    fun `marking an episode as watched can be undone`() {
        setPosition("a", 10_000)
        load(video("a"), video("b"))
        change { copy(episodes = true) }
        controller.markWatched(controller.shown.rows.first { it.videoId == "a" })
        assertEquals(listOf("b"), ids())
        settle()
        assertEquals(listOf("b"), ids())
        assertEquals(Long.MAX_VALUE, position("a"))

        assertNotNull(controller.undoable)
        controller.undo()
        settle()
        assertEquals(setOf("a", "b"), ids().toSet())
        assertEquals(10_000L, position("a"))
        assertNull(controller.undoable)
    }

    @Test
    fun `an episode marked as unwatched elsewhere comes back`() {
        load(video("a"))
        change { copy(episodes = true) }
        controller.markWatched(controller.shown.rows.single())
        settle()
        runBlocking { fixture.database.watchPositionDao().deleteByVideoId("a") }
        controller.onShown()
        settle()
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `an episode that could not be marked comes back`() {
        load(video("a"))
        change { copy(episodes = true) }
        fixture.breakDatabase()
        controller.markWatched(controller.shown.rows.single())
        settle()
        assertNull(controller.undoable)
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `a dismissed snackbar ends only its own undo`() {
        load(video("a"), video("b"))
        change { copy(episodes = true) }
        controller.markWatched(controller.shown.rows.first())
        settle()
        val first = controller.undoable!!
        controller.markWatched(controller.shown.rows.first())
        settle()
        controller.onUndoDismissed(first)
        assertNotNull(controller.undoable)
        controller.onUndoDismissed(controller.undoable!!)
        assertNull(controller.undoable)
    }

    @Test
    fun `the list restarts for a new feed, mode or group, but not for a filter`() {
        load(video("a"))
        assertEquals(0, controller.restarts)
        change { copy(hideWatched = true) }
        assertEquals(0, controller.restarts)
        change { copy(episodes = true) }
        assertEquals(1, controller.restarts)
        load(video("b"))
        assertEquals(2, controller.restarts)
    }

    @Test
    fun `the same feed again changes nothing`() {
        val feed = listOf(video("new", uploaded = 300), video("seen", uploaded = 200))
        controller.onFeed(feed, seenUntil = 200)
        settle()
        controller.onFeed(feed, seenUntil = 300)
        settle()
        assertEquals(1, controller.shown.caughtUpIndex)
        assertEquals(0, controller.restarts)
    }

    @Test
    fun `an empty list only counts as empty once something was loaded or failed`() {
        fun isWaiting(isLoaded: Boolean, loading: FeedLoading) =
            FeedState(FeedRows(isLoaded = isLoaded), FeedChoices(), loading = loading).isWaiting
        assertTrue(isWaiting(isLoaded = false, FeedLoading()))
        assertTrue(isWaiting(isLoaded = true, FeedLoading(isLoading = true)))
        assertFalse(isWaiting(isLoaded = true, FeedLoading()))
        assertFalse(isWaiting(isLoaded = false, FeedLoading(hasFailed = true)))
    }
}
