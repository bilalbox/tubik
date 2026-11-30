package com.github.libretube.shared.ui.search

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.SubscriptionStore
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchScreensTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val storage = InMemoryAccessControlStorage()
    private val store =
        object : SubscriptionStore {
            override suspend fun isSubscribed(channelId: String) = false

            override suspend fun subscribe(channel: ChannelInfo) = record("subscribe $channel")

            override suspend fun unsubscribe(channelId: String) = record("unsubscribe $channelId")
        }
    private val subscribe =
        SubscribeController(
            CoroutineScope(UnconfinedTestDispatcher() + Job()),
            AccessControl(storage, { emptySet() }),
            { onVerified, _ -> onVerified() },
            store,
        )
    private val host =
        object : SearchResultsHost, SearchSuggestionsHost {
            override fun open(row: SearchRow) = record("open ${row.id}")

            override fun openChannel(item: ContentItem) = record("channel of ${item.url}")

            override fun showOptions(row: SearchRow) = record("options ${row.id}")

            override fun search(query: String) = record("search $query")

            override fun edit(query: String) = record("edit $query")

            override fun details(item: ContentItem) = "details"

            override fun formatCount(count: Long) = "${count}K"
        }

    private fun record(event: String) {
        events += event
    }

    private fun row(id: String, type: String) =
        SearchRow(
            ContentItem(
                url = id,
                type = type,
                thumbnail = "thumbnail",
                title = id,
                name = id,
                subscribers = 5,
                videos = 7,
                duration = 65,
            ),
        )

    private val video = row("Video", StreamItem.TYPE_STREAM)
    private val channel = row("Channel", StreamItem.TYPE_CHANNEL)
    private val playlist = row("Playlist", StreamItem.TYPE_PLAYLIST)

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun show(state: SearchState) = compose.setContent {
        TubikTheme(darkTheme = false) {
            val actions = SearchActions({ record("filter $it") }, { record("retry") })
            SearchResultsContent(state, subscribe, host, BrowseLayout(), actions)
        }
    }

    @Test
    fun `every kind of result opens and has options`() {
        show(SearchState(listOf(video, channel, playlist)))
        listOf("Video", "Channel", "Playlist").forEach {
            compose.onNodeWithText(it).performClick()
            compose.onNodeWithText(it).performTouchInput { longClick() }
        }
        assertEquals(
            listOf("Video", "Channel", "Playlist").flatMap { listOf("open $it", "options $it") },
            events,
        )
        compose.onNodeWithText("1:05").assertIsDisplayed()
        compose.onNodeWithText("5K subscribers • 7 videos").assertIsDisplayed()
    }

    @Test
    fun `channels can be subscribed to`() {
        show(SearchState(listOf(channel)))
        compose.onNodeWithText("Subscribe").performClick()
        compose.onNodeWithText("Unsubscribe").assertIsDisplayed()
        assertEquals(listOf("subscribe ${channel.item.toChannelInfo("Channel")}"), events)
    }

    @Test
    fun `the Allowlist hides the subscribe button`() {
        storage.allowlistEnabled = true
        show(SearchState(listOf(channel)))
        compose.onNodeWithText("Channel").assertIsDisplayed()
        compose.onNodeWithText("Subscribe").assertDoesNotExist()
        compose.onNodeWithText("Unsubscribe").assertDoesNotExist()
    }

    @Test
    fun `a suggested correction searches for it, an applied one only says so`() {
        show(SearchState(listOf(video), correction = SearchCorrection("better", false)))
        compose.onNodeWithText("better").performClick()
        assertEquals(listOf("search better"), events)
    }

    @Test
    fun `an applied correction can't be selected`() {
        show(SearchState(listOf(video), correction = SearchCorrection("better", true)))
        compose.onNodeWithText("Showing results for:").assertIsDisplayed()
        compose.onNodeWithText("better").performClick()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `an empty result is explained`() {
        show(SearchState())
        compose.onNodeWithText("No results.").assertIsDisplayed()
        compose.onNodeWithText("Channels").performClick()
        assertEquals(listOf("filter CHANNELS"), events)
    }

    @Test
    fun `a failure can be retried`() {
        show(SearchState(hasFailed = true))
        compose.onNodeWithText("No results.").assertDoesNotExist()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(listOf("retry"), events)
    }

    @Test
    fun `suggestions can be searched for, changed and forgotten`() {
        compose.setContent {
            TubikTheme(darkTheme = false) {
                SearchSuggestionsContent(
                    listOf(SuggestionRow("planets", isHistory = true)),
                    showsEmptyHistory = false,
                    host,
                    { record("forget ${it.query}") },
                    BrowseLayout(),
                )
            }
        }
        compose.onNodeWithText("planets").performClick()
        compose.onNodeWithContentDescription("Clear history").performClick()
        compose.onNodeWithContentDescription("planets").performClick()
        assertEquals(listOf("search planets", "forget planets", "edit planets"), events)
    }
}
