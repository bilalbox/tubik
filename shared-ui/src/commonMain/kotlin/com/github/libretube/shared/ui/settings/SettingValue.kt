package com.github.libretube.shared.ui.settings

import com.github.libretube.data.settings.SettingsStore

/**
 * A stored setting and its default. Each kind keeps the storage type the rest of the app reads: a
 * value written with another type makes `SharedPreferences` throw in the player and workers.
 */
sealed interface SettingValue<T> {
    val key: String
    val default: T

    fun read(store: SettingsStore): T

    fun write(store: SettingsStore, value: T)
}

data class BooleanSetting(override val key: String, override val default: Boolean) :
    SettingValue<Boolean> {
    override fun read(store: SettingsStore) = store.getBoolean(key, default)

    override fun write(store: SettingsStore, value: Boolean) = store.putBoolean(key, value)
}

/** A choice, free text or `HH:mm` time, all stored as plain strings. */
data class StringSetting(override val key: String, override val default: String) :
    SettingValue<String> {
    override fun read(store: SettingsStore) = store.getString(key, default)

    override fun write(store: SettingsStore, value: String) = store.putString(key, value)
}

/** A slider position, stored as a string such as `10.0`. */
data class FloatTextSetting(
    override val key: String,
    override val default: Float,
    val range: ClosedFloatingPointRange<Float>,
    val step: Float,
) : SettingValue<Float> {
    override fun read(store: SettingsStore) =
        (store.getString(key, default.toString()).toFloatOrNull() ?: default).coerceIn(range)

    override fun write(store: SettingsStore, value: Float) =
        store.putString(key, value.coerceIn(range).toString())
}

/** An integer typed by the user, stored as a string. */
data class IntTextSetting(override val key: String, override val default: Int) : SettingValue<Int> {
    override fun read(store: SettingsStore) =
        store.getString(key, default.toString()).toIntOrNull() ?: default

    override fun write(store: SettingsStore, value: Int) = store.putString(key, value.toString())
}

/** An ARGB color, stored as an int. */
data class ColorSetting(override val key: String, override val default: Int) : SettingValue<Int> {
    override fun read(store: SettingsStore) = store.getInt(key, default)

    override fun write(store: SettingsStore, value: Int) = store.putInt(key, value)
}

/** Another switch this setting needs; [whenOn] is false when that switch must be off. */
data class Dependency(val on: BooleanSetting, val whenOn: Boolean = true) {
    fun isMet(store: SettingsStore): Boolean = on.read(store) == whenOn
}
