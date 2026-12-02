package com.github.libretube.ui.base

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.shared.ui.playlist.PlaylistStore
import com.github.libretube.ui.activities.AddToPlaylistActivity
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
class PlaylistDialogsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val controller by lazy { Robolectric.buildActivity(ThemedActivity::class.java).setup() }
    private val activity
        get() = controller.get()

    private val results = mutableListOf<String>()

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
    }

    @After
    fun tearDown() {
        PreferenceHelper.settingsStore.clear()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private val video = StreamItem(url = "/watch?v=v1", title = "Rockets")

    @Test
    fun `every dialog is shown again after the activity is recreated`() {
        listOf(
                PlaylistDialog.Create(),
                PlaylistDialog.Create(then = PlaylistDialog.AddTo(video)),
                PlaylistDialog.Create(then = PlaylistDialog.AddTo(null)),
                PlaylistDialog.Rename("1", "One"),
                PlaylistDialog.Describe("1", "About"),
                PlaylistDialog.Delete("1"),
                PlaylistDialog.AddTo(video),
                PlaylistDialog.AddTo(null),
                PlaylistDialog.ImportTemporary("Mix", listOf("a", "b")),
                PlaylistDialog.Export("1", "One"),
            )
            .forEach {
                activity.showPlaylistDialog(it)
                val saved = Bundle()
                activity.dialogs.save(saved)
                assertEquals(ActivityDialog.Playlist(it), restoreActivityDialog(saved))
            }
    }

    private fun listen(key: String) =
        activity.supportFragmentManager.setFragmentResultListener(key, activity) { _, result ->
            results +=
                "$key ${result.keySet().sorted().joinToString { key -> "$key=" + (result.getString(key) ?: result.getBoolean(key)) }}"
        }

    @Test
    fun `changes are told to what shows the playlists`() {
        val dialogs =
            PlaylistDialogs(
                activity,
                activity.dialogs,
                object : PlaylistStore {
                    override suspend fun playlists() = emptyList<Playlists>()

                    override suspend fun create(name: String) = "7"

                    override suspend fun clone(id: String) = null

                    override suspend fun rename(id: String, name: String) = true

                    override suspend fun describe(id: String, description: String) = true

                    override suspend fun delete(id: String) = true

                    override suspend fun add(id: String, videos: List<StreamItem>) = Unit

                    override suspend fun import(name: String, videoIds: List<String>) = Unit
                },
                MainScope(),
            )
        listen("create_playlist_dialog_request_key")
        listen("playlist_options_request_key")
        dialogs.editor.create("New")
        dialogs.editor.rename("7", "New", "Newer")
        dialogs.editor.describe("7", "", "About")
        dialogs.editor.delete("7")
        Thread.sleep(200)
        idle()
        assertEquals(
            listOf(
                "create_playlist_dialog_request_key playlistId=7, playlistTask=true",
                "playlist_options_request_key playlistName=Newer",
                "playlist_options_request_key playlistDescription=About",
                "playlist_options_request_key playlistTask=true",
            ),
            results,
        )
    }

    @Test
    fun `the activity for a video from another app ends with its dialog`() {
        val intent = Intent().putExtra(Intent.EXTRA_TEXT, "https://youtu.be/abcdefghijk")
        // as if it was recreated, so that the video isn't loaded, which would fail here
        val shared =
            Robolectric.buildActivity(AddToPlaylistActivity::class.java, intent)
                .create(Bundle())
                .start()
                .resume()
                .get()
        shared.showPlaylistDialog(PlaylistDialog.AddTo(video))
        idle()
        assertTrue(!shared.isFinishing)
        shared.dialogs.dismiss()
        assertTrue(shared.isFinishing)
        assertNull(shared.dialogs.current)
    }

    @Test
    fun `nothing is left to show without a video`() {
        val shared = Robolectric.buildActivity(AddToPlaylistActivity::class.java).setup().get()
        assertTrue(shared.isFinishing)
    }

    @Test
    fun `a playlist from another app is imported only if that is confirmed`() {
        activity.showPlaylistDialog(PlaylistDialog.ImportTemporary("Mix", listOf("a")))
        idle()
        compose.onNodeWithText("Cancel", ignoreCase = true).performClick()
        idle()
        assertNull(activity.dialogs.current)
    }
}
