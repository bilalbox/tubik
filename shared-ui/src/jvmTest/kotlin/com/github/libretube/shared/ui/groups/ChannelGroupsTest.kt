package com.github.libretube.shared.ui.groups

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.settle
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ChannelGroupsTest {
    @get:Rule val compose = createComposeRule()

    private val fixture = BrowseFixture()
    // changes start in order, as on the main thread of the app
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    private var published = emptyList<SubscriptionGroup>()
    private val controller = ChannelGroupsController(scope, fixture.userData) { published = it }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @After fun tearDown() = fixture.close()

    private fun save(name: String, vararg channels: String, id: String? = null) {
        controller.save(GroupEdit(id, name, channels.toSet()))
        scope.settle()
    }

    /** As it is after the app was restarted. */
    private fun stored() = runBlocking {
        fixture.userData.getSubscriptionGroups().map { it.name to it.channels.toSet() }
    }

    private fun group(name: String) = controller.groups.single { it.name == name }

    @Test
    fun `editing a group keeps the channels that weren't changed`() {
        save("G", "A", "B")
        save("G", "A", "B", "C", id = "G")
        assertEquals(listOf("G" to setOf("A", "B", "C")), stored())
        save("G", "B", id = "G")
        assertEquals(listOf("G" to setOf("B")), stored())
        assertEquals(stored(), published.map { it.name to it.channels.toSet() })
    }

    @Test
    fun `renaming a group doesn't leave the old one behind`() {
        save("G", "A", "B")
        save("H", "A", "C", id = "G")
        assertEquals(listOf("H" to setOf("A", "C")), stored())
        assertEquals(group("H").toEdit(), GroupEdit("H", "H", setOf("A", "C")))
    }

    @Test
    fun `a group can't take the name of another one`() {
        save("G", "A")
        save("H", "B")
        val edit = GroupEdit("H", " G ", setOf("B"))
        assertEquals(GroupNameError.EXISTS, controller.nameError(edit))
        controller.save(edit)
        controller.save(GroupEdit(null, "G", setOf("C")))
        scope.settle()
        assertEquals(listOf("G" to setOf("A"), "H" to setOf("B")), stored())
    }

    @Test
    fun `a group needs a name and a channel`() {
        assertEquals(GroupNameError.EMPTY, controller.nameError(GroupEdit(name = " ")))
        assertNull(controller.nameError(GroupEdit(name = "G")))
        assertFalse(controller.canSave(GroupEdit(name = "G")))
        assertTrue(controller.canSave(GroupEdit(name = "G", channels = setOf("A"))))
    }

    @Test
    fun `the order is stored`() {
        listOf("A", "B", "C").forEach { save(it, "channel") }
        assertEquals(listOf("A", "B", "C"), stored().map { it.first })
        controller.move(group("C"), -1)
        controller.move(group("A"), 1)
        controller.move(group("A"), -5)
        scope.settle()
        assertEquals(listOf("C", "A", "B"), stored().map { it.first })
        save("Z", "channel", id = "A")
        assertEquals(listOf("C", "Z", "B"), stored().map { it.first })
    }

    @Test
    fun `groups are deleted and loaded`() {
        save("A", "channel")
        save("B", "channel")
        controller.delete(group("A"))
        scope.settle()
        assertEquals(listOf("B"), stored().map { it.first })
        val other = ChannelGroupsController(scope, fixture.userData)
        other.load()
        scope.settle()
        assertEquals(listOf("B"), other.groups.map { it.name })
    }

    @Test
    fun `quick changes of a channel's groups are all stored`() {
        save("A", "x")
        save("B", "x")
        controller.setMember(group("A"), "y", true)
        controller.setMember(group("B"), "y", true)
        controller.setMember(group("A"), "x", false)
        controller.setMember(group("A"), "y", false)
        controller.setMember(group("A"), "y", true)
        scope.settle()
        assertEquals(listOf("A" to setOf("y"), "B" to setOf("x", "y")), stored())
    }

    @Test
    fun `the list moves, edits and deletes`() {
        val events = mutableListOf<String>()
        val groups = listOf(SubscriptionGroup("A"), SubscriptionGroup("B"))
        compose.setContent {
            TubikTheme(darkTheme = false) {
                GroupsContent(
                    groups,
                    GroupsActions(
                        { events += "edit ${it?.name}" },
                        { events += "delete ${it.name}" },
                        { group, by -> events += "move ${group.name} $by" },
                    ),
                )
            }
        }
        fun click(label: String, row: Int) =
            compose.onAllNodesWithContentDescription(label)[row].performClick()
        compose.onNodeWithText("New").performClick()
        compose.onAllNodesWithContentDescription("Move up")[0].assertIsNotEnabled()
        compose.onAllNodesWithContentDescription("Move down")[1].assertIsNotEnabled()
        click("Move up", 1)
        click("Move down", 0)
        click("Edit groups", 1)
        click("Delete from downloads", 0)
        assertEquals(
            listOf("edit null", "move B -1", "move A 1", "edit B", "delete A"),
            events,
        )
    }

    @Test
    fun `a new group is named, filled and saved`() {
        var edit by mutableStateOf(GroupEdit())
        var isDone = false
        val channels =
            listOf(
                Subscription("UC_A", "Science", verified = false),
                Subscription("UC_B", "Stories", verified = false),
            )
        compose.setContent {
            TubikTheme(darkTheme = false) {
                GroupEditContent(edit, channels, controller, { edit = it }, { isDone = true })
            }
        }
        compose.onNodeWithText("OK").assertIsNotEnabled()
        compose.onNodeWithText("Group name").performTextInput("Kids")
        compose.onNodeWithText("Search").performTextInput("sci")
        compose.onNodeWithText("Stories").assertDoesNotExist()
        compose.onNodeWithText("Science").assertIsOff().performClick()
        compose.onNodeWithText("Science").assertIsOn()
        compose.onNodeWithText("OK").assertIsEnabled().performClick()
        compose.waitForIdle()
        scope.settle()
        assertTrue(isDone)
        assertEquals(listOf("Kids" to setOf("UC_A")), stored())
    }

    @Test
    fun `a channel's groups are ticked`() {
        val events = mutableListOf<String>()
        val groups = listOf(SubscriptionGroup("A", listOf("UC")), SubscriptionGroup("B"))
        compose.setContent {
            TubikTheme(darkTheme = false) {
                Column {
                    AddToGroupContent(
                        groups,
                        "UC",
                        { group, isMember ->
                            events += "${group.name} $isMember"
                        },
                    )
                }
            }
        }
        compose.onNodeWithText("A").assertIsOn().performClick()
        compose.onNodeWithText("B").assertIsOff().performClick()
        assertEquals(listOf("A false", "B true"), events)
    }
}
