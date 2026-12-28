package com.github.libretube.util

import android.content.Context
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.NetworkHelper
import com.github.libretube.helpers.value

object DataSaverMode {
    fun isEnabled(context: Context): Boolean {
        val pref = AppSettings.DataSaver.value
        return when (pref) {
            "enabled" -> true
            "disabled" -> false
            "metered" -> NetworkHelper.isNetworkMetered(context)
            else -> throw IllegalArgumentException()
        }
    }
}
