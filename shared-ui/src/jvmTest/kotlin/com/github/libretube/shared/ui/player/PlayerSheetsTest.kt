package com.github.libretube.shared.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.PlayingQueue
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PlayerSheetsTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val oldReader = DomainRuntime.repeatModeReader
    private val oldWriter = DomainRuntime.repeatModeWriter
    private var repeatMode = PlayingQueue.REPEAT_MODE_OFF

    private val player =
        object : PlaybackController {
            override var speed by mutableStateOf(SpeedState())
            override var pitch by mutableFloatStateOf(0f)
            override var skipsSilence by mutableStateOf(false)

            override fun choosePreferredSpeed(speed: Float) = record("speed $speed")

            override fun changePitch(semitones: Float) {
                pitch = semitones
                record("pitch $semitones")
            }

            override fun skipSilence(skip: Boolean) = record("skip $skip")

            override fun seekTo(positionMillis: Long) = record("seek $positionMillis")

            override fun play(videoId: String) = record("play $videoId")
        }
    private val options =
        object : VideoOptions {
            override var resizeMode = ResizeMode.FIT
            override val videoTitle = "Test video"
            override val qualitySummary = "1080p - Auto"
            override val qualities =
                listOf(
                    PlayerChoice("Auto", true) { record("auto") },
                    PlayerChoice("720p", false) { record("720p") },
                )
            override val audioTracks = listOf(PlayerChoice("English", true) {})
            override val captions = listOf(PlayerChoice("German", true) { record("german") })
            override var transcriptTracks = listOf(TranscriptTrack("de", "German", isActive = true))
            override val stats = VideoStats("id1", "vp9", "640x360", "opus")

            override fun hideCaptions() = record("no captions")

            override fun copy(text: String) = record("copy $text")

            override suspend fun loadTranscript(trackId: String, includeTimestamps: Boolean) =
                "transcript"

            override fun shareTranscript(title: String, text: String) = record("share $title")
        }
    private val timer =
        object : SleepTimerControl {
            override var timeLeftMillis = 0L

            override fun start(minutes: Long) {
                timeLeftMillis = minutes * 60_000
                record("start $minutes")
            }

            override fun stop() {
                timeLeftMillis = 0
                record("stop")
            }
        }

    private val fixture = BrowseFixture()
    private val queue =
        QueueController(
            CoroutineScope(Job()),
            fixture.accessControl,
            fixture.watchState,
        )

    private fun record(event: String) {
        events += event
    }

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        DomainRuntime.repeatModeReader = { repeatMode }
        DomainRuntime.repeatModeWriter = { repeatMode = it }
    }

    @After
    fun tearDown() {
        fixture.close()
        DomainRuntime.repeatModeReader = oldReader
        DomainRuntime.repeatModeWriter = oldWriter
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        TubikTheme(darkTheme = false) { Column { content() } }
    }

    private fun click(text: String) {
        compose.onNodeWithText(text).performClick()
    }

    @Test
    fun `repeat announces the selected mode on the button`() {
        var index by mutableIntStateOf(0)
        show { RepeatButton(RepeatModes[index % RepeatModes.size].first) { index++ } }
        val button = compose.onNodeWithContentDescription("Repeat")
        listOf("None", "Current", "Repeat all", "None").forEachIndexed { i, label ->
            if (i > 0) button.performClick()
            assertEquals(
                label,
                button.fetchSemanticsNode().config[SemanticsProperties.StateDescription],
            )
        }
        assertEquals(3, index)
    }

    @Test
    fun `opening the speed picker changes nothing`() {
        player.speed = SpeedState(1.5f, removesMusic = true)
        show { PlaybackOptionsContent(player) }
        compose.waitForIdle()
        // the Preferred Speed may be faster than what can be played now
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `speeds above the Music Removal limit can't be chosen`() {
        player.speed = SpeedState(1f, removesMusic = true)
        show { PlaybackOptionsContent(player) }
        compose.onNodeWithText("1.5x").assertExists()
        compose.onNodeWithText("2x").assertDoesNotExist()
        compose.onNodeWithContentDescription("Playback speed").performSemanticsAction(
            SemanticsActions.SetProgress,
        ) {
            val _ = it(4f)
        }
        assertEquals(listOf("speed 1.5"), events)
    }

    @Test
    fun `the picker follows Music Removal being turned on and off`() {
        show { PlaybackOptionsContent(player) }
        compose.onNodeWithText("2x").assertExists()
        player.speed = SpeedState(1.5f, removesMusic = true)
        compose.waitForIdle()
        compose.onNodeWithText("2x").assertDoesNotExist()
        player.speed = SpeedState(2f)
        compose.waitForIdle()
        compose.onNodeWithText("2.5x").performScrollTo().performClick()
        assertEquals(listOf("speed 2.5"), events)
    }

    @Test
    fun `a pitch out of range isn't used`() {
        show { PlaybackOptionsContent(player) }
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("13")
        field.performImeAction()
        compose
            .onNodeWithText("Value must be between -12 (minimum) and 12 (maximum)")
            .assertIsDisplayed()
        field.performTextReplacement("2,5")
        field.performImeAction()
        click("+1")
        compose.onNodeWithContentDescription("Restore defaults").performClick()
        assertEquals(listOf("pitch 2.5", "pitch 3.5", "pitch 0.0"), events)
        compose.onNodeWithContentDescription("Restore defaults").assertDoesNotExist()
    }

    @Test
    fun `silence can be skipped`() {
        show { PlaybackOptionsContent(player) }
        click("Skip silence")
        assertEquals(listOf("skip true"), events)
    }

    @Test
    fun `the menu shows what is chosen and opens the others`() {
        player.speed = SpeedState(1.25f)
        timer.timeLeftMillis = 61_000
        val opened = mutableListOf<PlayerSheet>()
        show { VideoMenuContent(player, options, timer, { opened += it }) }
        listOf("None", "Fit", "1.25x", "2 min left", "1080p - Auto", "English", "German").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        listOf(
                "Repeat mode",
                "Resize mode",
                "Playback speed",
                "Sleep timer",
                "Quality",
                "Audio track",
                "Captions",
                "Export transcript",
                "Stats for nerds",
            )
            .forEach { compose.onNodeWithText(it).performScrollTo().performClick() }
        assertEquals(PlayerSheet.entries - PlayerSheet.MENU - PlayerSheet.QUEUE, opened)
    }

    @Test
    fun `a video without captions can't export a transcript`() {
        options.transcriptTracks = emptyList()
        val opened = mutableListOf<PlayerSheet>()
        show { VideoMenuContent(player, options, timer, { opened += it }) }
        compose.onNodeWithText("No captions available").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Export transcript").performScrollTo().performClick()
        assertEquals(emptyList<PlayerSheet>(), opened)
    }

    @Test
    fun `choosing closes the sheet`() {
        val host = PlayerSheetHost(player, options, timer, queue, null) {}
        var sheet by mutableStateOf(PlayerSheet.QUALITY)
        show { PlayerSheetContent(sheet, host, {}, { record("dismiss") }) }
        compose.onNodeWithText("Auto").assertIsSelected()
        click("720p")
        sheet = PlayerSheet.CAPTIONS
        compose.waitForIdle()
        compose.onNodeWithText("German").assertIsSelected()
        click("None")
        sheet = PlayerSheet.RESIZE
        compose.waitForIdle()
        click("Zoom")
        sheet = PlayerSheet.REPEAT
        compose.waitForIdle()
        click("Repeat all")
        assertEquals(
            listOf("dismiss", "720p", "dismiss", "no captions", "dismiss", "dismiss"),
            events,
        )
        assertEquals(ResizeMode.ZOOM, options.resizeMode)
        assertEquals(PlayingQueue.REPEAT_MODE_ALL, repeatMode)
    }

    @Test
    fun `the video's ID can be copied`() {
        show { StatsContent(options.stats, options::copy) }
        compose.onNodeWithText("640x360").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy").performClick()
        assertEquals(listOf("copy id1"), events)
    }

    @Test
    fun `the sleep timer starts with a valid time and can be stopped`() {
        show { SleepTimerContent(timer) }
        val start = compose.onNodeWithText("Start sleep timer")
        start.assertIsNotEnabled()
        listOf("0", "-5", "abc", "99999").forEach {
            compose.onNode(hasSetTextAction()).performTextReplacement(it)
            start.assertIsNotEnabled()
        }
        compose.onNodeWithText("Invalid input").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("90")
        compose.mainClock.autoAdvance = false
        start.performClick()
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText("1:30:00").assertIsDisplayed()
        click("Disable sleep timer")
        compose.mainClock.advanceTimeBy(1000)
        click("20 min")
        assertEquals(listOf("start 90", "stop", "start 20"), events)
    }

    @Test
    fun `a chapter is where the video goes`() {
        val chapters = listOf(ChapterSegment("One", start = 0), ChapterSegment("Two", start = 75))
        show { ChaptersContent(ChapterList(chapters, 0, 100), null, { record("seek $it") }) }
        compose.onNodeWithText("Duration: 0:25").assertIsDisplayed()
        click("Two")
        assertEquals(listOf("seek 75000"), events)
    }

    @Test
    fun `queue rows are played, removed and moved, except for removing the current one`() {
        val items = listOf("a", "b", "c").map { StreamItem(url = it, title = "Title $it") }
        val actions =
            QueueRowActions(
                { record("select ${it.videoId}") },
                { record("remove ${it.videoId}") },
                { item, target -> record("move ${item.videoId} ${target.videoId}") },
            )
        show { QueueList(QueueState(items, "a"), null, actions) }
        click("Title b")
        compose.onNodeWithText("Title a").performTouchInput { swipeLeft() }
        compose.onNodeWithText("Title b").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        val moves =
            compose
                .onNodeWithText("Title c")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
        assertEquals(listOf("Move up"), moves.map { it.label })
        assertTrue(moves.single().action())
        assertEquals(listOf("select b", "remove b", "move c b"), events)
    }

    @Test
    fun `a row is moved by dragging its handle past another one`() {
        var items by
            mutableStateOf(listOf("a", "b", "c").map { StreamItem(url = it, title = "Title $it") })
        val actions =
            QueueRowActions({}, {}) { item, target ->
                record("move ${item.videoId} ${target.videoId}")
                items =
                    items.toMutableList().apply {
                        val to = indexOf(target)
                        remove(item)
                        add(to, item)
                    }
            }
        show { QueueList(QueueState(items, "a"), null, actions) }
        val rowHeight = compose.onNodeWithText("Title a").fetchSemanticsNode().size.height.toFloat()
        compose.onNodeWithText("Title a").performTouchInput {
            down(Offset(width - 40f, height / 2f))
            repeat(16) { moveBy(Offset(0f, rowHeight / 10)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("b", "a", "c"), items.map { it.url })
        assertEquals(listOf("move a b"), events)
    }
}
