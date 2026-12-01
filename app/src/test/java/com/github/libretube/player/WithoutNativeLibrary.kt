package com.github.libretube.player

import org.junit.Assert.assertEquals
import org.junit.rules.ExternalResource

/**
 * For every Robolectric test that uses [PlaybackSession], as a ClassRule.
 *
 * A native library can only be loaded by one class loader of a process. If this was that of
 * Robolectric, the tests of Music Removal in the same process couldn't load it. PlaybackSession
 * limits the speed with PlaybackPolicy then.
 */
class WithoutNativeLibrary : ExternalResource() {
    private var nativeDir: String? = null

    override fun before() {
        nativeDir = System.clearProperty(NATIVE_DIR)
        assertEquals(1.5f, NativeMusicRemovalEngine.clampPlaybackSpeed(2f, true))
    }

    override fun after() {
        nativeDir?.let { System.setProperty(NATIVE_DIR, it) }
    }

    private companion object {
        const val NATIVE_DIR = "tubik.dsp.nativeDir"
    }
}
