package com.github.libretube.ui.video

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.activity.BackEventCompat
import androidx.core.view.WindowCompat
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.enums.FileType
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.activities.NoInternetActivity
import java.nio.file.Files
import kotlin.io.path.writeBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
class VideoPlayerLayerTest : VideoPlayerFixture() {
    @Test
    fun `a playlist started while a video is open is queued as a whole`() {
        open()
        VideoConnecting.findDownload = { null }
        val queue = PlaybackQueue.instance
        queue.updateCurrent(StreamItem(url = "/watch?v=one", title = "One"))
        queue.replace(listOf("a", "b", "c").map { StreamItem(url = "/watch?v=$it", title = it) })
        NavigationHelper.navigateVideo(activity, PlayerData("b", keepQueue = true))
        settleUntil { "play b" in video.events }
        assertEquals("play b", video.events.last { it.startsWith("play") })
        assertEquals(3, queue.streams.size)
    }

    @Test
    fun `the surface stays the same in every size`() {
        open()
        val shown = view
        var detachments = 0
        shown.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) {
                    detachments++
                }
            },
        )
        video.surfaces.clear()
        layer.minimize()
        settle()
        assertTrue(isMini)
        layer.maximize()
        settle()
        assertFalse(isMini)
        layer.enterFullscreen()
        settle()
        layer.leaveFullscreen()
        settle()
        setPictureInPicture(true)
        setPictureInPicture(false)
        rotate(Configuration.ORIENTATION_LANDSCAPE)
        rotate(Configuration.ORIENTATION_PORTRAIT)
        assertSame(shown, view)
        assertTrue(shown.isAttachedToWindow)
        assertEquals(0, detachments)
        assertEquals(emptyList<String>(), video.surfaces)
    }

    @Test
    fun `nothing of that is told to the service`() {
        open()
        video.events.clear()
        layer.enterFullscreen()
        settle()
        rotate(Configuration.ORIENTATION_LANDSCAPE)
        layer.leaveFullscreen()
        rotate(Configuration.ORIENTATION_PORTRAIT)
        setPictureInPicture(true)
        setPictureInPicture(false)
        val unwanted = listOf("stop", "release", "pause", "play one")
        assertEquals(emptyList<String>(), video.events.filter { it in unwanted })
        assertEquals(1, connections.size)
    }

    @Test
    fun `the video has the size that is asked for`() {
        open()
        val root = activity.findViewById<View>(com.github.libretube.R.id.browse)
        assertEquals(root.width, view.width)
        assertTrue(view.height < root.height)
        layer.enterFullscreen()
        settle()
        assertEquals(root.height, view.height)
        layer.leaveFullscreen()
        settle()
        assertTrue(view.height < root.height)
        layer.minimize()
        settle()
        assertTrue(view.width < root.width / 2)
        setPictureInPicture(true)
        assertEquals(root.height, view.height)
        setPictureInPicture(false)
        assertTrue(view.width < root.width / 2)
    }

    @Test
    fun `recreating the activity neither stops nor reconnects it`() {
        open()
        val old = view
        video.events.clear()
        controller.recreate()
        settle()
        assertTrue(layer.isOpen)
        assertNotSame(old, view)
        assertEquals(1, connections.size)
        assertEquals(emptyList<String>(), video.events.filter { it in listOf("stop", "release") })
        assertEquals("Title", view.controls.state.title)
        assertFalse(position.isMini)
    }

    @Test
    fun `it is attached again after the app was killed, without playing from the start`() {
        open()
        layer.session.changeVideo("two")
        val saved = Bundle()
        controller.pause().stop().saveInstanceState(saved)
        val killed = controller
        controller = Robolectric.buildActivity(MainActivity::class.java).create(saved)
        assertTrue(layer.isOpen)
        assertEquals("two", video.request.data.videoId)
        assertFalse(video.request.starts)
        assertEquals(2, connections.size)
        killed.destroy()
    }

    @Test
    fun `the state of 4c is dropped`() {
        val saved = Bundle()
        controller.pause().stop().saveInstanceState(saved)
        saved.remove("video")
        activity.browse.open(Destination.Library)
        controller = Robolectric.buildActivity(MainActivity::class.java).create(saved)
        assertFalse(layer.isOpen)
    }

    @Test
    fun `closing and leaving the app for good stop the service, and nothing else does`() {
        open()
        controller.pause().stop()
        assertFalse("stop" in video.events)
        controller.start().resume()
        layer.close(stopsService = true)
        assertEquals(listOf("stop", "release"), video.events.takeLast(2))
        assertTrue(video.listeners.isEmpty())
        open()
        activity.finish()
        controller.pause().stop().destroy()
        assertEquals(listOf("stop", "release"), video.events.takeLast(2))
    }

    @Test
    fun `a connection that comes too late is given back, and stopped if the user closed it`() {
        connectsAtOnce = false
        open()
        layer.close(stopsService = true)
        pending.removeFirst()()
        assertEquals(listOf("stop", "release"), video.events)
        assertNull(layer.session.connection)
    }

    @Test
    fun `the mini player leaves Back to the screens, and leaving the app to Android`() {
        open()
        assertTrue(back.hasEnabledCallbacks())
        pressBack()
        assertTrue(isMini)
        assertFalse(back.hasEnabledCallbacks() || activity.isFinishing)
    }

    @Test
    fun `Back closes one thing after the other`() {
        activity.browse.open(Destination.Library)
        activity.browse.openSearch()
        open()
        layer.enterFullscreen()
        settle()
        activity.browse.search.isFocused = true
        pressBack()
        assertFalse(layer.isFullscreen || position.isMini)
        pressBack()
        assertTrue(position.isMini && activity.browse.search.isFocused)
        pressBack()
        assertFalse(activity.browse.search.isFocused)
        pressBack()
        assertEquals(Destination.Library, activity.browse.navigator.current.destination)
        pressBack()
        assertFalse(back.hasEnabledCallbacks() || activity.isFinishing)
        assertTrue(layer.isOpen)
    }

    @Test
    fun `the predictive Back gesture moves the player and can be cancelled`() {
        open()
        val event = BackEventCompat(0f, 0f, 0.4f, BackEventCompat.EDGE_LEFT)
        back.dispatchOnBackStarted(event)
        back.dispatchOnBackProgressed(event)
        assertEquals(0.4f, position.progress)
        back.dispatchOnBackCancelled()
        settle()
        assertEquals(0f, position.progress)
        layer.enterFullscreen()
        settle()
        back.dispatchOnBackStarted(event)
        back.dispatchOnBackProgressed(event)
        assertEquals(0f, position.progress)
        back.dispatchOnBackCancelled()
    }

    @Test
    fun `the window is the same after full screen as before`() {
        open()
        val window = activity.window
        fun state() =
            listOf(
                window.attributes.flags,
                window.attributes.layoutInDisplayCutoutMode,
                WindowCompat.getInsetsController(window, window.decorView)
                    .isAppearanceLightStatusBars,
                activity.requestedOrientation,
            )
        val before = state()
        layer.enterFullscreen()
        settle()
        assertTrue(layer.isFullscreen && before != state())
        layer.leaveFullscreen()
        settle()
        assertEquals(before, state())
        layer.enterFullscreen()
        layer.close(stopsService = true)
        settle()
        assertEquals(before, state())
    }

    @Test
    fun `a landscape device leads to full screen if the user wants that`() {
        PreferenceHelper.putBoolean(PreferenceKeys.AUTO_FULLSCREEN, true)
        open()
        rotate(Configuration.ORIENTATION_LANDSCAPE)
        assertTrue(layer.isFullscreen)
        rotate(Configuration.ORIENTATION_PORTRAIT)
        assertFalse(layer.isFullscreen)
        layer.minimize()
        settle()
        rotate(Configuration.ORIENTATION_LANDSCAPE)
        assertFalse(layer.isFullscreen)
        rotate(Configuration.ORIENTATION_PORTRAIT)
    }

    @Test
    fun `there is only one player after switching`() {
        open()
        val first = video
        layer.switchToAudio()
        settle()
        assertFalse(layer.isOpen)
        assertTrue(activity.audioPlayer.isOpen)
        assertTrue("audio" in first.events && "stop" !in first.events)
        assertEquals("release", first.events.last())
        NavigationHelper.openVideoPlayer(activity, PlayerData("one"), alreadyStarted = true)
        settle()
        assertTrue(layer.isOpen)
        assertFalse(activity.audioPlayer.isOpen)
        NavigationHelper.openVideoPlayer(activity, PlayerData("two", isOffline = true))
        assertEquals("release", connections[1].events.last())
        assertEquals(1, connections.count { "release" !in it.events })
    }

    @Test
    fun `another video is played by the player that is open`() {
        open()
        layer.minimize()
        settle()
        NavigationHelper.navigateVideo(activity, PlayerData("other"))
        settleUntil { "play other" in video.events }
        assertTrue("play other" in video.events)
        assertFalse(position.isMini)
        assertEquals(1, connections.size)
    }

    @Test
    fun `keys are for the video, unless the user is typing`() {
        open()
        val main = activity as MainActivity
        val event = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F)
        assertTrue(main.onKeyUp(KeyEvent.KEYCODE_F, event))
        assertTrue(layer.isFullscreen)
        activity.browse.search.isFocused = true
        main.onKeyUp(KeyEvent.KEYCODE_F, event)
        assertTrue(layer.isFullscreen)
    }

    @Test
    fun `a tag is searched for behind the player`() {
        open()
        activity.browse.search.search("tag")
        activity.minimizePlayer()
        settle()
        assertTrue(position.isMini)
        assertEquals(
            Destination.SearchResults("tag"),
            activity.browse.navigator.current.destination,
        )
    }

    @Test
    fun `the notification opens the player that is there`() {
        open()
        layer.minimize()
        settle()
        @Suppress("UNCHECKED_CAST")
        (controller as ActivityController<MainActivity>).newIntent(
            Intent().putExtra(IntentData.maximizePlayer, true),
        )
        settle()
        assertFalse(position.isMini)
    }

    @Test
    fun `without internet a download is played`() {
        val offline = Robolectric.buildActivity(NoInternetActivity::class.java).setup()
        controller = offline
        settle()
        NavigationHelper.navigateVideo(activity, PlayerData("one", isOffline = true))
        settle()
        assertTrue(video.request.isOffline && video.request.isNoInternet && video.request.starts)
        pressBack()
        assertTrue(isMini)
        assertFalse(back.hasEnabledCallbacks())
    }

    private fun settleUntil(condition: () -> Boolean) {
        repeat(WAITS) {
            settle()
            if (condition()) return
            Thread.sleep(WAIT_MILLIS)
        }
    }

    private fun readyDownload(videoId: String): DownloadWithItems {
        val dir = Files.createTempDirectory("video-layer-download")
        val file = dir.resolve("$videoId.mp4").also { it.writeBytes(ByteArray(16)) }
        return DownloadWithItems(
            Download(videoId, "Title $videoId"),
            listOf(
                DownloadItem(
                    id = 1,
                    type = FileType.VIDEO,
                    videoId = videoId,
                    fileName = "$videoId.mp4",
                    path = file.toString(),
                    downloadSize = 16,
                ),
            ),
        )
    }

    private fun incompleteDownload(videoId: String): DownloadWithItems {
        val dir = Files.createTempDirectory("video-layer-partial")
        val file = dir.resolve("$videoId.mp4").also { it.writeBytes(ByteArray(4)) }
        return DownloadWithItems(
            Download(videoId, "Title $videoId"),
            listOf(
                DownloadItem(
                    id = 1,
                    type = FileType.VIDEO,
                    videoId = videoId,
                    fileName = "$videoId.mp4",
                    path = file.toString(),
                    downloadSize = 100,
                ),
            ),
        )
    }

    @Test
    fun `a ready download is played automatically by the download player that is open`() {
        val download = readyDownload("two")
        VideoConnecting.findDownload = { download }
        NavigationHelper.openVideoPlayer(activity, PlayerData("one", isOffline = true))
        settle()
        layer.minimize()
        settle()
        NavigationHelper.navigateVideo(activity, PlayerData("two", playlistId = "PL"))
        settleUntil { "play two" in video.events }
        assertNull(activity.dialogs.current)
        assertEquals(1, connections.size)
        assertTrue("play two" in video.events)
        assertFalse("stop" in video.events || "release" in video.events)
        assertFalse(position.isMini)
    }

    @Test
    fun `a ready download is played offline automatically when the online player is open`() {
        val download = readyDownload("two")
        VideoConnecting.findDownload = { download }
        open()
        NavigationHelper.navigateVideo(activity, PlayerData("two", playlistId = "PL"))
        settleUntil { connections.size > 1 }
        assertNull(activity.dialogs.current)
        assertEquals(2, connections.size)
        assertTrue(video.request.isOffline)
        assertEquals("two", video.request.data.videoId)
    }

    @Test
    fun `an incomplete download streams online without asking`() {
        val download = incompleteDownload("two")
        VideoConnecting.findDownload = { download }
        NavigationHelper.openVideoPlayer(activity, PlayerData("one", isOffline = true))
        settle()
        NavigationHelper.navigateVideo(activity, PlayerData("two", playlistId = "PL"))
        settleUntil { connections.size > 1 }
        assertNull(activity.dialogs.current)
        assertEquals(2, connections.size)
        assertFalse(video.request.isOffline)
        assertEquals("two", video.request.data.videoId)
    }

    @Test
    fun `a video that isn't downloaded is streamed without asking`() {
        NavigationHelper.openVideoPlayer(activity, PlayerData("one", isOffline = true))
        settle()
        NavigationHelper.navigateVideo(activity, PlayerData("two", playlistId = "PL"))
        settleUntil { connections.size > 1 }
        assertNull(activity.dialogs.current)
        assertEquals(2, connections.size)
        assertFalse(video.request.isOffline)
    }

    private companion object {
        const val WAITS = 200
        const val WAIT_MILLIS = 10L
    }
}
