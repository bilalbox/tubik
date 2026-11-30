package com.github.libretube.shared.ui.browse

import androidx.compose.ui.unit.dp
import com.github.libretube.enums.PlaylistType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaOptionsTest {
    private val idle =
        VideoOptionsState(
            isLive = false,
            isCurrent = false,
            hasOnlineQueue = false,
            tracksWatching = true,
            hasPosition = false,
            isWatched = false,
        )

    @Test
    fun `a public playlist offers Follow only when it is allowed`() {
        fun options(followed: Boolean?) = playlistOptions(PlaylistType.PUBLIC, followed, false)
        assertTrue(PlaylistOption.FOLLOW in options(false))
        assertTrue(PlaylistOption.UNFOLLOW in options(true))
        assertTrue(
            options(null).none { it == PlaylistOption.FOLLOW || it == PlaylistOption.UNFOLLOW },
        )
        assertTrue(
            options(true).none { it == PlaylistOption.DELETE || it == PlaylistOption.EXPORT },
        )
    }

    @Test
    fun `the user's own playlist can be changed but not followed`() {
        assertEquals(
            listOf(
                PlaylistOption.PLAY_ON_BACKGROUND,
                PlaylistOption.DOWNLOAD,
                PlaylistOption.ADD_TO_QUEUE,
                PlaylistOption.EXPORT,
                PlaylistOption.RENAME,
                PlaylistOption.CHANGE_DESCRIPTION,
                PlaylistOption.DELETE,
            ),
            playlistOptions(PlaylistType.PRIVATE, isFollowed = true, hasQueue = true),
        )
    }

    @Test
    fun `an unwatched video can be marked as watched, a started one as both`() {
        assertEquals(
            listOf(
                VideoOption.PLAY_ON_BACKGROUND,
                VideoOption.MARK_WATCHED,
                VideoOption.ADD_TO_PLAYLIST,
                VideoOption.DOWNLOAD,
                VideoOption.SHARE,
            ),
            videoOptions(idle),
        )
        val started = videoOptions(idle.copy(hasPosition = true))
        assertTrue(VideoOption.MARK_UNWATCHED in started && VideoOption.MARK_WATCHED in started)
        val watched = videoOptions(idle.copy(hasPosition = true, isWatched = true))
        assertTrue(VideoOption.MARK_UNWATCHED in watched && VideoOption.MARK_WATCHED !in watched)
        val untracked = videoOptions(idle.copy(tracksWatching = false, hasPosition = true))
        assertFalse(VideoOption.MARK_UNWATCHED in untracked)
        assertFalse(VideoOption.MARK_WATCHED in untracked)
    }

    @Test
    fun `live and playing videos lose the options that make no sense`() {
        assertFalse(VideoOption.DOWNLOAD in videoOptions(idle.copy(isLive = true)))
        assertEquals(
            listOf(VideoOption.ADD_TO_PLAYLIST, VideoOption.DOWNLOAD, VideoOption.SHARE),
            videoOptions(idle.copy(isCurrent = true, hasOnlineQueue = true, hasPosition = true)),
        )
        val queued = videoOptions(idle.copy(hasOnlineQueue = true))
        assertTrue(VideoOption.PLAY_NEXT in queued && VideoOption.ADD_TO_QUEUE in queued)
    }

    @Test
    fun `durations and watched parts are formatted`() {
        assertEquals("0:05", formatDuration(5))
        assertEquals("48:12", formatDuration(2892))
        assertEquals("1:02:03", formatDuration(3723))
        assertNull(watchedPart(null, 100))
        assertNull(watchedPart(999, 100))
        assertNull(watchedPart(50_000, null))
        assertNull(watchedPart(50_000, 0))
        assertEquals(0.5f, watchedPart(50_000, 100))
        assertEquals(1f, watchedPart(Long.MAX_VALUE, 100))
    }

    @Test
    fun `columns never get too narrow for a row`() {
        assertEquals(1, RowColumns(2).count(411.dp, 1f))
        assertEquals(2, RowColumns(2).count(1000.dp, 1f))
        assertEquals(3, RowColumns(9).count(1000.dp, 1f))
        assertEquals(1, RowColumns(3).count(1000.dp, 2f))
        assertEquals(1, RowColumns(0).count(1000.dp, 1f))
        assertEquals(1, RowColumns(2).count(100.dp, 1f))
    }
}
