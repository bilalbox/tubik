package com.github.libretube.ui.models

import androidx.lifecycle.SavedStateHandle
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AddToPlaylistViewModelTest {
    private val storage = InMemoryAccessControlStorage()
    private var allowedChannels: suspend () -> Set<String> = { setOf("UC_A") }
    private val added = mutableListOf<String?>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        PlayingQueue.setStreams(
            listOf(
                StreamItem(url = "a", uploaderUrl = "/channel/UC_A"),
                StreamItem(url = "b", uploaderUrl = "/channel/UC_B"),
            ),
        )
    }

    @After
    fun tearDown() {
        PlayingQueue.setStreams(emptyList())
        Dispatchers.resetMain()
    }

    private fun addQueue(allowlist: Boolean): List<String?> {
        storage.allowlistEnabled = allowlist
        val model =
            AddToPlaylistViewModel(
                SavedStateHandle(),
                AccessControl(storage, { allowedChannels() }),
                { _, streams -> added += streams.map { it.url } },
                { listOf(Playlists(id = "1", name = "P")) },
            )
        model.fetchPlaylists()
        model.onAddToPlaylist(0)
        return added
    }

    @Test
    fun `the whole queue is added while the Allowlist is off`() =
        assertEquals(listOf<String?>("a", "b"), addQueue(allowlist = false))

    @Test
    fun `videos of the queue that the Allowlist hides are not added`() =
        assertEquals(listOf<String?>("a"), addQueue(allowlist = true))

    @Test
    fun `nothing is added while the Allowed Channels are unknown`() {
        allowedChannels = { error("database") }
        assertEquals(emptyList<String?>(), addQueue(allowlist = true))
    }
}
