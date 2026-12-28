package com.github.libretube.domain.update

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.delay

/**
 * When Android and Desktop look for a new release, and whether they offer it:
 * - at every launch, but not again within [MIN_CHECK_GAP] of the last check;
 * - every [CHECK_INTERVAL] after that;
 * - a release that was found is offered again at each launch, until it is installed or dismissed.
 *
 * What a release looks like, and how it is fetched and installed, is up to the platform. [M] is its
 * manifest.
 *
 * @param newer reads a manifest given to [recordCheck]; null if it isn't newer than this app.
 * @param versionOf tells releases apart, for dismissing and notifying.
 */
class UpdateRules<M : Any>(
    private val settings: SettingsStore,
    private val newer: (String) -> M?,
    private val versionOf: (M) -> String,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    var autoCheckEnabled: Boolean
        get() = settings.getBoolean(PreferenceKeys.AUTO_UPDATE_CHECK_ENABLED, true)
        set(value) = settings.putBoolean(PreferenceKeys.AUTO_UPDATE_CHECK_ENABLED, value)

    /** When a check last succeeded, or 0. */
    val lastCheckMillis: Long
        get() = settings.getLong(PreferenceKeys.LAST_UPDATE_CHECK_TIMESTAMP, 0L)

    /** The manifest that the last check kept. */
    val cachedManifest: String?
        get() =
            settings.getString(PreferenceKeys.CACHED_UPDATE_MANIFEST, "").takeIf {
                it.isNotBlank()
            }

    /** Whether to check now without being asked to. */
    fun isCheckDue(): Boolean {
        // A check from the future means that the clock was set back, so it says nothing.
        val sinceLast = clockMillis() - lastCheckMillis
        return autoCheckEnabled && sinceLast !in 0L until MIN_CHECK_GAP.inWholeMilliseconds
    }

    /** Call after each check that succeeded; [manifest] is null if there is nothing to install. */
    fun recordCheck(manifest: String?) {
        settings.putLong(PreferenceKeys.LAST_UPDATE_CHECK_TIMESTAMP, clockMillis())
        if (manifest == null) forgetManifest()
        else settings.putString(PreferenceKeys.CACHED_UPDATE_MANIFEST, manifest)
    }

    fun forgetManifest() = settings.remove(PreferenceKeys.CACHED_UPDATE_MANIFEST)

    /** The release to offer without being asked, or null. */
    fun offered(): M? =
        cachedManifest?.let(newer)?.takeUnless {
            settings.getString(PreferenceKeys.DISMISSED_UPDATE_VERSION, "") == versionOf(it)
        }

    /** Stops offering [release]; a later one is offered again. */
    fun dismiss(release: M) =
        settings.putString(PreferenceKeys.DISMISSED_UPDATE_VERSION, versionOf(release))

    /** Whether to post a notification for [release], which happens once for each. */
    fun shouldNotify(release: M): Boolean =
        settings.getBoolean(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, true) &&
            settings.getString(PreferenceKeys.LAST_NOTIFIED_UPDATE_VERSION, "") !=
                versionOf(release)

    fun markNotified(release: M) =
        settings.putString(PreferenceKeys.LAST_NOTIFIED_UPDATE_VERSION, versionOf(release))

    /**
     * Runs while the app is open: calls [offer] with a release that is already known, then again
     * after each [check], which has to call [recordCheck].
     */
    suspend fun watch(
        initialDelay: Duration = Duration.ZERO,
        check: suspend () -> Unit,
        offer: (M) -> Unit,
    ) {
        offered()?.let(offer)
        delay(initialDelay)
        while (true) {
            if (isCheckDue()) {
                check()
                offered()?.let(offer)
            }
            delay(CHECK_INTERVAL)
        }
    }

    companion object {
        val CHECK_INTERVAL = 4.hours

        /** Spares the server when the app is opened a few times in a row. */
        val MIN_CHECK_GAP = 15.minutes
    }
}
