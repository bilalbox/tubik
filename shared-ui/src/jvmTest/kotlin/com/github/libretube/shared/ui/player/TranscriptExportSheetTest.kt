package com.github.libretube.shared.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.libretube.shared.ui.theme.TubikTheme
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class TranscriptExportSheetTest {
    @get:Rule val compose = createComposeRule()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    private fun fakeOptions(
        tracks: List<TranscriptTrack>,
        title: String = "Lecture 1",
        loader: suspend (String, Boolean) -> String = { id, ts -> "$id:$ts" },
        onCopy: (String) -> Unit = {},
        onShare: (String, String) -> Unit = { _, _ -> },
    ): VideoOptions =
        object : VideoOptions {
            override var resizeMode = ResizeMode.FIT
            override val videoTitle = title
            override val qualitySummary = "1080p"
            override val qualities = emptyList<PlayerChoice>()
            override val audioTracks = emptyList<PlayerChoice>()
            override val captions = emptyList<PlayerChoice>()
            override val transcriptTracks = tracks
            override val stats = VideoStats()

            override fun hideCaptions() = Unit

            override fun copy(text: String) = onCopy(text)

            override suspend fun loadTranscript(trackId: String, includeTimestamps: Boolean) =
                loader(trackId, includeTimestamps)

            override fun shareTranscript(title: String, text: String) = onShare(title, text)
        }

    @Test
    fun `captions sheet shows export button only when tracks exist and opens export sheet`() {
        var opened: PlayerSheet? = null
        var hasTracks by mutableStateOf(true)
        val withTracks = fakeOptions(listOf(TranscriptTrack("en", "English", isActive = true)))
        val withoutTracks = fakeOptions(emptyList())

        compose.setContent {
            TubikTheme(darkTheme = false) {
                Column {
                    CaptionsSheetContent(
                        video = if (hasTracks) withTracks else withoutTracks,
                        onExportTranscript = { opened = PlayerSheet.TRANSCRIPT_EXPORT },
                        onDismiss = {},
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Export transcript").assertIsDisplayed().performClick()
        assertEquals(PlayerSheet.TRANSCRIPT_EXPORT, opened)

        hasTracks = false
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Export transcript").assertDoesNotExist()
    }

    @Test
    fun `defaults to active track or first track when captions are off`() {
        val activeTracks =
            listOf(
                TranscriptTrack("en", "English", isActive = false),
                TranscriptTrack("es", "Spanish (auto-generated)", isActive = true),
            )
        var showActive by mutableStateOf(true)
        val inactiveTracks =
            listOf(
                TranscriptTrack("en", "English", isActive = false),
                TranscriptTrack("es", "Spanish (auto-generated)", isActive = false),
            )

        compose.setContent {
            TubikTheme(darkTheme = false) {
                Column {
                    TranscriptExportContent(
                        video = fakeOptions(if (showActive) activeTracks else inactiveTracks),
                        onDismiss = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Spanish (auto-generated)").assertIsSelected()

        showActive = false
        compose.waitForIdle()
        compose.onNodeWithText("English").assertIsSelected()
    }

    @Test
    fun `switching track and toggling timestamps invokes share and copy callbacks`() {
        val calls = mutableListOf<String>()
        val tracks =
            listOf(
                TranscriptTrack("en", "English", isActive = true),
                TranscriptTrack("fr", "French", isActive = false),
            )
        var dismissed = 0
        val options =
            fakeOptions(
                tracks = tracks,
                title = "My Video",
                loader = { id, ts -> "text:$id:$ts" },
                onCopy = { calls += "copy:$it" },
                onShare = { title, text -> calls += "share:$title:$text" },
            )

        compose.setContent {
            TubikTheme(darkTheme = false) {
                Column { TranscriptExportContent(options, onDismiss = { dismissed++ }) }
            }
        }

        compose.onNode(isToggleable()).assertIsOn()
        compose.onNodeWithText("French").performClick()
        compose.onNodeWithText("Include timestamps").performClick()
        compose.onNode(isToggleable()).assertIsOff()
        compose.onNodeWithText("Share").performClick()
        compose.waitForIdle()

        assertEquals(listOf("share:My Video:text:fr:false"), calls)
        assertEquals(1, dismissed)

        compose.onNodeWithText("Copy").performClick()
        compose.waitForIdle()
        assertEquals(listOf("share:My Video:text:fr:false", "copy:text:fr:false"), calls)
        assertEquals(2, dismissed)
    }

    @Test
    fun `shows loading state and displays errors without dismissing`() {
        val gate = CompletableDeferred<String>()
        var dismissed = 0
        val options =
            fakeOptions(
                tracks = listOf(TranscriptTrack("en", "English", isActive = true)),
                loader = { _, _ ->
                    gate.await()
                    throw IOException("boom")
                },
            )

        compose.setContent {
            TubikTheme(darkTheme = false) {
                Column { TranscriptExportContent(options, onDismiss = { dismissed++ }) }
            }
        }

        compose.onNodeWithText("Share").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Loading transcript…").assertIsDisplayed()
        compose.onNodeWithText("Share").assertIsNotEnabled()
        compose.onNodeWithText("Copy").assertIsNotEnabled()

        gate.complete("ok")
        compose.waitForIdle()
        compose.onNodeWithText("boom").assertIsDisplayed()
        assertEquals(0, dismissed)
    }

    @Test
    fun `dismissing during load cancels in-flight work without triggering share`() {
        val gate = CompletableDeferred<String>()
        var visible by mutableStateOf(true)
        var shared = false
        var cancelled = false
        val options =
            fakeOptions(
                tracks = listOf(TranscriptTrack("en", "English", isActive = true)),
                loader = { _, _ ->
                    try {
                        gate.await()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        cancelled = true
                        throw e
                    }
                },
                onShare = { _, _ -> shared = true },
            )

        compose.setContent {
            TubikTheme(darkTheme = false) {
                if (visible) {
                    Column { TranscriptExportContent(options, onDismiss = {}) }
                }
            }
        }

        compose.onNodeWithText("Share").performClick()
        compose.waitForIdle()
        visible = false
        compose.waitForIdle()
        gate.complete("late")
        compose.waitForIdle()

        assertTrue(cancelled)
        assertTrue(!shared)
    }
}
