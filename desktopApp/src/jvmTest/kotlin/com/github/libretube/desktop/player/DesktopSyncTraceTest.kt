package com.github.libretube.desktop.player

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopSyncTraceTest {
    @Test
    fun `the sync trace is off unless tubik_syncTrace is true`() {
        val key = "tubik.syncTrace"
        val previous = System.getProperty(key)
        try {
            System.clearProperty(key)
            assertNull(desktopSyncTraceOrNull())
            System.setProperty(key, "yes")
            assertNull(desktopSyncTraceOrNull())
            System.setProperty(key, "true")
            assertNotNull(desktopSyncTraceOrNull())
        } finally {
            if (previous == null) System.clearProperty(key) else System.setProperty(key, previous)
        }
    }
}
