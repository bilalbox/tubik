package com.github.libretube.ui.video

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.controls.VideoAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VideoPanelsTest : VideoPlayerFixture() {
    private val panels
        get() = checkNotNull(layer.screen).panels

    /** The panel, which can be closed. */
    private val handle =
        SemanticsMatcher("a panel") { node ->
            node.config.getOrNull(SemanticsActions.CustomActions).orEmpty().any {
                it.label == "Close"
            }
        }

    private fun openComments() {
        panels.openComments()
        settle()
    }

    @Test
    fun `the comments are below the video, which they don't cover`() {
        open()
        openComments()
        assertEquals(VideoPanel.COMMENTS, panels.shown)
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val top = compose.onNode(handle).fetchSemanticsNode().boundsInWindow.top
        assertTrue("$top below ${location[1] + view.height}", top >= location[1] + view.height)
    }

    @Test
    fun `Back closes the panel before it minimizes the player`() {
        open()
        openComments()
        pressBack()
        assertNull(panels.shown)
        assertFalse(position.isMini)
        pressBack()
        assertTrue(position.isMini)
    }

    @Test
    fun `the mini player, full screen and picture-in-picture close the panel`() {
        open()
        openComments()
        layer.minimize()
        settle()
        assertNull(panels.shown)
        layer.maximize()
        settle()
        openComments()
        layer.enterFullscreen()
        settle()
        assertNull(panels.shown)
        view.onAction(VideoAction.CHAPTERS)
        settle()
        assertEquals(VideoPanel.CHAPTERS, panels.shown)
        compose.onNode(handle).assertExists()
        setPictureInPicture(true)
        assertNull(panels.shown)
    }

    @Test
    fun `the chapters button toggles them, and another video closes only the comments`() {
        open()
        view.onAction(VideoAction.CHAPTERS)
        settle()
        assertEquals(VideoPanel.CHAPTERS, panels.shown)
        video.load(streams)
        settle()
        assertEquals(VideoPanel.CHAPTERS, panels.shown)
        view.onAction(VideoAction.CHAPTERS)
        settle()
        assertNull(panels.shown)
        openComments()
        video.load(streams.copy(title = "Other"))
        settle()
        assertNull(panels.shown)
    }

    @Test
    fun `the comments can't be opened while the Allowlist hides them, and close when it is on`() {
        open()
        openComments()
        controller.pause()
        PreferenceHelper.putBoolean(PreferenceKeys.ALLOWLIST_ENABLED, true)
        controller.resume()
        settle()
        assertNull(panels.shown)
        openComments()
        assertNull(panels.shown)
    }

    @Test
    fun `the chapter in the controls opens the chapters`() {
        open()
        view.controls.update { copy(chapter = "Introduction") }
        view.controls.showPermanently()
        settle()
        compose.onNodeWithText("Introduction").performClick()
        settle()
        assertEquals(VideoPanel.CHAPTERS, panels.shown)
    }
}
