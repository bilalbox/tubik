package com.github.libretube.shared.ui.navigation

/** Whether the user wants to see [tab]. Hidden ones keep their place. */
data class TabChoice(val tab: TubikTab, val isVisible: Boolean)

/**
 * The tabs the user chose. They are stored as positions in [TubikTab], hidden ones with a minus
 * sign, so the order of [TubikTab] must never change.
 *
 * @property start may be hidden, and then no tab is selected
 */
data class TabSettings(val choices: List<TabChoice>, val start: TubikTab) {
    val visible: List<TubikTab>
        get() = choices.filter { it.isVisible }.map { it.tab }

    /** What [of] reads. */
    val order: String
        get() = choices.joinToString(",") { (if (it.isVisible) "" else "-") + it.tab.ordinal }

    companion object {
        private val Default = TubikTab.entries.map { TabChoice(it, it != TubikTab.DOWNLOADS) }

        /** @param start null or any other number if the user didn't choose it */
        fun of(order: String, start: Int?): TabSettings {
            val choices = parse(order) ?: Default
            val first = choices.firstOrNull { it.isVisible }?.tab ?: TubikTab.SEARCH
            return TabSettings(choices, TubikTab.entries.getOrNull(start ?: -1) ?: first)
        }

        private fun parse(order: String): List<TabChoice>? {
            val choices =
                order.split(",").mapNotNull { item ->
                    val index = item.removePrefix("-").toIntOrNull() ?: -1
                    TubikTab.entries.getOrNull(index)?.let {
                        TabChoice(it, isVisible = !item.startsWith("-"))
                    }
                }
            val isWhole = choices.map { it.tab }.toSet() == TubikTab.entries.toSet()
            val hasMore = order.split(",").size != TubikTab.entries.size
            return choices.takeIf { isWhole && !hasMore }
        }
    }
}
