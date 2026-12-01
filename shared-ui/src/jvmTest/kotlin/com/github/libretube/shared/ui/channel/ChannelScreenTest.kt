package com.github.libretube.shared.ui.channel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performTouchInput
import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.ChannelTab
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.ExpandableText
import com.github.libretube.shared.ui.search.SearchRow
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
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

private const val OptOutOff = "Music Removal enabled for this channel"
private const val OptOutOn = "Music Removal disabled for this channel"

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelScreenTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val storage = InMemoryAccessControlStorage()
    private val access = AccessControl(storage, { setOf("UC") })
    private val scope = CoroutineScope(UnconfinedTestDispatcher() + Job())
    private var muted = ""
    private var isPinRight = true
    private val store =
        object : SubscriptionStore {
            override suspend fun isSubscribed(channelId: String) = true

            override suspend fun subscribe(channel: ChannelInfo) = record("subscribe")

            override suspend fun unsubscribe(channelId: String) = record("unsubscribe $channelId")
        }
    private val subscribe =
        SubscribeController(scope, access, { done, _ -> if (isPinRight) done() }, store)
    private val rules =
        ChannelRules(
            scope,
            access,
            { done, _ -> if (isPinRight) done() },
            ChannelSettingSet({ muted }, { muted = it }),
        ) {
            true
        }
    private val host =
        object : ChannelHost {
            override fun open(row: SearchRow) = record("open ${row.id}")

            override fun openChannel(item: ContentItem) = record("channel")

            override fun showOptions(row: SearchRow) = record("options ${row.id}")

            override fun showChannelOptions(details: ChannelDetails) =
                record("options of ${details.id}")

            override fun showImage(url: String) = record("image $url")

            override fun copy(text: String) = record("copy $text")

            override fun openLink(url: String) = record("link $url")

            override fun onMusicRemovalChanged(removesMusic: Boolean) =
                record("removes music $removesMusic")

            override fun details(item: ContentItem) = "details"

            override fun formatCount(count: Long) = "${count}K"
        }
    private val actions =
        ChannelUiActions({ record("refresh") }, { record("retry") }) { record("tab $it") }
    private val details =
        ChannelDetails(
            "UC",
            Channel("UC", "Name", "avatar", description = "Text", subscriberCount = 5),
            listOf(ChannelTab("videos", ""), ChannelTab("shorts", "")),
        )
    private val row =
        SearchRow(ContentItem("id", StreamItem.TYPE_STREAM, "", "Video", uploaderUrl = "UC"))

    private fun record(event: String) {
        events += event
    }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun show(
        state: ChannelState = ChannelState(details),
        tab: ChannelTabState = ChannelTabState(listOf(row)),
    ) = compose.setContent {
        TubikTheme(darkTheme = false) {
            ChannelContent(state, tab, subscribe, rules, host, BrowseLayout(), actions)
        }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun `the channel and its videos lead where they should`() {
        show()
        compose.onNodeWithText("5K subscribers").assertIsDisplayed()
        click("Video")
        compose.onNodeWithText("Video").performTouchInput { longClick() }
        click("Shorts")
        compose.onNodeWithContentDescription("Options").performClick()
        compose.onNodeWithText("Name").performTouchInput { longClick() }
        assertEquals(
            listOf("open id", "options id", "tab 1", "options of UC", "copy Name"),
            events,
        )
    }

    @Test
    fun `unsubscribing and the opt-out need the right PIN`() {
        access.setPin("1234")
        isPinRight = false
        show()
        click("Unsubscribe")
        compose.onNodeWithContentDescription(OptOutOff).performClick()
        compose.onNodeWithContentDescription(OptOutOff).assertIsDisplayed()
        assertEquals(emptyList<String>(), events)

        isPinRight = true
        compose.onNodeWithContentDescription(OptOutOff).performClick()
        compose.onNodeWithContentDescription(OptOutOn).assertIsDisplayed()
        click("Unsubscribe")
        assertEquals(listOf("removes music false", "unsubscribe UC"), events)
    }

    @Test
    fun `the button follows an opt-out that was dropped elsewhere`() {
        storage.musicRemovalDisabledChannels = setOf("UC")
        show()
        compose.onNodeWithContentDescription(OptOutOn).assertIsDisplayed()
        compose.runOnIdle { access.clearChannelOptOut("UC") }
        compose.onNodeWithContentDescription(OptOutOff).assertIsDisplayed()
    }

    @Test
    fun `with the Allowlist on neither subscriptions nor notifications can be changed`() {
        storage.allowlistEnabled = true
        show()
        compose.onNodeWithText("Unsubscribe").assertDoesNotExist()
        compose.onNodeWithContentDescription("Notifications").assertDoesNotExist()
        compose.onNodeWithContentDescription(OptOutOff).assertIsDisplayed()
    }

    @Test
    fun `there is no opt-out without Music Removal`() {
        storage.musicRemovalEnabled = false
        show()
        compose.onNodeWithContentDescription(OptOutOff).assertDoesNotExist()
        compose.onNodeWithContentDescription(OptOutOn).assertDoesNotExist()
    }

    @Test
    fun `notifications are a switch, which unsubscribing hides`() {
        show()
        compose.onNodeWithContentDescription("Notifications").assertIsOn().performClick()
        compose.onNodeWithContentDescription("Notifications").assertIsOff()
        assertEquals("UC", muted)
        click("Unsubscribe")
        compose.onNodeWithContentDescription("Notifications").assertDoesNotExist()
    }

    @Test
    fun `a channel that isn't allowed shows nothing to act on`() {
        show(ChannelState(isNotAllowed = true))
        compose.onNodeWithText("This channel is not in your Allowed Channels").assertIsDisplayed()
        compose.onNodeWithText("Video").assertDoesNotExist()
        compose.onNodeWithContentDescription(OptOutOff).assertDoesNotExist()
        compose.onNodeWithContentDescription("Options").assertDoesNotExist()
    }

    @Test
    fun `before the channel is known there is nothing to act on either`() {
        show(ChannelState(hasFailed = true))
        compose.onNodeWithContentDescription(OptOutOff).assertDoesNotExist()
        click("Retry")
        assertEquals(listOf("refresh"), events)
    }

    @Test
    fun `a failed tab can be retried`() {
        show(tab = ChannelTabState(hasFailed = true))
        click("Retry")
        assertEquals(listOf("retry"), events)
    }

    @Test
    fun `links in descriptions are only handed over`() {
        compose.setContent {
            TubikTheme(false) {
                ExpandableText("See https://a.example/b.", {}, { record("link $it") })
            }
        }
        compose.onNode(hasText("See", substring = true)).performFirstLinkClick()
        assertEquals(listOf("link https://a.example/b"), events)
    }
}
