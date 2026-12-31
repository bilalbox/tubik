package com.github.libretube.shared.ui.subscriptions

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.shared.ui.browse.settle
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.ChannelRules
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.SubscriptionStore
import com.github.libretube.shared.ui.feed.FeedGroups
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.music_removal_title
import com.github.libretube.shared.ui.resources.unsubscribe
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.jetbrains.compose.resources.StringResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionListTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val storage = InMemoryAccessControlStorage()
    private val access = AccessControl(storage, { emptySet() })
    private val pin = ParentPinController(access)
    private val scope = CoroutineScope(UnconfinedTestDispatcher() + Job())
    private val subscribed = mutableSetOf("UC_A", "UC_B")
    private val store =
        object : SubscriptionStore {
            override suspend fun isSubscribed(channelId: String) = channelId in subscribed

            override suspend fun subscribe(channel: ChannelInfo) {
                subscribed += channel.id
            }

            override suspend fun unsubscribe(channelId: String) {
                subscribed -= channelId
            }
        }
    private val subscribe = SubscribeController(scope, access, pin, store)
    private val rules = ChannelRules(scope, access, pin, ChannelSettingSet({ "" }, {})) { false }
    private val host =
        object : SubscriptionListHost {
            override fun openChannel(channel: ChannelInfo) = record("open ${channel.id}")

            override fun showOptions(channel: ChannelInfo) = record("options ${channel.id}")

            override fun editGroup(group: SubscriptionGroup) = record("edit ${group.name}")
        }
    private val actions =
        SubscriptionListActions({ record("group $it") }, { record("search $it") }) {
            record("retry")
        }
    private val all =
        listOf(
            Subscription("UC_A", "Science", verified = false),
            Subscription("UC_B", "Stories", verified = false),
        )
    private val groups = FeedGroups(listOf(SubscriptionGroup("Kids", listOf("UC_A"))))
    private val one = SubscriptionListState(all.take(1), isLoading = false)

    private fun record(event: String) {
        events += event
    }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun show(state: SubscriptionListState) = compose.setContent {
        TubikTheme(darkTheme = false) {
            SubscriptionListContent(state, subscribe, rules, host, null, actions)
        }
    }

    /** What the options of the first channel offer that may need the Parent PIN. */
    private fun options() = protectedChannelItems(all.first().toChannelInfo(), subscribe, rules) {}

    private fun choose(title: StringResource) = compose.runOnIdle {
        options().single { it.title == title }.onSelect()
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun `unsubscribing needs the Parent PIN`() {
        access.setPin("1234")
        show(one)
        choose(Res.string.unsubscribe)
        assertNotNull(pin.state)
        assertTrue("UC_A" in subscribed)
        compose.runOnIdle { pin.submit("0000") }
        assertTrue("UC_A" in subscribed)
        compose.runOnIdle { pin.dismiss() }
        assertTrue("UC_A" in subscribed)
        choose(Res.string.unsubscribe)
        compose.runOnIdle { pin.submit("1234") }
        assertFalse("UC_A" in subscribed)
        // it stays in the list
        compose.onNodeWithText("Science").assertIsDisplayed()
        click("Subscribe")
        assertTrue("UC_A" in subscribed)
    }

    @Test
    fun `adding a Channel Opt-Out needs the Parent PIN`() {
        access.setPin("1234")
        show(one)
        choose(Res.string.music_removal_title)
        assertNotNull(pin.state)
        compose.runOnIdle { pin.dismiss() }
        assertEquals(emptySet<String>(), storage.musicRemovalDisabledChannels)
    }

    @Test
    fun `with the Allowlist on nobody can be unsubscribed`() {
        storage.allowlistEnabled = true
        show(one)
        compose.onNodeWithText("Science").assertIsDisplayed()
        compose.onNodeWithText("Subscribe").assertDoesNotExist()
        assertFalse(options().any { it.title == Res.string.unsubscribe })
        assertNull(pin.state)
    }

    @Test
    fun `channels, groups and the search lead where they should`() {
        show(SubscriptionListState(all, groups, group = 0, isLoading = false))
        compose.onNodeWithText("Stories").assertDoesNotExist()
        click("Science")
        compose.onNodeWithText("Science").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Options").performClick()
        compose.onNodeWithContentDescription("Edit groups").performClick()
        click("Subscriptions (2)")
        click("Ungrouped (1)")
        compose.onNodeWithText("Search").performTextInput("x")
        assertEquals(
            listOf(
                "open UC_A",
                "options UC_A",
                "options UC_A",
                "edit Kids",
                "group -1",
                "group -2",
                "search x",
            ),
            events,
        )
    }

    @Test
    fun `failing can be retried`() {
        show(SubscriptionListState(isLoading = false, hasFailed = true))
        click("Retry")
        assertEquals(listOf("retry"), events)
    }

    @Test
    fun `channels are filtered by group and name`() {
        val state = SubscriptionListState(all, groups)
        fun names(state: SubscriptionListState) = state.shown.map { it.name }
        assertEquals(listOf("Science", "Stories"), names(state))
        assertEquals(listOf("Science"), names(state.copy(group = 0)))
        assertEquals(listOf("Stories"), names(state.copy(group = FeedGroups.UNGROUPED)))
        assertEquals(listOf("Stories"), names(state.copy(query = " STO")))
    }

    @Test
    fun `the list is loaded off the screen's thread, and only when it is opened`() {
        val loading = CoroutineScope(SupervisorJob())
        var fails = true
        var thread: Thread? = null
        val controller =
            SubscriptionListController(loading) {
                thread = Thread.currentThread()
                check(!fails)
                all
            }
        controller.open(groups, 0)
        loading.settle()
        assertTrue(controller.state.hasFailed)
        assertTrue(thread != Thread.currentThread())
        fails = false
        controller.load()
        loading.settle()
        assertEquals(listOf("Science"), controller.state.shown.map { it.name })
        // a deleted group
        controller.onGroups(FeedGroups())
        assertEquals(FeedGroups.ALL, controller.state.group)
        controller.search("sto")
        controller.select(FeedGroups.ALL)
        assertEquals(listOf("Stories"), controller.state.shown.map { it.name })
    }
}
