package com.github.libretube.ui.sheets

import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.ThemedActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PlaylistActionsTest {
    private val activity by lazy {
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
        Robolectric.buildActivity(ThemedActivity::class.java).setup().get()
    }

    private fun opened(option: PlaylistOption, description: String = "About moons"): Any? {
        val actions =
            PlaylistActions(activity, "1", "Moons", PlaylistType.PRIVATE, null, description)
        runBlocking { actions.run(option) }
        return (activity.dialogs.current as ActivityDialog.Playlist).dialog
    }

    @Test
    fun `the description is changed starting from what it is`() =
        assertEquals(
            PlaylistDialog.Describe("1", "About moons"),
            opened(PlaylistOption.CHANGE_DESCRIPTION),
        )

    @Test
    fun `the name is changed starting from what it is`() =
        assertEquals(PlaylistDialog.Rename("1", "Moons"), opened(PlaylistOption.RENAME))
}
