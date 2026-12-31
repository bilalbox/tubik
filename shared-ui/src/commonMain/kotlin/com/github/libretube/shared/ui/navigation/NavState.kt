package com.github.libretube.shared.ui.navigation

/** @property id tells two visits of the same screen apart, also after they were saved */
data class NavEntry(val id: Int, val destination: Destination)

internal data class NavState(
    val tab: TubikTab,
    val stacks: Map<TubikTab, List<NavEntry>>,
    val nextId: Int,
) {
    constructor(start: TubikTab) : this(start, mapOf(start to listOf(NavEntry(0, start.root))), 1)

    val stack: List<NavEntry>
        get() = stacks.getValue(tab)

    fun with(stack: List<NavEntry>) = copy(stacks = stacks + (tab to stack))

    /** With the first screen of the tab, if nothing was opened in it yet. */
    fun withRoot(): NavState =
        if (tab in stacks) this
        else copy(nextId = nextId + 1).with(listOf(NavEntry(nextId, tab.root)))

    fun save(): List<List<String>> =
        listOf(listOf(tab.name)) +
            stacks.flatMap { (tab, stack) ->
                stack.map { listOf(tab.name, it.id.toString()) + it.destination.save() }
            }

    companion object {
        private const val ENTRY = 2

        /** @return null if any of it can't be read, such as after an update */
        fun restore(start: TubikTab, saved: List<List<String>>): NavState? {
            val selected = tabOf(saved.firstOrNull().orEmpty())
            val entries = saved.drop(1).map(::entryOf)
            val known = entries.filterNotNull()
            val ids = known.map { it.second.id }.toSet()
            val stacks = known.groupBy({ it.first }, { it.second })
            val isReadable = known.size == entries.size && ids.size == entries.size
            if (selected == null || selected !in stacks || !isReadable) return null
            // a tab must be what Back leads to, even if another one is now the first
            val root = NavEntry(ids.max() + 1, start.root)
            return NavState(selected, mapOf(start to listOf(root)) + stacks, root.id + 1)
        }

        private fun tabOf(line: List<String>) =
            TubikTab.entries.find { it.name == line.firstOrNull() }

        private fun entryOf(line: List<String>): Pair<TubikTab, NavEntry>? {
            val tab = tabOf(line)
            val id = line.getOrNull(1)?.toIntOrNull()
            val destination = restoreDestination(line.drop(ENTRY))
            return if (tab == null || id == null || destination == null) null
            else tab to NavEntry(id, destination)
        }
    }
}
