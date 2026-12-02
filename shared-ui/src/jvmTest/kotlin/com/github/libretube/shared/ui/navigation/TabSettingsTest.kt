package com.github.libretube.shared.ui.navigation

import com.github.libretube.shared.ui.dialogs.move
import com.github.libretube.shared.ui.dialogs.show
import org.junit.Assert.assertEquals
import org.junit.Test

/** The positions of the tabs in the menu that the app had before. They are what is stored. */
private val OldMenu =
    listOf(TubikTab.SEARCH, TubikTab.SUBSCRIPTIONS, TubikTab.LIBRARY, TubikTab.DOWNLOADS)
private val OldDefault = OldMenu.map { it to (it != TubikTab.DOWNLOADS) }

/** How versions up to 1.3.2 read and wrote the same settings. It must not be changed. */
private object OldVersion {
    fun read(order: String): List<Pair<TubikTab, Boolean>> {
        val items = order.split(",")
        if (items.size != OldMenu.size) return OldDefault
        return items.map { OldMenu[it.replace("-", "").toInt()] to !it.contains("-") }
    }

    fun start(order: String, start: Int): TubikTab =
        if (start == Int.MAX_VALUE || start !in OldMenu.indices) {
            read(order).firstOrNull { it.second }?.first ?: TubikTab.SEARCH
        } else {
            OldMenu[start]
        }

    fun write(items: List<Pair<TubikTab, Boolean>>): String =
        items.joinToString(",") { (tab, isVisible) ->
            val index = OldMenu.indexOf(tab)
            if (isVisible) index.toString() else "-$index"
        }
}

class TabSettingsTest {
    private fun <T> permutations(items: List<T>): List<List<T>> =
        if (items.isEmpty()) listOf(emptyList())
        else items.flatMap { first -> permutations(items - first).map { listOf(first) + it } }

    private val orders =
        permutations(listOf(0, 1, 2, 3)).flatMap { order ->
            List(1 shl order.size) { hidden ->
                order
                    .mapIndexed { i, tab -> if (hidden shr i and 1 == 1) "-$tab" else "$tab" }
                    .joinToString(",")
            }
        }

    private val TabSettings.pairs
        get() = choices.map { it.tab to it.isVisible }

    private fun assertSame(order: String, start: Int) {
        val settings = TabSettings.of(order, start)
        val name = "$order, $start"
        assertEquals(name, OldVersion.read(order), settings.pairs)
        assertEquals(name, OldVersion.start(order, start), settings.start)
        assertEquals(name, OldVersion.write(OldVersion.read(order)), settings.order)
    }

    @Test
    fun `every order, visibility and start tab keeps its meaning, and is written as before`() {
        assertEquals(384, orders.size)
        orders.forEach { order ->
            (listOf(-1, Int.MAX_VALUE) + OldMenu.indices).forEach { assertSame(order, it) }
        }
    }

    @Test
    fun `unfinished settings keep their meaning`() {
        listOf("", "0,1,2", "-0,1").forEach { order -> (-1..4).forEach { assertSame(order, it) } }
        listOf("0,1,2,2", "a,b,c,d", "0,1,2,3,0", "0,1,2,3,x").forEach {
            assertEquals(it, OldDefault, TabSettings.of(it, null).pairs)
        }
    }

    @Test
    fun `what was written is read again`() = orders.forEach {
        assertEquals(it, TabSettings.of(it, null).order)
    }

    @Test
    fun `hidden tabs keep their place`() {
        val settings = TabSettings.of("3,-2,1,0", 0)
        assertEquals("3,2,1,0", settings.show(TubikTab.LIBRARY, true).order)
        assertEquals("1,3,-2,0", settings.move(TubikTab.SUBSCRIPTIONS, TubikTab.DOWNLOADS).order)
        assertEquals("-2,1,0,3", settings.move(TubikTab.DOWNLOADS, TubikTab.SEARCH).order)
        assertEquals(TubikTab.SEARCH, settings.move(TubikTab.DOWNLOADS, TubikTab.SEARCH).start)
    }

    @Test
    fun `the tabs are stored by their position, so that must never change`() =
        assertEquals(OldMenu, TubikTab.entries.toList())
}
