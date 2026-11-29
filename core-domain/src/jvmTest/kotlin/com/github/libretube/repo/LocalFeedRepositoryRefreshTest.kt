package com.github.libretube.repo

import com.github.libretube.api.obj.Subscription
import com.github.libretube.enums.ContentFilter
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs

class LocalFeedRepositoryRefreshTest {

    @Test
    fun `channel-tab-to-rss fallback uses rss items and applies content filters when tabs are empty`() =
        runBlocking {
            val store = FakeLocalFeedStore(subscribedChannelIds = listOf("channel-empty-tabs"))
            val source = FakeChannelFeedSource()
            source.rssByChannel["channel-empty-tabs"] = {
                ChannelFeedRss(
                    name = "Empty Tabs RSS",
                    items =
                        listOf(
                            ChannelFeedEntry(
                                streamItem(
                                    "rss-video",
                                    "channel-empty-tabs",
                                    uploaded = nowMillis - 1_000L,
                                    isShort = false,
                                ),
                            ),
                            ChannelFeedEntry(
                                streamItem(
                                    "rss-short",
                                    "channel-empty-tabs",
                                    uploaded = nowMillis - 1_500L,
                                    isShort = true,
                                ),
                            ),
                        ),
                )
            }
            source.detailsByChannel["channel-empty-tabs"] = {
                singleVideosTabDetails("Empty Tabs Channel")
            }
            val preferences =
                FakeFeedPreferences(
                    enabledFilters = setOf(ContentFilter.VIDEOS, ContentFilter.LIVESTREAMS),
                )
            val repository =
                createRepository(store = store, source = source, preferences = preferences)

            val feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(listOf("rss-video"), feed.map { it.url })
        }

    @Test
    fun `channel-tab-to-rss fallback uses rss items when channel details fail`() = runBlocking {
        val store = FakeLocalFeedStore(subscribedChannelIds = listOf("channel-failed-details"))
        val source = FakeChannelFeedSource()
        source.rssByChannel["channel-failed-details"] = {
            ChannelFeedRss(
                name = "Failed Details RSS",
                items =
                    listOf(
                        ChannelFeedEntry(
                            streamItem(
                                "rss-fallback",
                                "channel-failed-details",
                                uploaded = nowMillis - 2_000L,
                                uploaderName = null,
                            ),
                        ),
                    ),
            )
        }
        source.detailsByChannel["channel-failed-details"] = {
            error("channel details unavailable")
        }
        val repository = createRepository(store = store, source = source)

        val feed = repository.getFeed(FeedRefresh.Automatically)

        assertEquals(listOf("rss-fallback"), feed.map { it.url })
        assertEquals("Failed Details RSS", feed.single().uploaderName)
    }

    @Test
    fun `tab items prefer untranslated rss title, inherit missing rss upload date, and drop unavailable items`() =
        runBlocking {
            val store = FakeLocalFeedStore(subscribedChannelIds = listOf("channel-a"))
            val source = FakeChannelFeedSource()
            source.rssByChannel["channel-a"] = {
                ChannelFeedRss(
                    name = "Channel A",
                    items =
                        listOf(
                            ChannelFeedEntry(
                                streamItem(
                                    videoId = "short-1",
                                    title = "Original Untranslated Title",
                                    uploaded = nowMillis - 3_000L,
                                    uploadedDate = "2023-11-14",
                                ),
                            ),
                        ),
                )
            }
            source.detailsByChannel["channel-a"] = {
                ChannelFeedDetails(
                    name = "Channel A",
                    avatarUrl = "https://img/channel-a.png",
                    isVerified = true,
                    tabs =
                        listOf(
                            ChannelFeedTab(listOf(ChannelTabs.SHORTS)) {
                                listOf(
                                    ChannelFeedEntry(
                                        streamItem(
                                            videoId = "short-1",
                                            title = "Translated Title",
                                            uploaded = -1L,
                                            uploadedDate = null,
                                            isShort = true,
                                        ),
                                        isAvailable = true,
                                    ),
                                    ChannelFeedEntry(
                                        streamItem(
                                            videoId = "members-only",
                                            uploaded = nowMillis - 1_000L,
                                        ),
                                        isAvailable = false,
                                    ),
                                )
                            },
                        ),
                )
            }
            val repository = createRepository(store = store, source = source)

            val feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(1, feed.size)
            val item = feed.single()
            assertEquals("short-1", item.url)
            assertEquals("Original Untranslated Title", item.title)
            assertEquals(nowMillis - 3_000L, item.uploaded)
            assertEquals("https://img/channel-a.png", item.uploaderAvatar)
        }

    @Test
    fun `failing channel tabs with empty rss rethrows failure when feed remains empty`() =
        runBlocking {
            val store = FakeLocalFeedStore(subscribedChannelIds = listOf("channel-a"))
            val source = FakeChannelFeedSource()
            source.detailsByChannel["channel-a"] = {
                ChannelFeedDetails(
                    name = "Channel A",
                    avatarUrl = null,
                    isVerified = false,
                    tabs =
                        listOf(
                            ChannelFeedTab(listOf(ChannelTabs.VIDEOS)) {
                                throw IllegalStateException("tab boom")
                            },
                        ),
                )
            }
            val preferences = FakeFeedPreferences(lastLocalFeedRefreshTimestampMillis = 123L)
            val repository =
                createRepository(store = store, source = source, preferences = preferences)

            val failure = runCatching {
                repository.getFeed(FeedRefresh.Automatically)
            }
                .exceptionOrNull()

            assertEquals("tab boom", failure?.message)
            assertEquals(123L, preferences.lastLocalFeedRefreshTimestampMillis)
        }

    @Test
    fun `time-window filtering drops stale videos when recent exist and falls back for low-cadence`() =
        runBlocking {
            val store =
                FakeLocalFeedStore(
                    subscribedChannelIds = listOf("active-channel", "low-cadence-channel"),
                )
            val source = FakeChannelFeedSource()
            source.detailsByChannel["active-channel"] = {
                singleVideosTabDetails(
                    "Active Channel",
                    ChannelFeedEntry(
                        streamItem(
                            "active-recent",
                            "active-channel",
                            uploaded = minimumDateMillis + 1_000L,
                        ),
                    ),
                    ChannelFeedEntry(
                        streamItem(
                            "active-unknown",
                            "active-channel",
                            uploaded = -1L,
                            uploadedDate = null,
                        ),
                    ),
                    ChannelFeedEntry(
                        streamItem(
                            "active-old",
                            "active-channel",
                            uploaded = minimumDateMillis - 1_000L,
                        ),
                    ),
                )
            }
            val lowCadenceEntries =
                (1..17).map { index ->
                    ChannelFeedEntry(
                        streamItem(
                            videoId = "low-$index",
                            channelId = "low-cadence-channel",
                            uploaded = minimumDateMillis - index * 1_000L,
                        ),
                    )
                }
            source.detailsByChannel["low-cadence-channel"] = {
                singleVideosTabDetails("Low Cadence", *lowCadenceEntries.toTypedArray())
            }
            val repository = createRepository(store = store, source = source)

            val feed = repository.getFeed(FeedRefresh.Automatically)
            val byChannel = feed.groupBy { it.uploaderUrl }

            assertEquals(
                listOf("active-recent", "active-unknown"),
                byChannel.getValue("active-channel").map { it.url },
            )
            assertEquals(
                (1..15).map { "low-$it" },
                byChannel.getValue("low-cadence-channel").map { it.url },
            )
        }

    @Test
    fun `progress, subscription metadata, item updates, and channel removal work through FeedRepository`() =
        runBlocking {
            val store = FakeLocalFeedStore(subscribedChannelIds = listOf("channel-a"))
            val source = FakeChannelFeedSource()
            source.detailsByChannel["channel-a"] = {
                singleVideosTabDetails(
                    "Updated Name",
                    ChannelFeedEntry(streamItem("vid-a", "channel-a")),
                    avatarUrl = "https://img/updated.png",
                    isVerified = true,
                )
            }
            val repository = createRepository(store = store, source = source)
            val progressEvents = mutableListOf<FeedProgress>()

            repository.getFeed(FeedRefresh.All) { progressEvents.add(it) }

            assertEquals(listOf(FeedProgress(0, 1), FeedProgress(1, 1)), progressEvents)
            assertEquals(
                listOf(Subscription("channel-a", "Updated Name", "https://img/updated.png", true)),
                store.updatedSubscriptions,
            )

            repository.submitFeedItemChange(
                feedDbItem("vid-a", uploaderUrl = "channel-a", title = "Edited Title"),
            )
            assertEquals(
                "Edited Title",
                repository.getFeed(FeedRefresh.Automatically).single().title,
            )

            repository.removeChannel("channel-a")
            assertNull(store.getFeedItems().firstOrNull())
        }

    @Test
    fun `partial missing-channel refresh at hour 23 does not advance refresh timestamp so hour 25 runs full refresh`() =
        runBlocking {
            val store =
                FakeLocalFeedStore(
                    subscribedChannelIds = listOf("channel-a", "channel-b"),
                    initialFeedItems =
                        listOf(
                            feedDbItem(
                                "cached-a",
                                uploaderUrl = "channel-a",
                                uploaded = nowMillis - 1_000L,
                            ),
                        ),
                )
            val source = FakeChannelFeedSource()
            source.detailsByChannel["channel-a"] = {
                singleVideosTabDetails(
                    "Channel A",
                    ChannelFeedEntry(
                        streamItem(
                            "fresh-a",
                            "channel-a",
                            uploaded = nowMillis + Duration.ofHours(24).toMillis(),
                        ),
                    ),
                )
            }
            source.detailsByChannel["channel-b"] = {
                singleVideosTabDetails(
                    "Channel B",
                    ChannelFeedEntry(
                        streamItem(
                            "vid-b",
                            "channel-b",
                            uploaded = nowMillis + Duration.ofHours(22).toMillis(),
                        ),
                    ),
                )
            }
            val preferences = FakeFeedPreferences(lastLocalFeedRefreshTimestampMillis = nowMillis)
            val hour23Millis = nowMillis + Duration.ofHours(23).toMillis()
            val clock = MutableClock(hour23Millis)
            val repository =
                createRepository(
                    store = store,
                    source = source,
                    preferences = preferences,
                    clock = clock,
                )

            val hour23Feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(listOf("vid-b", "cached-a"), hour23Feed.map { it.url })
            assertEquals(listOf("channel-b"), source.fetchedDetailsChannels)
            assertEquals(nowMillis, preferences.lastLocalFeedRefreshTimestampMillis)

            source.fetchedDetailsChannels.clear()
            val hour25Millis = nowMillis + Duration.ofHours(25).toMillis()
            clock.nowMillis = hour25Millis

            val hour25Feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(listOf("channel-a", "channel-b"), source.fetchedDetailsChannels.sorted())
            assertEquals(hour25Millis, preferences.lastLocalFeedRefreshTimestampMillis)
            assertEquals(listOf("fresh-a", "vid-b", "cached-a"), hour25Feed.map { it.url })
        }

    @Test
    fun `multi-channel refresh scans cached feed items in O(1) calls instead of once per channel`() =
        runBlocking {
            val channels = (1..6).map { "channel-$it" }
            val cachedChannels = channels.take(3)
            val uncachedChannels = channels.drop(3)
            val store =
                FakeLocalFeedStore(
                    subscribedChannelIds = channels,
                    initialFeedItems =
                        cachedChannels.mapIndexed { index, channelId ->
                            feedDbItem(
                                videoId = "newest-$channelId",
                                uploaderUrl = channelId,
                                uploaded = nowMillis - (index + 1) * 1_000L,
                            )
                        },
                )
            val source = FakeChannelFeedSource()
            cachedChannels.forEach { id ->
                source.rssByChannel[id] = { singleRssFeed(id, "newest-$id") }
            }
            uncachedChannels.forEach { id ->
                source.detailsByChannel[id] = {
                    singleVideosTabDetails(
                        "Name $id",
                        ChannelFeedEntry(streamItem("fresh-$id", id, uploaded = nowMillis - 500L)),
                    )
                }
            }
            val preferences =
                FakeFeedPreferences(lastLocalFeedRefreshTimestampMillis = nowMillis - oneDayMillis)
            val repository =
                createRepository(store = store, source = source, preferences = preferences)

            repository.getFeed(FeedRefresh.Automatically)

            // 1 call before refresh to plan & precompute cachedUploaderIds, 1 call after to read
            // the updated feed.
            assertEquals(2, store.getFeedItemsCalls.get())
            assertEquals(uncachedChannels, source.fetchedDetailsChannels.sorted())

            store.getFeedItemsCalls.set(0)
            source.fetchedDetailsChannels.clear()
            uncachedChannels.forEach { id ->
                source.rssByChannel[id] = { singleRssFeed(id, "fresh-$id", nowMillis - 500L) }
            }

            repository.getFeed(FeedRefresh.All)

            assertEquals(2, store.getFeedItemsCalls.get())
            assertTrue(source.fetchedDetailsChannels.isEmpty())
        }
}
