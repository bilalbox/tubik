package com.github.libretube.desktop.player

import com.github.libretube.api.obj.Playlist
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.PolicyChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Queue mode, repeat, countdown and Channel Opt-Out across [DesktopPlaybackCoordinator]. */
class DesktopPlaybackQueueTest : DesktopPlaybackFixture() {
    @Test
    fun `a video that is not downloaded plays after a download did`() {
        download("offline")
        coordinator.play(PlayRequest("offline", preferOffline = true))
        awaitPlays(1)
        assertTrue(PlaybackQueue.instance.isOffline)

        coordinator.play(PlayRequest("online"))
        awaitPlays(2)

        assertEquals("online", engine.currentItem?.id)
        assertFalse(PlaybackQueue.instance.isOffline)
        assertTrue("$failures", failures.isEmpty())
    }

    @Test
    fun `videos wait for play when they shouldn't start by themselves, audio doesn't`() {
        AppSettings.PlayAutomatically.write(settings, false)
        download("clip")

        coordinator.play(PlayRequest("online"))
        awaitPlays(1)
        assertFalse(engine.isPlaying)

        coordinator.play(PlayRequest("clip", audioOnly = true, preferOffline = true))
        awaitPlays(2)
        assertTrue(engine.isPlaying)

        // Asking for the picture is pressing play.
        coordinator.play(PlayRequest("online"))
        awaitPlays(3)
        coordinator.replay(positionMs = 0L)
        waitUntil { engine.isPlaying }
        assertTrue(engine.isPlaying)
    }

    @Test
    fun `audio-only mode and a channel's audio default start audio, and video can come back`() {
        settings.putString(PreferenceKeys.AUDIO_ONLY_CHANNELS, "UC_abcdefghijklmnopqrstuv")
        coordinator.play(PlayRequest("one", ownerChannelId = "UC_abcdefghijklmnopqrstuv"))
        awaitPlays(1)
        assertTrue(engine.currentItem!!.isAudioOnly)

        coordinator.play(PlayRequest("two", ownerChannelId = "UC_other"))
        awaitPlays(2)
        assertFalse(engine.currentItem!!.isAudioOnly)

        AppSettings.AudioOnlyMode.write(settings, true)
        coordinator.play(PlayRequest("three", ownerChannelId = "UC_other"))
        awaitPlays(3)
        assertTrue(engine.currentItem!!.isAudioOnly)

        coordinator.replay(positionMs = 0L, audioOnly = false)
        awaitPlays(4)
        assertFalse(engine.currentItem!!.isAudioOnly)
    }

    @Test
    fun `an offline queue advances without the network`() {
        val queued = listOf("one", "two").map { download(it).download.toStreamItem() }
        PlaybackQueue.instance.replace(queued)
        coordinator.play(PlayRequest("one", keepQueue = true, preferOffline = true))
        awaitPlays(1)

        endItem()
        awaitPlays(2)

        assertEquals("two", engine.currentItem?.id)
        assertTrue(PlaybackQueue.instance.isOffline)
    }

    @Test
    fun `Repeat One replays the video from the start and keeps its picture`() {
        PlaybackQueue.instance.repeatMode = PlaybackQueue.REPEAT_MODE_ONE
        PlaybackQueue.instance.replace(listOf(queueItem("one"), queueItem("two")))
        coordinator.play(PlayRequest("one", keepQueue = true))
        awaitPlays(1)

        endItem()
        awaitPlays(2)

        assertEquals("one" to 0L, engine.played.last())
        assertFalse(engine.currentItem!!.isAudioOnly)
    }

    @Test
    fun `Repeat All replays a queue of one video and the last item stops without it`() {
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
        endItem()
        Thread.sleep(SETTLE_MS)
        assertEquals(1, engine.played.size)

        PlaybackQueue.instance.repeatMode = PlaybackQueue.REPEAT_MODE_ALL
        endItem()
        awaitPlays(2)
        assertEquals("one" to 0L, engine.played.last())
    }

    @Test
    fun `a related video follows the last one, unless Autoplay is off`() {
        related = listOf(queueItem("two").copy(duration = DURATION_SECONDS))
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
        PlaybackQueue.instance.isAutoplayOn = false
        endItem()
        Thread.sleep(SETTLE_MS)
        assertEquals(1, engine.played.size)

        PlaybackQueue.instance.isAutoplayOn = true
        endItem()
        awaitPlays(2)
        assertEquals("two", engine.currentItem?.id)
    }

    @Test
    fun `the next video waits for the countdown, unless nobody can see it`() {
        AppSettings.AutoplayCountdown.write(settings, true)
        PlaybackQueue.instance.replace(listOf("one", "two", "three").map(::queueItem))
        coordinator.play(PlayRequest("one", keepQueue = true))
        awaitPlays(1)
        endItem()
        Thread.sleep(SETTLE_MS)
        assertEquals(1, engine.played.size)
        assertEquals("two", PlaybackQueue.instance.countdown.value)
        coordinator.endCountdown()
        awaitPlays(2)

        isVisible = false
        endItem()
        awaitPlays(3)
        assertEquals("three", engine.currentItem?.id)
    }

    @Test
    fun `playing the video again takes the countdown back`() {
        AppSettings.AutoplayCountdown.write(settings, true)
        PlaybackQueue.instance.replace(listOf("one", "two").map(::queueItem))
        coordinator.play(PlayRequest("one", keepQueue = true))
        awaitPlays(1)
        endItem()
        assertEquals("two", PlaybackQueue.instance.countdown.value)
        coordinator.resumeOrReplay()
        coordinator.endCountdown()
        Thread.sleep(SETTLE_MS)
        assertEquals(1, engine.played.size)
    }

    @Test
    fun `the rest of a playlist is queued around the video it was opened with`() {
        val previous = DomainRuntime.playlistFetcher
        DomainRuntime.playlistFetcher = { _, _ ->
            Playlist(relatedStreams = listOf("one", "two", "three").map(::queueItem))
        }
        try {
            coordinator.play(PlayRequest("two", playlistId = "PL"))
            awaitPlays(1)
            waitUntil { PlaybackQueue.instance.streams.size == 3 }
            assertEquals("three", PlaybackQueue.instance.nextId)
            assertEquals("one", PlaybackQueue.instance.previousId)
        } finally {
            DomainRuntime.playlistFetcher = previous
        }
    }

    @Test
    fun `Channel Opt-Out follows the resolved channel on next and on a bare link`() {
        accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)
        accessControl.apply(
            PolicyChange.SetChannelMusicRemoval("UC_optout", enabled = false),
            approve,
        )
        PlaybackQueue.instance.replace(listOf(queueItem("one"), queueItem("optout")))
        coordinator.play(PlayRequest("one", keepQueue = true))
        awaitPlays(1)
        assertTrue(engine.musicRemoval)

        coordinator.playNext()
        awaitPlays(2)
        assertFalse(engine.musicRemoval)

        coordinator.play(PlayRequest("one"))
        awaitPlays(3)
        assertTrue(engine.musicRemoval)

        // A pasted link names no channel.
        coordinator.play(PlayRequest("optout"))
        awaitPlays(4)
        assertFalse(engine.musicRemoval)
    }
}
