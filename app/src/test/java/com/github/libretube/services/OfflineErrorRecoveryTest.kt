package com.github.libretube.services

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineErrorRecoveryTest {
    @Test
    fun `a failed video is retried once until it plays again`() {
        val recovery = OfflineErrorRecovery()
        assertTrue(recovery.shouldRetry("a", fileExists = true))
        assertFalse(recovery.shouldRetry("a", fileExists = true))

        recovery.onPlaying()
        assertTrue(recovery.shouldRetry("a", fileExists = true))
    }

    @Test
    fun `another video gets its own retry`() {
        val recovery = OfflineErrorRecovery()
        assertTrue(recovery.shouldRetry("a", fileExists = true))
        assertTrue(recovery.shouldRetry("b", fileExists = true))
    }

    @Test
    fun `a missing file is never retried`() {
        assertFalse(OfflineErrorRecovery().shouldRetry("a", fileExists = false))
    }
}
