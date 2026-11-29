package com.github.libretube.data.settings

/**
 * Cross-platform key-value settings store replacing direct Android
 * [android.content.SharedPreferences] usage in shared data logic.
 */
@Suppress("TooManyFunctions") // Unified typed key-value storage contract
interface SettingsStore {
    fun putString(key: String, value: String?)

    fun putBoolean(key: String, value: Boolean)

    fun putInt(key: String, value: Int)

    fun putLong(key: String, value: Long)

    fun putFloat(key: String, value: Float)

    fun putStringSet(key: String, value: Set<String>)

    fun remove(key: String)

    fun clear()

    fun getString(key: String?, defValue: String): String

    fun getStringOrNull(key: String?): String?

    fun getBoolean(key: String?, defValue: Boolean): Boolean

    fun getInt(key: String?, defValue: Int): Int

    fun getLong(key: String?, defValue: Long): Long

    fun getFloat(key: String?, defValue: Float): Float

    fun getStringSet(key: String?, defValue: Set<String>): Set<String>

    fun getAll(): Map<String, Any?>

    fun putAll(entries: Map<String, Any?>, clearFirst: Boolean = false)
}

@Suppress("TooManyFunctions") // Mirrors SettingsStore contract for in-memory tests
class InMemorySettingsStore(
    initial: Map<String, Any?> = emptyMap(),
) : SettingsStore {
    private val map = initial.toMutableMap()

    override fun putString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }

    override fun putBoolean(key: String, value: Boolean) {
        map[key] = value
    }

    override fun putInt(key: String, value: Int) {
        map[key] = value
    }

    override fun putLong(key: String, value: Long) {
        map[key] = value
    }

    override fun putFloat(key: String, value: Float) {
        map[key] = value
    }

    override fun putStringSet(key: String, value: Set<String>) {
        map[key] = value.toSet()
    }

    override fun remove(key: String) {
        map.remove(key)
    }

    override fun clear() {
        map.clear()
    }

    override fun getString(key: String?, defValue: String): String =
        (key?.let { map[it] } as? String) ?: defValue

    override fun getStringOrNull(key: String?): String? = key?.let { map[it] } as? String

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (key?.let { map[it] } as? Boolean) ?: defValue

    override fun getInt(key: String?, defValue: Int): Int =
        when (val v = key?.let { map[it] }) {
            is Int -> v
            is Long -> v.toInt()
            else -> defValue
        }

    override fun getLong(key: String?, defValue: Long): Long =
        when (val v = key?.let { map[it] }) {
            is Long -> v
            is Int -> v.toLong()
            else -> defValue
        }

    override fun getFloat(key: String?, defValue: Float): Float =
        when (val v = key?.let { map[it] }) {
            is Float -> v
            is Double -> v.toFloat()
            else -> defValue
        }

    override fun getStringSet(key: String?, defValue: Set<String>): Set<String> {
        val raw = key?.let { map[it] } as? Set<*> ?: return defValue
        return raw.mapNotNullTo(mutableSetOf()) { it as? String }
    }

    override fun getAll(): Map<String, Any?> = map.toMap()

    override fun putAll(entries: Map<String, Any?>, clearFirst: Boolean) {
        if (clearFirst) map.clear()
        for ((key, value) in entries) {
            when (value) {
                null -> map.remove(key)
                is Set<*> -> map[key] = value.mapNotNullTo(mutableSetOf()) { it?.toString() }
                else -> map[key] = value
            }
        }
    }
}
