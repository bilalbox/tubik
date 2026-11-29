package com.github.libretube.api

import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.SearchResult
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Migrated Allowlist search test suite; long test methods and descriptive names kept intact.
@Suppress("LongMethod", "MaxLineLength")
class AllowlistMediaServiceRepositorySearchTest {

    @Test
    fun `when Allowlist is on, getSuggestions returns only matching Allowed Channel names, allowed local feed titles, and local search history without global autocomplete calls`() =
        runBlocking {
            val fake = FakeMediaServiceRepository()
            val subscriptions =
                listOf(
                    Subscription(url = "UC_ALLOWED_1", name = "SciShow Kids", verified = true),
                    Subscription(
                        url = "UC_ALLOWED_2",
                        name = "National Geographic Kids",
                        verified = true,
                    ),
                    Subscription(
                        url = "UC_BLOCKED",
                        name = "Sci-Fi Music Channel",
                        verified = false,
                    ),
                )
            val localFeed =
                listOf(
                    StreamItem(
                        url = "v1",
                        title = "Science of Volcanoes",
                        uploaderUrl = "UC_ALLOWED_1",
                    ),
                    StreamItem(
                        url = "v2",
                        title = "Fun with Magnets and Science",
                        uploaderUrl = "UC_ALLOWED_2",
                    ),
                    StreamItem(url = "v3", title = "SciShow Kids", uploaderUrl = "UC_ALLOWED_1"),
                    StreamItem(
                        url = "v4",
                        title = "Blocked Science Video",
                        uploaderUrl = "UC_BLOCKED",
                    ),
                    StreamItem(url = "v5", title = "Cute Puppies", uploaderUrl = "UC_ALLOWED_1"),
                )
            val localHistory = listOf("science experiments", "dinosaur facts")

            val allowlistRepo =
                AllowlistMediaServiceRepository(
                    delegate = fake,
                    accessControl = testAccessControl(enabled = { true }),
                    getAllowedSubscriptions = { subscriptions },
                    getLocalFeedItems = { localFeed },
                    getLocalSearchHistory = { localHistory },
                )

            val suggestions = allowlistRepo.getSuggestions("sci")
            assertEquals(0, fake.suggestionCalls)
            assertEquals(
                listOf(
                    "SciShow Kids",
                    "Science of Volcanoes",
                    "science experiments",
                    "Fun with Magnets and Science",
                ),
                suggestions,
            )
            assertTrue(allowlistRepo.getSuggestions("   ").isEmpty())
            assertEquals(0, fake.suggestionCalls)

            val unrestrictedRepo =
                AllowlistMediaServiceRepository(
                    delegate = fake,
                    accessControl = testAccessControl(enabled = { false }),
                    getAllowedSubscriptions = { subscriptions },
                    getLocalFeedItems = { localFeed },
                    getLocalSearchHistory = { localHistory },
                )
            assertEquals(
                listOf("global-sci-1", "global-sci-2"),
                unrestrictedRepo.getSuggestions("sci"),
            )
            assertEquals(1, fake.suggestionCalls)
        }

    @Test
    fun `when Allowlist is on, search combines local Allowed Channel and feed matches with multi-page upstream prefetching when early pages filter to empty`() =
        runBlocking {
            val fake =
                FakeMediaServiceRepository().apply {
                    searchResult =
                        SearchResult(
                            items =
                                listOf(
                                    ContentItem(
                                        url = "blocked_p1_1",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_BLOCKED",
                                    ),
                                    ContentItem(
                                        url = "blocked_p1_2",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_BLOCKED_2",
                                    ),
                                ),
                            nextpage = "page2",
                            suggestion = "unfiltered global suggestion",
                            corrected = true,
                        )
                    searchNextPagesByToken =
                        mapOf(
                            "page2" to
                                SearchResult(
                                    items =
                                        listOf(
                                            ContentItem(
                                                url = "blocked_p2_1",
                                                type = StreamItem.TYPE_STREAM,
                                                thumbnail = "",
                                                uploaderUrl = "UC_BLOCKED",
                                            ),
                                        ),
                                    nextpage = "page3",
                                ),
                            "page3" to
                                SearchResult(
                                    items =
                                        listOf(
                                            ContentItem(
                                                url = "feed_match_1",
                                                type = StreamItem.TYPE_STREAM,
                                                thumbnail = "",
                                                title = "Space Volcanoes",
                                                uploaderUrl = "UC_ALLOWED_1",
                                            ),
                                            ContentItem(
                                                url = "upstream_allowed_p3",
                                                type = StreamItem.TYPE_STREAM,
                                                thumbnail = "",
                                                title = "Underwater Volcanoes",
                                                uploaderUrl = "UC_ALLOWED_2",
                                            ),
                                            ContentItem(
                                                url = "blocked_p3",
                                                type = StreamItem.TYPE_STREAM,
                                                thumbnail = "",
                                                uploaderUrl = "UC_BLOCKED",
                                            ),
                                        ),
                                    nextpage = "page4",
                                ),
                            "page4" to
                                SearchResult(
                                    items =
                                        listOf(
                                            ContentItem(
                                                url = "blocked_p4",
                                                type = StreamItem.TYPE_STREAM,
                                                thumbnail = "",
                                                uploaderUrl = "UC_BLOCKED",
                                            ),
                                        ),
                                    nextpage = "page5",
                                ),
                            "page5" to
                                SearchResult(
                                    items =
                                        listOf(
                                            ContentItem(
                                                url = "upstream_allowed_p5",
                                                type = StreamItem.TYPE_STREAM,
                                                thumbnail = "",
                                                title = "Mars Volcano",
                                                uploaderUrl = "UC_ALLOWED_1",
                                            ),
                                        ),
                                    nextpage = null,
                                ),
                        )
                }

            val subscriptions =
                listOf(
                    Subscription(url = "UC_ALLOWED_1", name = "Volcano Explorers", verified = true),
                    Subscription(url = "UC_ALLOWED_2", name = "Ocean Science", verified = false),
                )
            val localFeed =
                listOf(
                    StreamItem(
                        url = "feed_match_1",
                        title = "Space Volcanoes",
                        uploaderUrl = "UC_ALLOWED_1",
                        duration = 180L,
                    ),
                    StreamItem(
                        url = "feed_non_match",
                        title = "Baking Bread",
                        uploaderUrl = "UC_ALLOWED_1",
                        duration = 90L,
                    ),
                    StreamItem(
                        url = "feed_blocked",
                        title = "Blocked Volcanoes",
                        uploaderUrl = "UC_BLOCKED",
                        duration = 120L,
                    ),
                )

            val repo =
                AllowlistMediaServiceRepository(
                    delegate = fake,
                    accessControl = testAccessControl(enabled = { true }),
                    getAllowedSubscriptions = { subscriptions },
                    getLocalFeedItems = { localFeed },
                )

            val firstLoad = repo.getSearchResults("volcano", "all")
            assertEquals(2, fake.searchNextPageCalls)
            assertEquals(
                listOf("UC_ALLOWED_1", "feed_match_1", "upstream_allowed_p3"),
                firstLoad.items.map { it.url },
            )
            assertEquals("page4", firstLoad.nextpage)
            assertEquals(null, firstLoad.suggestion)
            assertFalse(firstLoad.corrected)

            val nextLoad = repo.getSearchResultsNextPage("volcano", "all", firstLoad.nextpage!!)
            assertEquals(listOf("upstream_allowed_p5"), nextLoad.items.map { it.url })
            assertEquals(null, nextLoad.nextpage)
        }

    @Test
    fun `when Allowlist is on and all upstream pages have only blocked items, multi-page prefetching stops at bounded maxSearchPrefetchPages`() =
        runBlocking {
            val fake =
                FakeMediaServiceRepository().apply {
                    searchResult =
                        SearchResult(
                            items =
                                listOf(
                                    ContentItem(
                                        url = "blocked_0",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_BLOCKED",
                                    ),
                                ),
                            nextpage = "next_token",
                        )
                    searchNextPageResult =
                        SearchResult(
                            items =
                                listOf(
                                    ContentItem(
                                        url = "blocked_n",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_BLOCKED",
                                    ),
                                ),
                            nextpage = "next_token",
                        )
                }

            val repo =
                AllowlistMediaServiceRepository(
                    delegate = fake,
                    accessControl = testAccessControl(enabled = { true }),
                    maxSearchPrefetchPages = 3,
                )

            val res = repo.getSearchResults("nothing_allowed", "videos")
            assertTrue(res.items.isEmpty())
            assertEquals(3, fake.searchNextPageCalls)
        }

    @Test
    fun `repository resolves a fresh AllowedCatalog snapshot per operation`() = runBlocking {
        val fake =
            FakeMediaServiceRepository().apply {
                playlistResult =
                    Playlist(
                        relatedStreams =
                            listOf(
                                StreamItem(
                                    url = "vid_1",
                                    type = StreamItem.TYPE_STREAM,
                                    uploaderUrl = "UC_ALLOWED_1",
                                ),
                                StreamItem(
                                    url = "vid_2",
                                    type = StreamItem.TYPE_STREAM,
                                    uploaderUrl = "UC_ALLOWED_2",
                                ),
                            ),
                    )
            }

        var dynamicAllowedIds = setOf("UC_ALLOWED_1")
        val dynamicRepo =
            AllowlistMediaServiceRepository(
                delegate = fake,
                accessControl = testAccessControl(enabled = { true }, ids = { dynamicAllowedIds }),
            )
        assertEquals(
            listOf("vid_1"),
            dynamicRepo.getPlaylist("pl").relatedStreams.map { it.url },
        )
        dynamicAllowedIds = setOf("UC_ALLOWED_2")
        assertEquals(
            listOf("vid_2"),
            dynamicRepo.getPlaylist("pl").relatedStreams.map { it.url },
        )
    }

    @Test
    fun `repository propagates CancellationException from AllowedCatalog snapshot`() = runBlocking {
        val fake =
            FakeMediaServiceRepository().apply {
                playlistResult =
                    Playlist(
                        relatedStreams =
                            listOf(
                                StreamItem(
                                    url = "vid_1",
                                    type = StreamItem.TYPE_STREAM,
                                    uploaderUrl = "UC_ALLOWED_1",
                                ),
                            ),
                    )
            }

        var fallbackSubscriptionsCalled = false
        val cancelledAccessControl =
            AccessControl(
                storage = InMemoryAccessControlStorage(allowlistEnabled = true),
                getAllowedChannelIds = { throw CancellationException("Coroutine cancelled") },
                getAllowedSubscriptions = {
                    fallbackSubscriptionsCalled = true
                    listOf(
                        Subscription(
                            url = "UC_ALLOWED_1",
                            name = "Allowed",
                            verified = true,
                        ),
                    )
                },
            )
        val repo =
            AllowlistMediaServiceRepository(
                delegate = fake,
                accessControl = cancelledAccessControl,
            )

        try {
            repo.getPlaylist("pl")
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected
        }
        assertFalse(
            "Expected getAllowedSubscriptions fallback not to run on CancellationException",
            fallbackSubscriptionsCalled,
        )
    }

    private fun localSearchRepo(): AllowlistMediaServiceRepository =
        AllowlistMediaServiceRepository(
            delegate = FakeMediaServiceRepository(),
            accessControl = testAccessControl(enabled = { true }),
            getAllowedSubscriptions = {
                listOf(
                    Subscription(url = "UC_ALLOWED_1", name = "SciShow Kids", verified = true),
                    Subscription(url = "UC_ALLOWED_2", name = "Kids Science Lab", verified = true),
                    Subscription(url = "UC_BLOCKED", name = "Science Blocked", verified = false),
                )
            },
            getLocalFeedItems = {
                listOf(
                    StreamItem(
                        url = "v1",
                        title = "Science of Volcanoes",
                        uploaderName = "SciShow Kids",
                        shortDescription = "Learn about eruptions on Mars",
                        uploaderUrl = "UC_ALLOWED_1",
                        duration = 180L,
                    ),
                    StreamItem(
                        url = "v2",
                        title = "Fun with Magnets and Science",
                        uploaderName = "Kids Science Lab",
                        uploaderUrl = "UC_ALLOWED_2",
                        duration = 90L,
                    ),
                    StreamItem(url = "v3", title = "scishow kids", uploaderUrl = "UC_ALLOWED_1"),
                    StreamItem(
                        url = "v4",
                        title = "Science Blocked Video",
                        uploaderUrl = "UC_BLOCKED",
                    ),
                )
            },
            getLocalSearchHistory = {
                listOf("science experiments", "kids science", "dinosaur facts")
            },
        )

    @Test
    fun `local search matches Allowed Channels and feed items across tokens and filters`() =
        runBlocking {
            val repo = localSearchRepo()
            assertEquals(
                listOf("v1"),
                repo.getSearchResults("  mars   volcanoes ", "all").items.map { it.url },
            )

            val channelsOnly = repo.getSearchResults("scishow", "channels")
            assertEquals(listOf("UC_ALLOWED_1"), channelsOnly.items.map { it.url })
            assertEquals(StreamItem.TYPE_CHANNEL, channelsOnly.items.single().type)

            val videosOnly = repo.getSearchResults("volcanoes", "videos")
            assertEquals(listOf("v1"), videosOnly.items.map { it.url })
            assertEquals(StreamItem.TYPE_STREAM, videosOnly.items.single().type)

            assertTrue(repo.getSearchResults("   ", "all").items.isEmpty())
        }

    @Test
    fun `local suggestions rank prefix matches first and deduplicate case-insensitively`() =
        runBlocking {
            val repo = localSearchRepo()
            assertEquals(
                listOf(
                    "SciShow Kids",
                    "Science of Volcanoes",
                    "science experiments",
                    "Kids Science Lab",
                    "Fun with Magnets and Science",
                    "kids science",
                ),
                repo.getSuggestions("  sci  "),
            )
            assertEquals(
                listOf("Fun with Magnets and Science"),
                repo.getSuggestions("magnets science"),
            )
            assertTrue(repo.getSuggestions("   ").isEmpty())
        }
}
