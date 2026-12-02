package com.github.libretube.ui.base

import android.content.ClipboardManager
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import com.github.libretube.R
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.AppDatabase
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.enums.PlaylistType
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.DownloadData
import com.github.libretube.services.DownloadService
import com.github.libretube.services.PlaylistDownloadEnqueueService
import com.github.libretube.shared.ui.dialogs.ShareTarget
import com.github.libretube.ui.dialogs.DownloadExports
import com.github.libretube.ui.dialogs.Sharing
import com.github.libretube.ui.dialogs.VideoDownloadChoices
import com.github.libretube.util.AccessControl
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

private const val PIN = "1234"

@RunWith(RobolectricTestRunner::class)
class MediaDialogsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val realFindDownload = VideoDownloadChoices.findDownload
    private val controller by lazy { Robolectric.buildActivity(ThemedActivity::class.java).setup() }
    private val activity
        get() = controller.get()

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
        PreferenceHelper.putBoolean(PreferenceKeys.ALLOWLIST_ENABLED, true)
        AccessControl.instance.setPin(PIN)
        VideoDownloadChoices.findDownload = { false }
    }

    @After
    fun tearDown() {
        PreferenceHelper.settingsStore.clear()
        PreferenceHelper.authStore.clear()
        MediaServiceRepository.resetForTesting()
        DownloadExports.isDone.clear()
        VideoDownloadChoices.findDownload = realFindDownload
    }

    private fun until(condition: () -> Boolean) {
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun show(dialog: ActivityDialog) {
        activity.dialogs.show(dialog)
        idle()
    }

    private fun click(text: String, isPart: Boolean = false) {
        compose
            .onNode(hasText(text, substring = isPart, ignoreCase = true) and hasClickAction())
            .performClick()
        idle()
    }

    private val started: Intent?
        get() = shadowOf(context).nextStartedService ?: shadowOf(context).nextStartedActivity

    private val clipboard
        get() = context.getSystemService(ClipboardManager::class.java).primaryClip

    @Test
    fun `a video is shared with its time only once the PIN is right`() {
        PreferenceHelper.putBoolean(PreferenceKeys.SHARE_WITH_TIME_CODE, true)
        show(
            ActivityDialog.Share(ShareTarget(ShareObjectType.VIDEO, "abc"), "Moons", seconds = 42),
        )
        click("Share")
        assertNotNull(activity.pin.state)
        assertNull(shadowOf(context).nextStartedActivity)
        activity.pin.submit(PIN)
        idle()
        val chooser = shadowOf(activity).nextStartedActivity
        val sent = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("https://youtu.be/abc?t=42", sent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("Moons", sent.getStringExtra(Intent.EXTRA_TITLE))
        assertNull(activity.dialogs.current)
    }

    @Test
    fun `a link is copied only once the PIN is right, and without the time when it is off`() {
        show(ActivityDialog.Share(ShareTarget(ShareObjectType.VIDEO, "abc"), "Moons", null, 42))
        click("Copy")
        assertNotNull(activity.pin.state)
        activity.pin.dismiss()
        idle()
        assertNull(clipboard)
        click("Copy")
        activity.pin.submit(PIN)
        idle()
        assertEquals("https://youtu.be/abc", clipboard!!.getItemAt(0).text)
    }

    @Test
    fun `a video is shared at the second it was left at`() {
        assertEquals(120L, Sharing.seconds(120_999L))
        assertEquals(0L, Sharing.seconds(999L))
    }

    @Test
    fun `turning the time on is remembered`() {
        show(ActivityDialog.Share(ShareTarget(ShareObjectType.VIDEO, "abc"), "Moons", null, 42))
        click(context.getString(R.string.share_with_time))
        assertTrue(PreferenceHelper.getBoolean(PreferenceKeys.SHARE_WITH_TIME_CODE, false))
        compose.onNodeWithText("https://youtu.be/abc?t=42").assertExists()
    }

    private fun streams(uploaderUrl: String) =
        Streams(
            title = "Moons",
            description = "",
            uploader = "Channel",
            uploaderUrl = uploaderUrl,
            uploaderVerified = false,
            duration = 60,
            thumbnailUrl = "",
            category = "",
            videoStreams =
                listOf(
                    PipedStream(url = "v1", format = "MPEG_4", quality = "1080p", codec = "avc1"),
                    PipedStream(url = "v2", format = "MPEG_4", quality = "480p", codec = "avc1"),
                ),
            audioStreams = listOf(PipedStream(url = "a", format = "M4A", quality = "128 kbps")),
        )

    private fun serve(streams: Streams) {
        val unused =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(MediaServiceRepository::class.java),
            ) { _, method, _ ->
                error(method.name)
            } as MediaServiceRepository
        val upstream =
            object : MediaServiceRepository by unused {
                override suspend fun getStreams(videoId: String) = streams
            }
        MediaServiceRepository.resetForTesting(AllowlistMediaServiceRepository(upstream))
    }

    @Test
    fun `a video of a channel that isn't allowed can't be downloaded`() {
        serve(streams("/channel/UNKNOWN"))
        show(ActivityDialog.Download("abc"))
        until { activity.dialogs.current == null }
        assertEquals(
            context.getString(R.string.channel_not_allowed),
            ShadowToast.getTextOfLatestToast(),
        )
        assertNull(started)
    }

    @Test
    fun `a video is downloaded as it was chosen, which needs something chosen`() {
        PreferenceHelper.putBoolean(PreferenceKeys.ALLOWLIST_ENABLED, false)
        PreferenceHelper.putString(PreferenceKeys.DEFAULT_VIDEO_DOWNLOAD_QUALITY, "720")
        serve(streams("/channel/UC1"))
        VideoDownloadChoices.findDownload = { true }
        show(ActivityDialog.Download("abc"))
        until { compose.onAllNodesWithText("Moons").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(context.getString(R.string.already_downloaded)).assertExists()
        // the best one that isn't better than the default
        compose.onNodeWithText("480p avc1", substring = true).assertExists()
        click("128 kbps M4A", isPart = true)
        click("No audio")
        click("480p avc1", isPart = true)
        click("No video")
        click("Download")
        assertEquals(
            context.getString(R.string.nothing_selected),
            ShadowToast.getTextOfLatestToast(),
        )
        assertNull(started)
        click("No video")
        click("1080p avc1", isPart = true)
        click("Download")
        val intent = shadowOf(context).nextStartedService
        assertEquals(DownloadService::class.java.name, intent.component?.className)
        val data = intent.getParcelableExtra(IntentData.downloadData, DownloadData::class.java)!!
        assertEquals("1080p", data.videoQuality)
        assertNull(data.audioQuality)
        assertNull(activity.dialogs.current)
    }

    @Test
    fun `a playlist is downloaded with the remembered choices`() {
        PreferenceHelper.putString("playlist_download_video_quality", "720p")
        PreferenceHelper.putString("playlist_download_audio_language", "de")
        show(ActivityDialog.DownloadPlaylist("PL1", "Moons", PlaylistType.PUBLIC))
        compose.onNodeWithText("720p").assertExists()
        compose.onNodeWithText("German").assertExists()
        compose.onNodeWithText(context.getString(R.string.download_playlist_note)).assertExists()
        click("Download")
        val intent = shadowOf(context).nextStartedService
        assertEquals(PlaylistDownloadEnqueueService::class.java.name, intent.component?.className)
        assertEquals("PL1", intent.getStringExtra(IntentData.playlistId))
        assertEquals("Moons", intent.getStringExtra(IntentData.playlistName))
        assertEquals(720, intent.getIntExtra(IntentData.maxVideoQuality, 0))
        assertEquals("de", intent.getStringExtra(IntentData.audioLanguage))
        assertNull(intent.extras?.getString(IntentData.maxAudioQuality))
        assertEquals(-1, intent.getIntExtra(IntentData.maxAudioQuality, -1))
    }

    @Test
    fun `an export can't be closed before it is done, and is closed when it failed`() {
        DownloadExports.isDone["abc"] = false
        show(ActivityDialog.Export("abc"))
        compose.onNodeWithText(context.getString(R.string.exporting)).assertExists()
        compose.onNodeWithText("OK").assertDoesNotExist()
        DownloadExports.isDone["abc"] = true
        idle()
        click("OK")
        assertNull(activity.dialogs.current)
        DownloadExports.isDone.remove("abc")
        show(ActivityDialog.Export("abc"))
        assertNull(activity.dialogs.current)
    }

    @Test
    fun `playing offline is chosen once`() {
        val choices = mutableListOf<Boolean>()
        show(ActivityDialog.PlayOffline("Moons", listOf("Video: 720p")) { choices += it })
        compose.onNodeWithText("• Video: 720p").assertExists()
        click("Yes")
        assertEquals(listOf(true), choices)
        assertNull(activity.dialogs.current)
    }

    @Test
    fun `the dialogs that can be are kept when the activity is recreated`() {
        val share =
            ActivityDialog.Share(ShareTarget(ShareObjectType.PLAYLIST, "PL1"), "Moons", "img", 3)
        listOf(
                share,
                share.copy(title = null, preview = null, seconds = null),
                ActivityDialog.DownloadPlaylist("PL1", "Moons", PlaylistType.PRIVATE),
                ActivityDialog.Export("abc"),
                ActivityDialog.VideoOptions(
                    StreamItem(url = "/watch?v=abc", title = "Moons"),
                    "PL",
                ),
            )
            .forEach {
                DownloadExports.isDone["abc"] = false
                show(it)
                controller.recreate()
                idle()
                assertEquals(it, activity.dialogs.current)
            }
        show(ActivityDialog.PlayOffline("Moons", emptyList()) {})
        controller.recreate()
        idle()
        assertNull(activity.dialogs.current)
    }

    @Test
    fun `the options of a video act on it through the same actions as elsewhere`() {
        PreferenceHelper.putString(PreferenceKeys.WATCH_POSITIONS, "never")
        PreferenceHelper.putBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, false)
        val video = StreamItem(url = "/watch?v=abc", title = "Moons", thumbnail = "img")
        show(ActivityDialog.VideoOptions(video))
        until { compose.onAllNodesWithText("Moons").fetchSemanticsNodes().isNotEmpty() }
        click("Share")
        assertEquals(
            ActivityDialog.Share(ShareTarget(ShareObjectType.VIDEO, "abc"), "Moons", "img"),
            activity.dialogs.current,
        )
    }

    @Test
    fun `marking a video watched from its options is written, and told to what shows it`() {
        val database =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        DatabaseHolder.testDatabase = database
        try {
            var told = 0
            val video = StreamItem(url = "/watch?v=abc", title = "Moons", duration = 60)
            fun choose(option: String) {
                show(ActivityDialog.VideoOptions(video) { told++ })
                until { compose.onAllNodesWithText(option).fetchSemanticsNodes().isNotEmpty() }
                click(option)
            }
            // without the watch history, only the position tells that it was watched
            for (keepsHistory in listOf(false, true)) {
                PreferenceHelper.putBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, keepsHistory)
                choose("Mark as watched")
                until { told % 2 == 1 }
                assertTrue(runBlocking { DatabaseHelper.isVideoWatched("abc", 60) })
                choose("Mark as unwatched")
                until { told % 2 == 0 }
                assertFalse(runBlocking { DatabaseHelper.isVideoWatched("abc", 60) })
            }
        } finally {
            DatabaseHolder.testDatabase = null
            database.close()
        }
    }
}
