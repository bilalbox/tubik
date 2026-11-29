package com.github.libretube.repo

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFeedRepositoryTest {

    @Test
    fun `automatic open with subscriptions and an empty cache refreshes those channels`() =
        runBlocking {
            val store = FakeLocalFeedStore(subscribedChannelIds = listOf("channel-a", "channel-b"))
            val source = FakeChannelFeedSource()
            source.detailsByChannel["channel-a"] = {
                singleVideosTabDetails(
                    "Channel A",
                    ChannelFeedEntry(streamItem("vid-a", "channel-a")),
                )
            }
            source.detailsByChannel["channel-b"] = {
                singleVideosTabDetails(
                    "Channel B",
                    ChannelFeedEntry(
                        streamItem("vid-b", "channel-b", uploaded = nowMillis - 2_000L),
                    ),
                )
            }
            val preferences =
                FakeFeedPreferences(lastLocalFeedRefreshTimestampMillis = nowMillis - 100L)
            val repository =
                createRepository(store = store, source = source, preferences = preferences)

            val feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(listOf("vid-a", "vid-b"), feed.map { it.url })
            assertEquals(listOf("channel-a", "channel-b"), source.fetchedDetailsChannels.sorted())
            assertEquals(nowMillis, preferences.lastLocalFeedRefreshTimestampMillis)
        }

    @Test
    fun `automatic open keeps a fresh feed that already covers every subscription`() = runBlocking {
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
                        feedDbItem(
                            "cached-b",
                            uploaderUrl = "channel-b",
                            uploaded = nowMillis - 2_000L,
                        ),
                    ),
            )
        val source = FakeChannelFeedSource()
        val preferences =
            FakeFeedPreferences(
                lastLocalFeedRefreshTimestampMillis = nowMillis - (oneDayMillis - 1),
            )
        val repository = createRepository(store = store, source = source, preferences = preferences)

        val feed = repository.getFeed(FeedRefresh.Automatically)

        assertEquals(listOf("cached-a", "cached-b"), feed.map { it.url })
        assertTrue(source.fetchedDetailsChannels.isEmpty())
    }

    @Test
    fun `automatic open refetches every subscription once cache is stale and cleans up expired items`() =
        runBlocking {
            val store =
                FakeLocalFeedStore(
                    subscribedChannelIds = listOf("channel-a"),
                    initialFeedItems =
                        listOf(
                            feedDbItem(
                                "expired-vid",
                                uploaderUrl = "channel-a",
                                uploaded = minimumDateMillis - 5_000L,
                            ),
                            feedDbItem(
                                "unknown-date-vid",
                                uploaderUrl = "channel-a",
                                uploaded = -1L,
                            ),
                        ),
                )
            val source = FakeChannelFeedSource()
            source.detailsByChannel["channel-a"] = {
                singleVideosTabDetails(
                    "Channel A",
                    ChannelFeedEntry(streamItem("fresh-vid", "channel-a")),
                )
            }
            val preferences =
                FakeFeedPreferences(lastLocalFeedRefreshTimestampMillis = nowMillis - oneDayMillis)
            val repository =
                createRepository(store = store, source = source, preferences = preferences)

            val feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(listOf("fresh-vid", "unknown-date-vid"), feed.map { it.url })
            assertEquals(listOf("channel-a"), source.fetchedDetailsChannels)
            assertEquals(nowMillis, preferences.lastLocalFeedRefreshTimestampMillis)
        }

    @Test
    fun `automatic open fetches a newly subscribed channel even when the rest of the feed is fresh`() =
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
            source.detailsByChannel["channel-b"] = {
                singleVideosTabDetails(
                    "Channel B",
                    ChannelFeedEntry(
                        streamItem("new-b", "channel-b", uploaded = nowMillis - 2_000L),
                    ),
                )
            }
            val preferences = FakeFeedPreferences(lastLocalFeedRefreshTimestampMillis = nowMillis)
            val repository =
                createRepository(store = store, source = source, preferences = preferences)

            val feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(listOf("cached-a", "new-b"), feed.map { it.url })
            assertEquals(listOf("channel-b"), source.fetchedDetailsChannels)
        }

    @Test
    fun `full refresh reloads every subscription and prunes unsubscribed channels`() = runBlocking {
        val store =
            FakeLocalFeedStore(
                subscribedChannelIds = listOf("channel-a"),
                initialFeedItems =
                    listOf(
                        feedDbItem(
                            "cached-a",
                            uploaderUrl = "channel-a",
                            uploaded = nowMillis - 5_000L,
                        ),
                        feedDbItem(
                            "unsub-z",
                            uploaderUrl = "channel-z",
                            uploaded = nowMillis - 1_000L,
                        ),
                    ),
            )
        val source = FakeChannelFeedSource()
        source.detailsByChannel["channel-a"] = {
            singleVideosTabDetails(
                "Channel A",
                ChannelFeedEntry(streamItem("reloaded-a", "channel-a")),
            )
        }
        val preferences = FakeFeedPreferences(lastLocalFeedRefreshTimestampMillis = nowMillis)
        val repository = createRepository(store = store, source = source, preferences = preferences)

        val feed = repository.getFeed(FeedRefresh.All)

        assertEquals(listOf("reloaded-a", "cached-a"), feed.map { it.url })
        assertEquals(listOf("channel-a"), source.fetchedDetailsChannels)
    }

    @Test
    fun `only-some refresh fetches requested channels without pruning other cached channels`() =
        runBlocking {
            val store =
                FakeLocalFeedStore(
                    subscribedChannelIds = listOf("channel-a", "channel-b"),
                    initialFeedItems =
                        listOf(
                            feedDbItem(
                                "cached-a",
                                uploaderUrl = "channel-a",
                                uploaded = nowMillis - 5_000L,
                            ),
                        ),
                )
            val source = FakeChannelFeedSource()
            source.detailsByChannel["channel-b"] = {
                singleVideosTabDetails(
                    "Channel B",
                    ChannelFeedEntry(
                        streamItem("vid-b", "channel-b", uploaded = nowMillis - 2_000L),
                    ),
                )
            }
            val repository = createRepository(store = store, source = source)

            val feed = repository.getFeed(FeedRefresh.OnlySome(listOf("channel-b")))

            assertEquals(listOf("vid-b", "cached-a"), feed.map { it.url })
            assertEquals(listOf("channel-b"), source.fetchedDetailsChannels)
        }

    @Test
    fun `rss short-circuit skips channel details when newest rss video is already stored and recent`() =
        runBlocking {
            val store =
                FakeLocalFeedStore(
                    subscribedChannelIds = listOf("channel-a"),
                    initialFeedItems =
                        listOf(
                            feedDbItem(
                                "newest-a",
                                uploaderUrl = "channel-a",
                                uploaded = nowMillis - 1_000L,
                            ),
                        ),
                )
            val source = FakeChannelFeedSource()
            source.rssByChannel["channel-a"] = {
                ChannelFeedRss(
                    name = "Channel A",
                    items =
                        listOf(
                            ChannelFeedEntry(
                                streamItem("newest-a", "channel-a", uploaded = nowMillis - 1_000L),
                            ),
                        ),
                )
            }
            val repository = createRepository(store = store, source = source)

            val feed = repository.getFeed(FeedRefresh.All)

            assertEquals(listOf("newest-a"), feed.map { it.url })
            assertTrue(source.fetchedDetailsChannels.isEmpty())
        }

    @Test
    fun `channel with no rss dates or uncached older rss uploads still fetches channel tabs`() =
        runBlocking {
            val store =
                FakeLocalFeedStore(
                    subscribedChannelIds = listOf("channel-no-rss-dates", "channel-uncached"),
                    initialFeedItems =
                        listOf(
                            feedDbItem(
                                "existing-a",
                                uploaderUrl = "channel-no-rss-dates",
                                uploaded = nowMillis - 5_000L,
                            ),
                        ),
                )
            val source = FakeChannelFeedSource()
            source.rssByChannel["channel-no-rss-dates"] = {
                ChannelFeedRss(
                    items =
                        listOf(
                            ChannelFeedEntry(
                                streamItem("undated-rss", uploaded = -1L, uploadedDate = null),
                            ),
                        ),
                )
            }
            source.rssByChannel["channel-uncached"] = {
                ChannelFeedRss(
                    items =
                        listOf(
                            ChannelFeedEntry(
                                streamItem("old-rss", uploaded = minimumDateMillis - 10_000L),
                            ),
                        ),
                )
            }
            source.detailsByChannel["channel-no-rss-dates"] = {
                singleVideosTabDetails(
                    "Channel No Dates",
                    ChannelFeedEntry(
                        streamItem("tab-1", "channel-no-rss-dates", uploaded = nowMillis - 1_000L),
                    ),
                )
            }
            source.detailsByChannel["channel-uncached"] = {
                singleVideosTabDetails(
                    "Channel Uncached",
                    ChannelFeedEntry(
                        streamItem("tab-2", "channel-uncached", uploaded = nowMillis - 2_000L),
                    ),
                )
            }
            val repository = createRepository(store = store, source = source)

            val feed = repository.getFeed(FeedRefresh.Automatically)

            assertEquals(listOf("tab-1", "tab-2", "existing-a"), feed.map { it.url })
            assertEquals(
                listOf("channel-no-rss-dates", "channel-uncached"),
                source.fetchedDetailsChannels.sorted(),
            )
        }
}
