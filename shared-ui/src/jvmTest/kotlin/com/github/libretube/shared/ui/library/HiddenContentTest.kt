package com.github.libretube.shared.ui.library

import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.Series
import com.github.libretube.repo.change
import com.github.libretube.repo.isFollowed
import com.github.libretube.repo.unfollow
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.video
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the repositories keep from every screen and options sheet while the Allowlist is on. */
class HiddenContentTest {
    private val fixture = BrowseFixture()

    @After fun tearDown() = fixture.close()

    @Test
    fun `a hidden Series can't be acted on`() = runBlocking {
        fixture.addSeries("PL", BlockedChannel, "a")
        fixture.storage.allowlistEnabled = true
        val before = fixture.series.store.get("PL")
        assertNull(fixture.series.isFollowed("PL"))
        fixture.series.unfollow("PL")
        fixture.series.markOpened("PL")
        fixture.series.change("PL") { it.copy(playlistName = "changed") }
        fixture.series.follow(Series("PL", "replaced", uploaderUrl = AllowedChannel))
        assertEquals(before, fixture.series.store.get("PL"))
        fixture.storage.allowlistEnabled = false
        assertEquals(true, fixture.series.isFollowed("PL"))
        fixture.series.unfollow("PL")
        assertNull(fixture.series.store.get("PL"))
    }

    @Test
    fun `a visible Series can be acted on while the Allowlist is on`() = runBlocking {
        fixture.addSeries("PL", AllowedChannel, "a")
        fixture.storage.allowlistEnabled = true
        assertEquals(true, fixture.series.isFollowed("PL"))
        fixture.series.change("PL") { it.copy(playlistName = "changed") }
        assertEquals("changed", fixture.series.store.get("PL")?.playlistName)
        fixture.series.unfollow("PL")
        assertNull(fixture.series.store.get("PL"))
    }

    private fun covers(): List<String?> = runBlocking {
        val playlists = fixture.userData.getPlaylists()
        listOf(
            playlists.single().thumbnail,
            fixture.userData.getPlaylist(playlists.single().id!!).thumbnailUrl,
        )
    }

    @Test
    fun `covers of hidden videos are not shown`() = runBlocking {
        val dao = fixture.database.localPlaylistsDao()
        val id = dao.createPlaylist(LocalPlaylist(name = "Mine")).toString()
        fixture.userData.addToPlaylist(id, video("bad", BlockedChannel), video("a"))
        assertEquals(List(2) { "thumbnail bad" }, covers())
        fixture.storage.allowlistEnabled = true
        assertEquals(List(2) { "thumbnail a" }, covers())
        fixture.allowedChannels.clear()
        assertEquals(List(2) { "" }, covers())
        fixture.storage.allowlistEnabled = false
        assertEquals(List(2) { "thumbnail bad" }, covers())
    }
}
