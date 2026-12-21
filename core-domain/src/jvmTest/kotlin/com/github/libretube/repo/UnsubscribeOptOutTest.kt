package com.github.libretube.repo

import com.github.libretube.db.createInMemoryJvmAppDatabase
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnsubscribeOptOutTest {
    private val storage =
        InMemoryAccessControlStorage(
            musicRemovalEnabled = true,
            musicRemovalDisabledChannels = setOf("UC_A", "UC_B"),
        )
    private val accessControl = AccessControl(storage)

    @Test
    fun `unsubscribing drops only that channel's opt-out and re-adding does not revive it`() {
        val database = createInMemoryJvmAppDatabase()
        try {
            val repository = LocalUserDataRepository(accessControl, databaseProvider = { database })
            runBlocking {
                repository.subscribe("UC_A", "A", null, false)
                repository.unsubscribe("UC_A")
                assertFalse(repository.isSubscribed("UC_A"))
                repository.subscribe("UC_A", "A", null, false)
            }
            assertTrue(accessControl.isMusicRemovalEnabledForChannel("UC_A"))
            assertEquals(setOf("UC_B"), storage.musicRemovalDisabledChannels)
        } finally {
            database.close()
        }
    }

    @Test
    fun `a failed unsubscribe still leaves Music Removal on`() {
        val repository =
            LocalUserDataRepository(accessControl, databaseProvider = { error("no database") })

        val _ = runCatching { runBlocking { repository.unsubscribe("UC_A") } }

        assertTrue(accessControl.isMusicRemovalEnabledForChannel("UC_A"))
    }

    @Test
    fun `clearing an opt-out notifies live playback only when something changed`() {
        accessControl.clearChannelOptOut("UC_NONE")
        assertEquals(0L, accessControl.musicRemovalRevision.value)

        accessControl.clearChannelOptOut("https://www.youtube.com/channel/UC_A")
        assertEquals(1L, accessControl.musicRemovalRevision.value)
    }

    @Test
    fun `handles resolve to the extracted channel ID`() {
        assertEquals("UC_A", resolvedChannelId("https://www.youtube.com/@a", "UC_A"))
        assertEquals("UC_A", resolvedChannelId("c/a", "/channel/UC_A"))
        assertEquals("UC_B", resolvedChannelId("UC_B", "UC_A"))
        assertEquals("@a", resolvedChannelId("@a", null))
        assertEquals("@a", resolvedChannelId("@a", "@other"))
    }
}
