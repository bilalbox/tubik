package com.github.libretube.helpers

import androidx.appcompat.view.ContextThemeWrapper
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.navigation.TabSettings
import com.github.libretube.shared.ui.navigation.TubikTab
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The tabs of the new app root must be those that the old bar shows for the same settings. */
@RunWith(RobolectricTestRunner::class)
class TabSettingsUpgradeTest {
    private val context =
        ContextThemeWrapper(
            RuntimeEnvironment.getApplication(),
            R.style.BaseTheme,
        )
    private val ids =
        mapOf(
            R.id.searchFragment to TubikTab.SEARCH,
            R.id.subscriptionsFragment to TubikTab.SUBSCRIPTIONS,
            R.id.libraryFragment to TubikTab.LIBRARY,
            R.id.downloadsFragment to TubikTab.DOWNLOADS,
        )

    @Before fun setUp() = PreferenceHelper.initialize(context)

    private fun <T> permutations(items: List<T>): List<List<T>> =
        if (items.isEmpty()) listOf(emptyList())
        else items.flatMap { first -> permutations(items - first).map { listOf(first) + it } }

    private fun assertSame(order: String, start: Int) {
        PreferenceHelper.putString(PreferenceKeys.NAVBAR_ITEMS, order)
        PreferenceHelper.putInt(PreferenceKeys.START_FRAGMENT, start)
        val old =
            TabSettings(
                NavBarHelper.getNavBarItemPreference(context)
                    .filter { it.second }
                    .map { ids.getValue(it.first) },
                ids.getValue(NavBarHelper.getStartFragmentId(context)),
            )
        assertEquals("$order, $start", old, TabSettings.of(order, start))
    }

    @Test
    fun `every order and visibility keeps its meaning`() {
        permutations(listOf(0, 1, 2, 3)).forEach { order ->
            repeat(1 shl order.size) { hidden ->
                val items = order.map { if (hidden shr it and 1 == 1) "-$it" else "$it" }
                assertSame(items.joinToString(","), Int.MAX_VALUE)
            }
        }
    }

    @Test
    fun `every start tab and unfinished setting keeps its meaning`() {
        listOf("", "0,1,2", "-0,1", "2,0,-1,-3", "-0,-1,-2,-3").forEach { order ->
            (-1..4).forEach { assertSame(order, it) }
        }
    }
}
