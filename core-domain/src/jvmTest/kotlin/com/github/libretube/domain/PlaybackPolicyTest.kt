package com.github.libretube.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPolicyTest {
    @Test
    fun `clampPlaybackSpeed enforces 1_5x cap when music removal is enabled`() {
        assertEquals(1.0f, PlaybackPolicy.clampPlaybackSpeed(1.0f, musicRemovalEnabled = true))
        assertEquals(1.5f, PlaybackPolicy.clampPlaybackSpeed(1.5f, musicRemovalEnabled = true))
        assertEquals(1.5f, PlaybackPolicy.clampPlaybackSpeed(2.0f, musicRemovalEnabled = true))
        assertEquals(2.0f, PlaybackPolicy.clampPlaybackSpeed(2.0f, musicRemovalEnabled = false))
    }

    @Test
    fun `isMusicRemovalEnabledForChannel respects global toggle and opted out channels`() {
        val optedOut = setOf("UC_MUSIC_CH")
        assertFalse(
            PlaybackPolicy.isMusicRemovalEnabledForChannel(
                globalEnabled = false,
                channelIdOrUrl = "UC_OTHER",
                optedOutChannelIds = optedOut,
            ),
        )
        assertFalse(
            PlaybackPolicy.isMusicRemovalEnabledForChannel(
                globalEnabled = true,
                channelIdOrUrl = "https://www.youtube.com/channel/UC_MUSIC_CH",
                optedOutChannelIds = optedOut,
            ),
        )
        assertTrue(
            PlaybackPolicy.isMusicRemovalEnabledForChannel(
                globalEnabled = true,
                channelIdOrUrl = "UC_OTHER",
                optedOutChannelIds = optedOut,
            ),
        )
        assertTrue(
            PlaybackPolicy.isMusicRemovalEnabledForChannel(
                globalEnabled = true,
                channelIdOrUrl = null,
                optedOutChannelIds = optedOut,
            ),
        )
    }

    @Test
    fun `shouldStartAudioOnly applies requested, forceVideo, global, and channel defaults`() {
        assertTrue(
            PlaybackPolicy.shouldStartAudioOnly(
                audioOnlyRequested = true,
                forceVideo = true,
                globalAudioOnly = false,
                ownerAudioOnlyDefault = false,
            ),
        )
        assertFalse(
            PlaybackPolicy.shouldStartAudioOnly(
                audioOnlyRequested = false,
                forceVideo = true,
                globalAudioOnly = true,
                ownerAudioOnlyDefault = true,
            ),
        )
        assertTrue(
            PlaybackPolicy.shouldStartAudioOnly(
                audioOnlyRequested = false,
                forceVideo = false,
                globalAudioOnly = false,
                ownerAudioOnlyDefault = true,
            ),
        )
    }
}
