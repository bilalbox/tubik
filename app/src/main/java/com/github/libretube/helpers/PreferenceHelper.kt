package com.github.libretube.helpers

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.AndroidSettingsStore
import com.github.libretube.data.settings.PreferenceMigrations

object PreferenceHelper {
    /** Possible chars to use for the SB User ID */
    private const val USER_ID_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"
    private const val SB_USER_ID_LENGTH = 30

    /** for normal preferences */
    lateinit var settings: SharedPreferences

    /** For sensitive data (like token) */
    private lateinit var authSettings: SharedPreferences

    internal lateinit var settingsStore: AndroidSettingsStore
        private set

    internal lateinit var authStore: AndroidSettingsStore
        private set

    /** set the context that is being used to access the shared preferences */
    fun initialize(context: Context) {
        settings = getDefaultSharedPreferences(context)
        authSettings = getAuthenticationPreferences(context)
        settingsStore = AndroidSettingsStore(settings)
        authStore = AndroidSettingsStore(authSettings)
    }

    /** Migrate preference to a new version. */
    fun migrate() {
        PreferenceMigrations.migrate(settingsStore)
    }

    fun putString(key: String, value: String) {
        settingsStore.putString(key, value)
    }

    fun putBoolean(key: String, value: Boolean) {
        settingsStore.putBoolean(key, value)
    }

    fun putInt(key: String, value: Int) {
        settingsStore.putInt(key, value)
    }

    fun putLong(key: String, value: Long) {
        settingsStore.putLong(key, value)
    }

    fun putStringSet(key: String, value: Set<String>) {
        settingsStore.putStringSet(key, value)
    }

    fun remove(key: String) {
        settingsStore.remove(key)
    }

    fun getString(key: String?, defValue: String): String = settingsStore.getString(key, defValue)

    fun getBoolean(key: String?, defValue: Boolean): Boolean =
        settingsStore.getBoolean(key, defValue)

    fun getInt(key: String?, defValue: Int): Int = settingsStore.getInt(key, defValue)

    fun getLong(key: String?, defValue: Long): Long = settingsStore.getLong(key, defValue)

    fun getStringSet(key: String?, defValue: Set<String>): Set<String> =
        settingsStore.getStringSet(key, defValue)

    fun clearPreferences() {
        settingsStore.clear()
    }

    fun getParentPinHash(): String? = authStore.getStringOrNull(PreferenceKeys.PARENT_PIN_HASH)

    fun setParentPinHash(newValue: String?) {
        authStore.putString(PreferenceKeys.PARENT_PIN_HASH, newValue)
    }

    fun getParentPinSalt(): String? = authStore.getStringOrNull(PreferenceKeys.PARENT_PIN_SALT)

    fun setParentPinSalt(newValue: String?) {
        authStore.putString(PreferenceKeys.PARENT_PIN_SALT, newValue)
    }

    fun getParentPinFailedAttempts(): Int =
        authStore.getInt(PreferenceKeys.PARENT_PIN_FAILED_ATTEMPTS, 0)

    fun setParentPinFailedAttempts(newValue: Int) {
        authStore.putInt(PreferenceKeys.PARENT_PIN_FAILED_ATTEMPTS, newValue)
    }

    fun getParentPinLockedUntil(): Long =
        authStore.getLong(PreferenceKeys.PARENT_PIN_LOCKED_UNTIL, 0L)

    fun setParentPinLockedUntil(newValue: Long) {
        authStore.putLong(PreferenceKeys.PARENT_PIN_LOCKED_UNTIL, newValue)
    }

    fun updateLastFeedWatchedTime(time: Long, seenByUser: Boolean) {
        if (getLastCheckedFeedTime(false) < time) {
            putLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, time)
        }
        if (seenByUser && getLastCheckedFeedTime(true) < time) {
            putLong(PreferenceKeys.LAST_USER_SEEN_FEED_TIME, time)
        }
    }

    fun getLastCheckedFeedTime(seenByUser: Boolean): Long {
        val key =
            if (seenByUser) {
                PreferenceKeys.LAST_USER_SEEN_FEED_TIME
            } else {
                PreferenceKeys.LAST_REFRESHED_FEED_TIME
            }
        return getLong(key, 0)
    }

    fun saveErrorLog(log: String) {
        putString(PreferenceKeys.ERROR_LOG, log)
    }

    fun getErrorLog(): String = getString(PreferenceKeys.ERROR_LOG, "")

    fun getIgnorableNotificationChannels(): List<String> =
        getString(PreferenceKeys.IGNORED_NOTIFICATION_CHANNELS, "").split(",")

    fun isChannelNotificationIgnorable(channelId: String): Boolean =
        getIgnorableNotificationChannels().any { it == channelId }

    fun toggleIgnorableNotificationChannel(channelId: String) {
        val ignorableChannels = getIgnorableNotificationChannels().toMutableList()
        if (ignorableChannels.contains(channelId)) {
            ignorableChannels.remove(channelId)
        } else {
            ignorableChannels.add(channelId)
        }
        putString(PreferenceKeys.IGNORED_NOTIFICATION_CHANNELS, ignorableChannels.joinToString(","))
    }

    fun getSponsorBlockUserID(): String {
        var uuid = getString(PreferenceKeys.SB_USER_ID, "")
        if (uuid.isEmpty()) {
            uuid = (0 until SB_USER_ID_LENGTH).map { USER_ID_CHARS.random() }.joinToString("")
            putString(PreferenceKeys.SB_USER_ID, uuid)
        }
        return uuid
    }

    internal fun remapNavBarIndexWithoutHomeAndTrends(oldIndex: Int): Int? =
        PreferenceMigrations.remapNavBarIndexWithoutHomeAndTrends(oldIndex)

    internal fun remapNavBarItemsWithoutHomeAndTrends(navBarItems: String): String =
        PreferenceMigrations.remapNavBarItemsWithoutHomeAndTrends(navBarItems)

    private fun getDefaultSharedPreferences(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context)

    private fun getAuthenticationPreferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PreferenceKeys.AUTH_PREF_FILE, Context.MODE_PRIVATE)
}
