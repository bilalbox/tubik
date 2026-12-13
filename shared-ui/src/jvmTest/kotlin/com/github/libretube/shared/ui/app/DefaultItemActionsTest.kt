package com.github.libretube.shared.ui.app

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.browse.ChannelOption
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.shared.ui.browse.VideoOption
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultItemActionsTest {
    private val sampleVideo =
        StreamItem(
            url = "/watch?v=abc123",
            title = "Sample Video",
            thumbnail = "https://img.test/thumb.jpg",
            uploaderName = "Channel A",
            uploaderUrl = "/channel/UC123",
            duration = 600,
        )

    @Test
    fun `video options omit watch actions and skip position lookup when tracksWatching is false`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var positionQueried = false
            val actions =
                DefaultVideoActions(
                    item = sampleVideo,
                    callbacks = noopVideoCallbacks(),
                    watchPolicy = VideoWatchPolicy(tracksWatching = { false }),
                    io = dispatcher,
                    queue =
                        QueuePort(
                            isNotEmpty = { false },
                            isOnline = { false },
                            currentVideoId = { null },
                        ),
                    watchHistory =
                        WatchHistoryPort(
                            getWatchPosition = {
                                positionQueried = true
                                10_000L
                            },
                        ),
                )

            val options = actions.options()

            assertFalse(positionQueried)
            assertFalse(VideoOption.MARK_WATCHED in options)
            assertFalse(VideoOption.MARK_UNWATCHED in options)
        }

    @Test
    fun `video options respect online queue and watched state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val actions =
            DefaultVideoActions(
                item = sampleVideo,
                callbacks = noopVideoCallbacks(),
                watchPolicy = VideoWatchPolicy(tracksWatching = { true }),
                io = dispatcher,
                queue =
                    QueuePort(
                        isNotEmpty = { true },
                        isOnline = { true },
                        currentVideoId = { "other" },
                    ),
                watchHistory = WatchHistoryPort(getWatchPosition = { 590_000L }),
            )

        val options = actions.options()

        assertTrue(VideoOption.PLAY_NEXT in options)
        assertTrue(VideoOption.ADD_TO_QUEUE in options)
        assertTrue(VideoOption.MARK_UNWATCHED in options)
        assertFalse(VideoOption.MARK_WATCHED in options)
    }

    @Test
    fun `video mark watched respects watchHistoryEnabled and fires onWatchedChanged`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val addedHistory = mutableListOf<WatchHistoryEntry>()
        val updatedMeta = mutableListOf<WatchHistoryEntryMetadata>()
        var watchedChangedCount = 0

        val actionsNoHistory =
            DefaultVideoActions(
                item = sampleVideo,
                callbacks = noopVideoCallbacks(onWatchedChanged = { watchedChangedCount++ }),
                watchPolicy =
                    VideoWatchPolicy(tracksWatching = { true }, watchHistoryEnabled = { false }),
                io = dispatcher,
                watchHistory =
                    WatchHistoryPort(
                        addToWatchHistory = { addedHistory += it },
                        updateWatchHistoryEntry = { updatedMeta += it },
                    ),
            )

        assertEquals(true, actionsNoHistory.run(VideoOption.MARK_WATCHED))
        assertTrue(addedHistory.isEmpty())
        assertEquals(1, updatedMeta.size)
        assertTrue(updatedMeta.single().finished)
        assertEquals(1, watchedChangedCount)
    }

    @Test
    fun `video mark unwatched reports errors and returns false`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val errors = mutableListOf<Throwable>()
        var watchedChangedCount = 0
        val actions =
            DefaultVideoActions(
                item = sampleVideo,
                callbacks =
                    noopVideoCallbacks(
                        onError = { errors += it },
                        onWatchedChanged = { watchedChangedCount++ },
                    ),
                watchPolicy = VideoWatchPolicy(tracksWatching = { true }),
                io = dispatcher,
                watchHistory =
                    WatchHistoryPort(
                        removeFromWatchHistory = { throw IllegalStateException("db failed") },
                    ),
            )

        assertEquals(false, actions.run(VideoOption.MARK_UNWATCHED))
        assertEquals(1, errors.size)
        assertEquals("db failed", errors.single().message)
        assertEquals(1, watchedChangedCount)
    }

    @Test
    fun `video watch policy fromSettings disables tracking only when both prefs are off`() {
        val settings = InMemorySettingsStore()
        val policy = VideoWatchPolicy.fromSettings(settings)
        assertTrue(policy.tracksWatching())
        assertTrue(policy.watchHistoryEnabled())

        settings.putBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, false)
        assertTrue(policy.tracksWatching())
        assertFalse(policy.watchHistoryEnabled())

        settings.putString(PreferenceKeys.WATCH_POSITIONS, "never")
        assertFalse(policy.tracksWatching())
        assertFalse(policy.watchHistoryEnabled())
    }

    @Test
    fun `channel actions toggle settings and play latest`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var seriesOnly = false
        var audioOnly = false
        val played = mutableListOf<Triple<String, String, Boolean>>()
        val scopeNotices = mutableListOf<Boolean>()
        val audioNotices = mutableListOf<Boolean>()

        val actions =
            DefaultChannelActions(
                channel = ChannelRef("UC123", "Channel A", null),
                isSubscribed = true,
                io = dispatcher,
                fetchLatestVideoId = { "vid999" },
                settings =
                    ChannelSettingsPort(
                        isSeriesOnly = { seriesOnly },
                        setSeriesOnly = { _, v -> seriesOnly = v },
                        isAudioOnly = { audioOnly },
                        setAudioOnly = { _, v -> audioOnly = v },
                    ),
                callbacks =
                    ChannelActionCallbacks(
                        onShare = {},
                        onPlayLatest = { vid, ch, audio -> played += Triple(vid, ch, audio) },
                        onAddToGroup = {},
                        onFeedScopeChanged = { scopeNotices += it },
                        onAudioOnlyChanged = { audioNotices += it },
                    ),
            )

        actions.run(ChannelOption.FEED_SCOPE)
        actions.run(ChannelOption.AUDIO_ONLY_DEFAULT)
        actions.run(ChannelOption.PLAY_LATEST)
        actions.run(ChannelOption.PLAY_ON_BACKGROUND)

        assertTrue(actions.state().isSeriesOnly)
        assertTrue(actions.state().isAudioOnly)
        assertEquals(listOf(true), scopeNotices)
        assertEquals(listOf(true), audioNotices)
        assertEquals(
            listOf(Triple("vid999", "UC123", false), Triple("vid999", "UC123", true)),
            played,
        )
    }

    @Test
    fun `channel actions report no uploads when latest video is absent`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var noUploads = 0
        val emptyChannelActions =
            DefaultChannelActions(
                channel = ChannelRef("UC_EMPTY", "Empty", null),
                isSubscribed = false,
                io = dispatcher,
                fetchLatestVideoId = { null },
                callbacks =
                    ChannelActionCallbacks(
                        onShare = {},
                        onPlayLatest = { _, _, _ -> error("should not play") },
                        onAddToGroup = {},
                        onFeedScopeChanged = {},
                        onAudioOnlyChanged = {},
                        onNoUploads = { noUploads++ },
                    ),
            )

        emptyChannelActions.run(ChannelOption.PLAY_LATEST)
        assertEquals(1, noUploads)
    }

    @Test
    fun `playlist actions follow unfollow and dispatch dialogs`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val followed = mutableListOf<Series>()
        val unfollowed = mutableListOf<String>()
        val dialogs = mutableListOf<PlaylistDialog>()
        val ref = PlaylistRef("PL123", "My Playlist", PlaylistType.PUBLIC, null, "Desc")

        val actions =
            DefaultPlaylistActions(
                playlist = ref,
                io = dispatcher,
                hasQueue = { true },
                series =
                    SeriesFollowPort(
                        isFollowed = { true },
                        follow = { followed += it },
                        unfollow = { unfollowed += it },
                    ),
                fetchRemotePlaylist = {
                    Playlist(
                        name = "My Playlist",
                        uploader = "Uploader",
                        uploaderUrl = "/channel/UC1",
                    )
                },
                callbacks =
                    PlaylistActionCallbacks(
                        onPlayBackground = {},
                        onAddToQueue = {},
                        onClone = {},
                        onShare = {},
                        onDownload = {},
                        onPlaylistDialog = { dialogs += it },
                    ),
            )

        assertEquals(true, actions.isFollowed())
        assertTrue(PlaylistOption.UNFOLLOW in actions.options(isFollowed = true))
        assertTrue(PlaylistOption.ADD_TO_QUEUE in actions.options(isFollowed = true))

        actions.run(PlaylistOption.FOLLOW)
        actions.run(PlaylistOption.UNFOLLOW)
        actions.run(PlaylistOption.RENAME)
        actions.run(PlaylistOption.DELETE)

        assertEquals(listOf("PL123"), followed.map { it.playlistId })
        assertEquals(listOf("PL123"), unfollowed)
        assertEquals(
            listOf(PlaylistDialog.Rename("PL123", "My Playlist"), PlaylistDialog.Delete("PL123")),
            dialogs,
        )
    }

    @Test
    fun `playlist isFollowed returns null on repository error`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val actions =
            DefaultPlaylistActions(
                playlist = PlaylistRef("PL_ERR", "Err", PlaylistType.PUBLIC, null),
                io = dispatcher,
                series = SeriesFollowPort(isFollowed = { throw IllegalStateException("boom") }),
                callbacks =
                    PlaylistActionCallbacks(
                        onPlayBackground = {},
                        onAddToQueue = {},
                        onClone = {},
                        onShare = {},
                        onDownload = {},
                        onPlaylistDialog = {},
                    ),
            )

        assertNull(actions.isFollowed())
    }

    private fun noopVideoCallbacks(
        onError: (Throwable) -> Unit = {},
        onWatchedChanged: () -> Unit = {},
    ) =
        VideoActionCallbacks(
            onPlayBackground = { _, _ -> },
            onAddToPlaylist = {},
            onDownload = {},
            onShare = { _, _, _ -> },
            onError = onError,
            onWatchedChanged = onWatchedChanged,
        )
}
