package com.github.libretube.shared.ui.navigation

/**
 * The tabs the user chose. They are stored as positions in [TubikTab], hidden ones with a minus
 * sign, so the order of [TubikTab] must never change.
 *
 * @property start may be hidden, and then no tab is selected
 */
data class TabSettings(val visible: List<TubikTab>, val start: TubikTab) {
    companion object {
        private val Default = TubikTab.entries - TubikTab.DOWNLOADS

        /** @param start null or any other number if the user didn't choose it */
        fun of(order: String, start: Int?): TabSettings {
            val visible = parse(order) ?: Default
            val first = visible.firstOrNull() ?: TubikTab.SEARCH
            return TabSettings(visible, TubikTab.entries.getOrNull(start ?: -1) ?: first)
        }

        private fun parse(order: String): List<TubikTab>? {
            val items = order.split(",")
            val tabs = items.map {
                TubikTab.entries.getOrNull(it.removePrefix("-").toIntOrNull() ?: -1)
            }
            if (tabs.toSet() != TubikTab.entries.toSet() || tabs.size != TubikTab.entries.size) {
                return null
            }
            return tabs.filterNotNull().filterIndexed { index, _ -> !items[index].startsWith("-") }
        }
    }
}
