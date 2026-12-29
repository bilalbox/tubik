package com.github.libretube.ui.video

import android.content.Intent
import android.os.PowerManager
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.AfterVideo
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.PlayerEvent
import com.github.libretube.helpers.PlayerPipActions
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.PlaybackSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class VideoVisibilityTest : VideoPlayerFixture() {
    @Test
    fun `nothing can be touched in picture-in-picture`() {
        open()
        assertTrue(view.controls.isEnabled)
        setPictureInPicture(true)
        assertFalse(view.controls.isEnabled)
        assertTrue(view.controls.state.isInPictureInPicture)
        setPictureInPicture(false)
        assertTrue(view.controls.isEnabled)
        layer.minimize()
        settle()
        assertFalse(view.controls.isEnabled)
        setPictureInPicture(true)
        setPictureInPicture(false)
        assertFalse(view.controls.isEnabled)
    }

    /** What the service does when a video ends, if the app told it that the video is visible. */
    private fun endVideo() {
        AppSettings.AutoplayCountdown.write(PreferenceHelper.settingsStore, true)
        val queue = PlaybackQueue.instance
        queue.replace(listOf("one", "two").map { StreamItem(url = "/watch?v=$it") })
        queue.updateCurrent(StreamItem(url = "/watch?v=one"))
        assertEquals(AfterVideo.CountDown, queue.afterVideo(emptyList(), isVisible = true))
        settle()
    }

    @Test
    fun `a countdown that ends in picture-in-picture leaves nothing to touch`() {
        open()
        setPictureInPicture(true)
        endVideo()
        assertTrue(view.controls.countdown.seconds != null)
        view.controls.countdown.cancel()
        assertFalse(view.controls.isEnabled)
        setPictureInPicture(false)
        endVideo()
        view.controls.countdown.cancel()
        assertTrue(view.controls.isEnabled)
    }

    @Test
    fun `the service plays the next video once the countdown is over, but not if it is cancelled`() {
        open()
        endVideo()
        video.events.clear()
        view.controls.countdown.cancel()
        settle()
        assertEquals(null, PlaybackQueue.instance.countdown.value)
        assertFalse("next" in video.events)
        endVideo()
        view.controls.countdown.playNow()
        settle()
        assertEquals(1, video.events.count { it == "next" })
        assertEquals("two", PlaybackQueue.instance.endCountdown())
    }

    @Test
    fun `the service is told whether the video can be seen`() {
        open()
        assertEquals("visible true", video.events.last { it.startsWith("visible") })
        // as in picture-in-picture
        controller.pause()
        assertEquals("visible true", video.events.last { it.startsWith("visible") })
        controller.stop()
        assertEquals("visible false", video.events.last { it.startsWith("visible") })
        controller.start().resume()
        assertEquals("visible true", video.events.last { it.startsWith("visible") })
    }

    @Test
    fun `closing the picture-in-picture window pauses`() {
        open()
        setPictureInPicture(true)
        video.events.clear()
        controller.pause().stop()
        setPictureInPicture(false)
        assertTrue("pause" in video.events)
        assertFalse("stop" in video.events)
    }

    @Test
    fun `the actions of the picture-in-picture window are done once, and only while it is open`() {
        open()
        fun send(event: PlayerEvent) {
            context.sendBroadcast(
                Intent(PlayerPipActions.getIntentActionName(context))
                    .setPackage(context.packageName)
                    .putExtra(PlayerPipActions.CONTROL_TYPE, event),
            )
            settle()
        }
        PlaybackQueue.instance.replace(
            listOf("one", "two").map { StreamItem(url = "/watch?v=$it") },
        )
        PlaybackQueue.instance.updateCurrent(StreamItem(url = "/watch?v=one"))
        controller.recreate()
        settle()
        video.events.clear()
        send(PlayerEvent.Next)
        assertEquals(1, video.events.count { it.startsWith("play ") })
        send(PlayerEvent.Background)
        assertFalse(layer.isOpen)
        assertEquals(listOf(false), audioConnections)
        val told = video.events.size
        send(PlayerEvent.Next)
        assertEquals(told, video.events.size)
    }

    @Test
    fun `without a video the app isn't left into picture-in-picture`() {
        open()
        assertTrue(layer.pip.autoEnters)
        layer.close(stopsService = true)
        assertFalse(layer.pip.autoEnters)
    }

    @Test
    fun `there is no picture while the screen is off, and there is one again after that`() {
        open()
        val power = context.getSystemService(PowerManager::class.java)
        shadowOf(power).turnScreenOn(false)
        video.events.clear()
        controller.pause()
        assertTrue("video off true" in video.events && "visible false" in video.events)
        shadowOf(power).turnScreenOn(true)
        controller.resume()
        assertEquals("video off false", video.events.last { it.startsWith("video off") })
        video.events.clear()
        controller.pause()
        assertFalse("video off true" in video.events)
        controller.resume()
    }

    @Test
    fun `turning the Allowlist on hides related videos and comments when the player is seen again`() {
        open()
        val page = checkNotNull(layer.screen).page
        assertTrue(page.details.state.canComment)
        controller.pause()
        PreferenceHelper.putBoolean(PreferenceKeys.ALLOWLIST_ENABLED, true)
        controller.resume()
        settle()
        assertFalse(page.details.state.canComment)
    }

    @Test
    fun `an Overload Mute is told by the video and by the mini player`() {
        PreferenceHelper.putBoolean(PreferenceKeys.MUSIC_REMOVAL_ENABLED, true)
        val playback = PlaybackSession.instance
        val token = playback.nextSessionToken()
        playback.bindTrack(token, "one")
        try {
            open()
            playback.setOverloadMuted(token, true)
            settle()
            assertTrue(view.controls.state.isMuted)
            layer.minimize()
            settle()
            compose
                .onNode(
                    androidx.compose.ui.test.hasContentDescription(
                        "Audio muted: device is too slow for Music Removal",
                    ),
                )
                .assertExists()
        } finally {
            playback.clearTrack(token)
        }
    }
}
