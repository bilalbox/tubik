package com.github.libretube.api

import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.Comment
import com.github.libretube.api.obj.CommentsPage
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.SearchResult
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Migrated Allowlist test suite; long test methods and descriptive names kept intact.
@Suppress("LongMethod", "MaxLineLength")
class AllowlistMediaServiceRepositoryTest {

    @Test
    fun `when Allowlist is on, search and playlists keep only Allowed Channels including Shorts, live streams, and channels`() =
        runBlocking {
            val fake =
                FakeMediaServiceRepository().apply {
                    streamItems =
                        listOf(
                            StreamItem(
                                url = "vid_allowed",
                                type = StreamItem.TYPE_STREAM,
                                uploaderUrl = "UC_ALLOWED_1",
                                duration = 120L,
                            ),
                            StreamItem(
                                url = "short_allowed",
                                type = StreamItem.TYPE_STREAM,
                                uploaderUrl = "UC_ALLOWED_2",
                                isShort = true,
                            ),
                            StreamItem(
                                url = "live_allowed",
                                type = StreamItem.TYPE_STREAM,
                                uploaderUrl = "UC_ALLOWED_1",
                                duration = 0L,
                            ),
                            StreamItem(
                                url = "vid_blocked",
                                type = StreamItem.TYPE_STREAM,
                                uploaderUrl = "UC_BLOCKED",
                                duration = 120L,
                            ),
                            StreamItem(
                                url = "short_blocked",
                                type = StreamItem.TYPE_STREAM,
                                uploaderUrl = "UC_BLOCKED",
                                isShort = true,
                            ),
                            StreamItem(
                                url = "live_blocked",
                                type = StreamItem.TYPE_STREAM,
                                uploaderUrl = "UC_BLOCKED",
                                duration = 0L,
                            ),
                        )
                    searchResult =
                        SearchResult(
                            items =
                                listOf(
                                    ContentItem(
                                        url = "s_vid_ok",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_ALLOWED_1",
                                        duration = 100L,
                                    ),
                                    ContentItem(
                                        url = "s_short_ok",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_ALLOWED_2",
                                        isShort = true,
                                    ),
                                    ContentItem(
                                        url = "s_live_ok",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_ALLOWED_1",
                                        duration = 0L,
                                    ),
                                    ContentItem(
                                        url = "UC_ALLOWED_1",
                                        type = StreamItem.TYPE_CHANNEL,
                                        thumbnail = "",
                                    ),
                                    ContentItem(
                                        url = "s_vid_no",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_BLOCKED",
                                        duration = 100L,
                                    ),
                                    ContentItem(
                                        url = "s_short_no",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_BLOCKED",
                                        isShort = true,
                                    ),
                                    ContentItem(
                                        url = "s_live_no",
                                        type = StreamItem.TYPE_STREAM,
                                        thumbnail = "",
                                        uploaderUrl = "UC_BLOCKED",
                                        duration = 0L,
                                    ),
                                    ContentItem(
                                        url = "UC_BLOCKED",
                                        type = StreamItem.TYPE_CHANNEL,
                                        thumbnail = "",
                                    ),
                                ),
                        )
                    searchNextPageResult = searchResult
                    playlistResult =
                        Playlist(
                            name = "Mixed Playlist",
                            uploaderUrl = "UC_ALLOWED_1",
                            relatedStreams = streamItems,
                        )
                    playlistNextPageResult = playlistResult
                }

            val repo =
                AllowlistMediaServiceRepository(
                    delegate = fake,
                    accessControl = testAccessControl(enabled = { true }),
                )

            assertEquals(
                listOf("s_vid_ok", "s_short_ok", "s_live_ok", "UC_ALLOWED_1"),
                repo.getSearchResults("test", "all").items.map { it.url },
            )
            assertEquals(
                listOf("s_vid_ok", "s_short_ok", "s_live_ok", "UC_ALLOWED_1"),
                repo.getSearchResultsNextPage("test", "all", "page2").items.map { it.url },
            )
            assertEquals(
                listOf("vid_allowed", "short_allowed", "live_allowed"),
                repo.getPlaylist("pl1").relatedStreams.map { it.url },
            )
            assertEquals(
                listOf("vid_allowed", "short_allowed", "live_allowed"),
                repo.getPlaylistNextPage("pl1", "page2").relatedStreams.map { it.url },
            )
        }

    @Test
    fun `when Allowlist is on, related videos and comments return empty`() = runBlocking {
        val fake =
            FakeMediaServiceRepository().apply {
                streamsByVideoId =
                    mapOf(
                        "v_ok" to
                            Streams(
                                title = "Allowed Video",
                                description = "Desc",
                                uploader = "Allowed Channel",
                                uploaderUrl = "UC_ALLOWED_1",
                                thumbnailUrl = "",
                                category = "Education",
                                uploaderVerified = false,
                                duration = 60L,
                                relatedStreams =
                                    listOf(
                                        StreamItem(url = "r1", uploaderUrl = "UC_ALLOWED_1"),
                                        StreamItem(url = "r2", uploaderUrl = "UC_BLOCKED"),
                                    ),
                            ),
                    )
                commentsPage =
                    CommentsPage(
                        comments =
                            listOf(
                                Comment(
                                    author = "User",
                                    commentId = "c1",
                                    commentText = "Hello",
                                    commentedTime = "1d",
                                    commentorUrl = "UC_ALLOWED_1",
                                    hearted = false,
                                    likeCount = 0L,
                                    pinned = false,
                                    thumbnail = "",
                                    verified = false,
                                    replyCount = 0L,
                                ),
                            ),
                        disabled = false,
                        nextpage = "np",
                        commentCount = 1L,
                    )
            }

        val repo =
            AllowlistMediaServiceRepository(
                delegate = fake,
                accessControl = testAccessControl(enabled = { true }),
            )

        val streams = repo.getStreams("v_ok")
        assertTrue(streams.relatedStreams.isEmpty())

        val comments = repo.getComments("v_ok")
        assertTrue(comments.comments.isEmpty())
        assertTrue(comments.disabled)

        val commentsNext = repo.getCommentsNextPage("v_ok", "np")
        assertTrue(commentsNext.comments.isEmpty())
        assertTrue(commentsNext.disabled)
    }

    @Test
    fun `when Allowlist is on, fetching non-allowed channel or video from non-allowed channel throws ChannelNotAllowedException`() =
        runBlocking {
            val fake =
                FakeMediaServiceRepository().apply {
                    streamsByVideoId =
                        mapOf(
                            "v_blocked" to
                                Streams(
                                    title = "Blocked Video",
                                    description = "Desc",
                                    uploader = "Blocked Channel",
                                    uploaderUrl = "UC_BLOCKED",
                                    thumbnailUrl = "",
                                    category = "Entertainment",
                                    uploaderVerified = false,
                                    duration = 60L,
                                ),
                        )
                    channelsById =
                        mapOf(
                            "UC_ALLOWED_1" to Channel(id = "UC_ALLOWED_1", name = "Allowed"),
                            "UC_BLOCKED" to Channel(id = "UC_BLOCKED", name = "Blocked"),
                        )
                    channelsByName =
                        mapOf(
                            "blocked_handle" to Channel(id = "UC_BLOCKED", name = "Blocked"),
                            "allowed_handle" to Channel(id = "UC_ALLOWED_1", name = "Allowed"),
                        )
                }

            val repo =
                AllowlistMediaServiceRepository(
                    delegate = fake,
                    accessControl = testAccessControl(enabled = { true }),
                )

            assertEquals("UC_ALLOWED_1", repo.getChannel("UC_ALLOWED_1").id)
            assertEquals("UC_ALLOWED_1", repo.getChannelByName("allowed_handle").id)

            try {
                repo.getChannel("UC_BLOCKED")
                fail("Expected ChannelNotAllowedException")
            } catch (_: ChannelNotAllowedException) {}

            try {
                repo.getChannelNextPage("UC_BLOCKED", "np")
                fail("Expected ChannelNotAllowedException")
            } catch (_: ChannelNotAllowedException) {}

            try {
                repo.getChannelByName("blocked_handle")
                fail("Expected ChannelNotAllowedException")
            } catch (_: ChannelNotAllowedException) {}

            try {
                repo.getStreams("v_blocked")
                fail("Expected ChannelNotAllowedException")
            } catch (_: ChannelNotAllowedException) {}
        }

    @Test
    fun `when Allowlist is off, everything passes through unchanged`() = runBlocking {
        val fake =
            FakeMediaServiceRepository().apply {
                playlistResult =
                    Playlist(
                        relatedStreams =
                            listOf(
                                StreamItem(url = "vid_blocked", uploaderUrl = "UC_BLOCKED"),
                            ),
                    )
                searchResult =
                    SearchResult(
                        items =
                            listOf(
                                ContentItem(
                                    url = "s_blocked",
                                    type = StreamItem.TYPE_STREAM,
                                    thumbnail = "",
                                    uploaderUrl = "UC_BLOCKED",
                                ),
                            ),
                    )
                streamsByVideoId =
                    mapOf(
                        "v_blocked" to
                            Streams(
                                title = "Blocked Video",
                                description = "Desc",
                                uploader = "Blocked Channel",
                                uploaderUrl = "UC_BLOCKED",
                                thumbnailUrl = "",
                                category = "Entertainment",
                                uploaderVerified = false,
                                duration = 60L,
                                relatedStreams =
                                    listOf(StreamItem(url = "r1", uploaderUrl = "UC_BLOCKED")),
                            ),
                    )
                channelsById =
                    mapOf(
                        "UC_BLOCKED" to Channel(id = "UC_BLOCKED", name = "Blocked"),
                    )
                commentsPage =
                    CommentsPage(
                        comments =
                            listOf(
                                Comment(
                                    author = "User",
                                    commentId = "c1",
                                    commentText = "Hello",
                                    commentedTime = "1d",
                                    commentorUrl = "UC_BLOCKED",
                                    hearted = false,
                                    likeCount = 0L,
                                    pinned = false,
                                    thumbnail = "",
                                    verified = false,
                                    replyCount = 0L,
                                ),
                            ),
                        disabled = false,
                    )
            }

        val repo =
            AllowlistMediaServiceRepository(
                delegate = fake,
                accessControl = testAccessControl(enabled = { false }),
            )

        assertEquals(listOf("vid_blocked"), repo.getPlaylist("pl").relatedStreams.map { it.url })
        assertEquals(listOf("s_blocked"), repo.getSearchResults("q", "all").items.map { it.url })
        val streams = repo.getStreams("v_blocked")
        assertEquals(1, streams.relatedStreams.size)
        assertEquals("UC_BLOCKED", repo.getChannel("UC_BLOCKED").id)
        assertEquals(1, repo.getComments("v_blocked").comments.size)
    }
}
