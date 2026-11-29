package com.github.libretube.data.settings

import android.content.SharedPreferences
import androidx.core.content.edit

@Suppress("TooManyFunctions") // Mirrors SettingsStore contract over Android SharedPreferences
class AndroidSettingsStore(
    private val prefs: SharedPreferences,
) : SettingsStore {
    override fun putString(key: String, value: String?) {
        prefs.edit(commit = true) { putString(key, value) }
    }

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit(commit = true) { putBoolean(key, value) }
    }

    override fun putInt(key: String, value: Int) {
        prefs.edit(commit = true) { putInt(key, value) }
    }

    override fun putLong(key: String, value: Long) {
        prefs.edit(commit = true) { putLong(key, value) }
    }

    override fun putFloat(key: String, value: Float) {
        prefs.edit(commit = true) { putFloat(key, value) }
    }

    override fun putStringSet(key: String, value: Set<String>) {
        prefs.edit(commit = true) { putStringSet(key, value) }
    }

    override fun remove(key: String) {
        prefs.edit(commit = true) { remove(key) }
    }

    override fun clear() {
        prefs.edit(commit = true) { clear() }
    }

    override fun getString(key: String?, defValue: String): String =
        prefs.getString(key, defValue) ?: defValue

    override fun getStringOrNull(key: String?): String? = prefs.getString(key, null)

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        prefs.getBoolean(key, defValue)

    override fun getInt(key: String?, defValue: Int): Int = runCatching {
        prefs.getInt(key, defValue)
    }
        .getOrElse { prefs.getLong(key, defValue.toLong()).toInt() }

    override fun getLong(key: String?, defValue: Long): Long = prefs.getLong(key, defValue)

    override fun getFloat(key: String?, defValue: Float): Float = prefs.getFloat(key, defValue)

    override fun getStringSet(key: String?, defValue: Set<String>): Set<String> =
        prefs.getStringSet(key, defValue).orEmpty()

    override fun getAll(): Map<String, Any?> = prefs.all

    override fun putAll(entries: Map<String, Any?>, clearFirst: Boolean) {
        prefs.edit(commit = true) {
            if (clearFirst) clear()
            for ((key, value) in entries) {
                when (value) {
                    null -> remove(key)
                    is Boolean -> putBoolean(key, value)
                    is Float -> putFloat(key, value)
                    is Long -> putLong(key, value)
                    is Int -> putInt(key, value)
                    is String -> putString(key, value)
                    is Set<*> ->
                        putStringSet(key, value.mapNotNullTo(mutableSetOf()) { it?.toString() })
                }
            }
        }
    }
}
