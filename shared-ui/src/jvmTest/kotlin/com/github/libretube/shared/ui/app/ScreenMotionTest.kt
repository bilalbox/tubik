package com.github.libretube.shared.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScreenMotionTest {
    @get:Rule val compose = createComposeRule()

    private fun left() = compose.onNodeWithTag("screen").fetchSemanticsNode().boundsInRoot.left

    @Test
    fun `a screen is where it belongs unless the user swipes back`() {
        var progress by mutableFloatStateOf(0f)
        compose.setContent {
            Box(Modifier.appear().followBack { progress }) {
                Box(Modifier.size(200.dp).testTag("screen"))
            }
        }
        compose.waitForIdle()
        assertEquals(0f, left())
        progress = 1f
        compose.waitForIdle()
        assertTrue(left() > 0f)
        progress = 0f
        compose.waitForIdle()
        assertEquals(0f, left())
    }
}
