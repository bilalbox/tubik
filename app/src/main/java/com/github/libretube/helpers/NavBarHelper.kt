package com.github.libretube.helpers

import android.content.Context
import android.util.Log
import android.view.MenuInflater
import android.view.MenuItem
import android.widget.PopupMenu
import androidx.core.view.get
import androidx.core.view.iterator
import androidx.core.view.size
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.navigation.TabSettings
import com.github.libretube.ui.dialogs.NavBarItem

object NavBarHelper {

    private const val SEPARATOR = ","

    /** What the user chose in the settings. */
    fun tabs(): TabSettings =
        TabSettings.of(
            PreferenceHelper.getString(PreferenceKeys.NAVBAR_ITEMS, ""),
            PreferenceHelper.getInt(PreferenceKeys.START_FRAGMENT, Int.MAX_VALUE),
        )

    // contains "-" -> invisible menu item, else -> visible menu item
    fun getNavBarItemPreference(context: Context): List<Pair<Int, Boolean>> {
        val prefItems =
            try {
                getNavBarPrefs()
            } catch (e: Exception) {
                Log.e("fail to parse nav items", e.toString())
                return getDefaultNavBarItems(context).map { it.itemId to it.isVisible }
            }
        val p = PopupMenu(context, null)
        MenuInflater(context).inflate(R.menu.bottom_menu, p.menu)

        if (prefItems.size == p.menu.size) {
            return prefItems.map {
                val menuItemId = p.menu[it.replace("-", "").toInt()].itemId
                val isVisible = !it.contains("-")
                menuItemId to isVisible
            }
        }
        return getDefaultNavBarItems(context).map { it.itemId to it.isVisible }
    }

    private fun getDefaultNavBarItems(context: Context): List<MenuItem> {
        val p = PopupMenu(context, null)
        MenuInflater(context).inflate(R.menu.bottom_menu, p.menu)
        return p.menu.iterator().asSequence().toList()
    }

    fun setNavBarItemsPreference(context: Context, items: List<NavBarItem>) {
        val prefString = mutableListOf<String>()
        val defaultNavBarItems = getDefaultNavBarItems(context)
        items.forEach { newItem ->
            val index = defaultNavBarItems.indexOfFirst { newItem.itemId == it.itemId }
            prefString.add(if (newItem.isVisible) index.toString() else "-$index")
        }
        PreferenceHelper.putString(
            PreferenceKeys.NAVBAR_ITEMS,
            prefString.joinToString(SEPARATOR),
        )
    }

    fun getStartFragmentId(context: Context): Int {
        val pref = PreferenceHelper.getInt(PreferenceKeys.START_FRAGMENT, Int.MAX_VALUE)
        val defaultNavItems = getDefaultNavBarItems(context)
        return if (pref == Int.MAX_VALUE || pref !in defaultNavItems.indices) {
            getNavBarItemPreference(context).firstOrNull { (_, isVisible) -> isVisible }?.first
                ?: R.id.searchFragment
        } else {
            defaultNavItems[pref].itemId
        }
    }

    fun setStartFragment(context: Context, itemId: Int) {
        val index = getDefaultNavBarItems(context).indexOfFirst { it.itemId == itemId }
        PreferenceHelper.putInt(PreferenceKeys.START_FRAGMENT, index)
    }

    fun getNavBarItemTitle(context: Context, menuItemId: Int): String? {
        val p = PopupMenu(context, null)
        MenuInflater(context).inflate(R.menu.bottom_menu, p.menu)
        return p.menu.findItem(menuItemId).title?.toString()
    }

    private fun getNavBarPrefs(): List<String> {
        return PreferenceHelper.getString(PreferenceKeys.NAVBAR_ITEMS, "").split(SEPARATOR)
    }
}
