package com.github.libretube.shared.ui.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayRequestTest {
    @Test
    fun `preferOffline defaults false and can be set for downloads`() {
        val online = PlayRequest("abc")
        assertFalse(online.preferOffline)
        assertEquals("abc", online.videoId)

        val offline = PlayRequest("abc", preferOffline = true, keepQueue = true)
        assertTrue(offline.preferOffline)
        assertTrue(offline.keepQueue)
    }
}
