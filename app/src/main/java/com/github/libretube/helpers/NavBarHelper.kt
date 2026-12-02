package com.github.libretube.helpers

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.navigation.TabSettings

/** What the user chose in the settings about the tabs. */
object NavBarHelper {
    fun tabs(): TabSettings =
        TabSettings.of(
            PreferenceHelper.getString(PreferenceKeys.NAVBAR_ITEMS, ""),
            PreferenceHelper.getInt(PreferenceKeys.START_FRAGMENT, Int.MAX_VALUE),
        )

    fun save(tabs: TabSettings) {
        PreferenceHelper.putString(PreferenceKeys.NAVBAR_ITEMS, tabs.order)
        PreferenceHelper.putInt(PreferenceKeys.START_FRAGMENT, tabs.start.ordinal)
    }
}
