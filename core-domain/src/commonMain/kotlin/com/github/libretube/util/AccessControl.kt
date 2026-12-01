package com.github.libretube.util

import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.pin.ParentPinStore
import com.github.libretube.data.pin.PinCredentialStorage
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.db.obj.Series
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.extensions.toID
import com.github.libretube.repo.UserDataRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Canonical channel ID normalization shared across Access Control and playback state. */
fun normalizeChannelId(primary: String?, fallback: String? = null): String? {
    val first = primary?.takeIf { it.isNotBlank() }?.toID()?.takeIf { it.isNotBlank() }
    return first ?: fallback?.takeIf { it.isNotBlank() }?.toID()?.takeIf { it.isNotBlank() }
}

/** Persistence port for Parent PIN, Allowlist, Music Removal, Channel Opt-Out, and Screen Pin. */
interface AccessControlStorage {
    var pinHash: String?
    var pinSalt: String?
    var failedPinAttempts: Int
    var pinLockedUntilEpochMillis: Long
    var allowlistEnabled: Boolean
    var musicRemovalEnabled: Boolean
    var musicRemovalDisabledChannels: Set<String>
    var screenPinEnabled: Boolean
    var settingsPinLockEnabled: Boolean
}

class InMemoryAccessControlStorage(
    override var pinHash: String? = null,
    override var pinSalt: String? = null,
    override var failedPinAttempts: Int = 0,
    override var pinLockedUntilEpochMillis: Long = 0L,
    override var allowlistEnabled: Boolean = false,
    override var musicRemovalEnabled: Boolean = true,
    override var musicRemovalDisabledChannels: Set<String> = emptySet(),
    override var screenPinEnabled: Boolean = false,
    override var settingsPinLockEnabled: Boolean = false,
) : AccessControlStorage

/** Result of a Parent PIN verification attempt, including exponential backoff lockouts. */
typealias PinVerificationResult = com.github.libretube.data.pin.PinVerificationResult

/** UI prompt adapter for verifying the Parent PIN before protected actions or weakening changes. */
fun interface PinPromptAdapter {
    fun requestPinVerification(onVerified: () -> Unit, onCancelled: () -> Unit)
}

/** External actions gated by Parent PIN that are executed outside [AccessControl]. */
sealed interface ProtectedAction {
    data object OpenSettings : ProtectedAction

    data class ChangeSubscription(val subscribe: Boolean) : ProtectedAction

    data object BackupOrRestore : ProtectedAction

    /** Resetting wipes the Allowlist and every other safety switch. */
    data object ResetSettings : ProtectedAction

    /** Leaving the app, e.g. for a website. Impossible without a PIN while the Allowlist is on. */
    data object OpenExternalLink : ProtectedAction
}

/** Policy mutations owned atomically (Parent PIN check + persistence) by [AccessControl]. */
sealed interface PolicyChange {
    data class SetAllowlist(val enabled: Boolean) : PolicyChange

    data class SetMusicRemoval(val enabled: Boolean) : PolicyChange

    data class SetChannelMusicRemoval(val channelIdOrUrl: String, val enabled: Boolean) :
        PolicyChange

    data class SetScreenPin(val enabled: Boolean) : PolicyChange

    data class SetSettingsPinLock(val enabled: Boolean) : PolicyChange
}

/** Point-in-time view of Access Control flags and derived UI capability rules. */
data class AccessPolicy(
    val isPinSet: Boolean,
    val allowlistEnabled: Boolean,
    val musicRemovalEnabled: Boolean,
    val screenPinEnabled: Boolean,
    val settingsPinLockEnabled: Boolean,
) {
    val canModifySubscriptions: Boolean
        get() = !allowlistEnabled

    val canViewComments: Boolean
        get() = !allowlistEnabled

    val shouldHideMusicSearchChips: Boolean
        get() = allowlistEnabled || musicRemovalEnabled

    fun canViewRelatedStreams(relatedStreamsEnabled: Boolean): Boolean =
        relatedStreamsEnabled && !allowlistEnabled

    fun areSearchSuggestionsEnabled(searchSuggestionsEnabled: Boolean): Boolean =
        searchSuggestionsEnabled || allowlistEnabled
}

/** Immutable point-in-time snapshot of Allowlist enforcement state and Allowed Channel IDs. */
data class AllowedSnapshot(
    val allowlistEnabled: Boolean,
    val allowedChannelIds: Set<String> = emptySet(),
) {
    private val normalizedAllowedIds: Set<String> =
        allowedChannelIds.mapNotNullTo(mutableSetOf()) { normalizeChannelId(it) }

    fun isChannelAllowed(channelIdOrUrl: String?): Boolean {
        if (!allowlistEnabled) return true
        val normalizedId = normalizeChannelId(channelIdOrUrl)
        return normalizedId != null && normalizedId in normalizedAllowedIds
    }

    fun isStreamItemAllowed(item: StreamItem): Boolean =
        isTypedItemAllowed(item.type, item.url, item.uploaderUrl)

    fun isContentItemAllowed(item: ContentItem): Boolean =
        isTypedItemAllowed(item.type, item.url, item.uploaderUrl)

    private fun isTypedItemAllowed(type: String?, url: String?, uploaderUrl: String?): Boolean {
        val channelIdOrUrl = if (type == StreamItem.TYPE_CHANNEL) url else uploaderUrl
        return isChannelAllowed(channelIdOrUrl)
    }

    fun filterStreamItems(items: List<StreamItem>): List<StreamItem> =
        if (!allowlistEnabled) items else items.filter(::isStreamItemAllowed)

    fun filterPlaylist(playlist: Playlist): Playlist =
        if (!allowlistEnabled) {
            playlist
        } else {
            playlist.copy(relatedStreams = filterStreamItems(playlist.relatedStreams))
        }

    fun filterWatchHistoryEntries(entries: List<WatchHistoryEntry>): List<WatchHistoryEntry> =
        filterWhenEnabled(entries) { it.video.uploaderUrl }

    fun filterLocalPlaylistItems(items: List<LocalPlaylistItem>): List<LocalPlaylistItem> =
        filterWhenEnabled(items) { it.uploaderUrl }

    fun filterSeries(bookmarks: List<Series>): List<Series> =
        filterWhenEnabled(bookmarks) { it.uploaderUrl }

    fun filterDownloads(downloads: List<DownloadWithItems>): List<DownloadWithItems> =
        filterWhenEnabled(downloads) { it.download.uploaderUrl }

    private inline fun <T> filterWhenEnabled(
        items: List<T>,
        channelSelector: (T) -> String?,
    ): List<T> =
        if (!allowlistEnabled) items else items.filter { isChannelAllowed(channelSelector(it)) }
}

/**
 * Unified Access Control module owning Parent PIN verification, Allowlist & Allowed Channel
 * snapshots, Music Removal switch & Channel Opt-Out state, and Screen Pin policy.
 */
class AccessControl(
    private val storage: AccessControlStorage,
    private val getAllowedChannelIds: suspend () -> Set<String> = {
        UserDataRepository.instance.getSubscriptionChannelIds().toSet()
    },
    private val getAllowedSubscriptions: suspend () -> List<Subscription> = {
        runCatching { UserDataRepository.instance.getSubscriptions() }.getOrDefault(emptyList())
    },
    clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val pinStore =
        ParentPinStore(
            storage =
                object : PinCredentialStorage {
                    override var pinHash: String?
                        get() = storage.pinHash
                        set(value) {
                            storage.pinHash = value
                        }

                    override var pinSalt: String?
                        get() = storage.pinSalt
                        set(value) {
                            storage.pinSalt = value
                        }

                    override var failedPinAttempts: Int
                        get() = storage.failedPinAttempts
                        set(value) {
                            storage.failedPinAttempts = value
                        }

                    override var pinLockedUntilEpochMillis: Long
                        get() = storage.pinLockedUntilEpochMillis
                        set(value) {
                            storage.pinLockedUntilEpochMillis = value
                        }
                },
            clockMillis = clockMillis,
        )
    private val _musicRemovalRevision = MutableStateFlow(0L)
    val musicRemovalRevision: StateFlow<Long> = _musicRemovalRevision

    val policy: AccessPolicy
        get() {
            val pinSet = pinStore.isPinSet
            return AccessPolicy(
                isPinSet = pinSet,
                allowlistEnabled = storage.allowlistEnabled,
                musicRemovalEnabled = storage.musicRemovalEnabled,
                screenPinEnabled = storage.screenPinEnabled,
                settingsPinLockEnabled = pinSet && storage.settingsPinLockEnabled,
            )
        }

    /** Gates an external [action] behind Parent PIN when required. */
    fun authorize(
        action: ProtectedAction,
        prompt: PinPromptAdapter,
        onCancelled: () -> Unit = {},
        onAuthorized: () -> Unit,
    ) {
        val current = policy
        val requiresPin =
            when (action) {
                ProtectedAction.OpenExternalLink -> current.allowlistEnabled
                ProtectedAction.OpenSettings -> current.settingsPinLockEnabled
                is ProtectedAction.ChangeSubscription -> !action.subscribe && current.isPinSet
                ProtectedAction.BackupOrRestore,
                ProtectedAction.ResetSettings -> current.isPinSet
            }
        val isImpossible =
            action == ProtectedAction.OpenExternalLink && requiresPin && !current.isPinSet
        if (isImpossible) {
            onCancelled()
        } else if (requiresPin) {
            prompt.requestPinVerification(onVerified = onAuthorized, onCancelled = onCancelled)
        } else {
            onAuthorized()
        }
    }

    /**
     * Atomically verifies Parent PIN (whenever [change] weakens protection) and persists the
     * mutation to storage, reporting the updated [AccessPolicy] to [onApplied].
     */
    fun apply(
        change: PolicyChange,
        prompt: PinPromptAdapter,
        onCancelled: () -> Unit = {},
        onApplied: (AccessPolicy) -> Unit = {},
    ) {
        val pinSet = policy.isPinSet
        val requiresPin =
            when (change) {
                is PolicyChange.SetAllowlist -> !change.enabled && pinSet
                is PolicyChange.SetMusicRemoval -> !change.enabled && pinSet
                is PolicyChange.SetChannelMusicRemoval -> !change.enabled && pinSet
                is PolicyChange.SetScreenPin -> !change.enabled && pinSet
                is PolicyChange.SetSettingsPinLock -> !change.enabled && pinSet
            }
        val commit = {
            applyMutation(change)
            onApplied(policy)
        }
        if (requiresPin) {
            prompt.requestPinVerification(onVerified = commit, onCancelled = onCancelled)
        } else {
            commit()
        }
    }

    /** Resolves a fresh Allowlist snapshot from current subscriptions. */
    suspend fun snapshot(): AllowedSnapshot {
        if (!storage.allowlistEnabled) {
            return AllowedSnapshot(allowlistEnabled = false)
        }
        val channelIds =
            try {
                getAllowedChannelIds()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                getAllowedSubscriptions().mapNotNullTo(mutableSetOf()) { sub ->
                    normalizeChannelId(sub.url)
                }
            }
        return AllowedSnapshot(allowlistEnabled = true, allowedChannelIds = channelIds)
    }

    fun isMusicRemovalDisabledForChannel(channelIdOrUrl: String?): Boolean {
        val normalized = normalizeChannelId(channelIdOrUrl)
        return normalized != null && normalized in storage.musicRemovalDisabledChannels
    }

    fun isMusicRemovalEnabledForChannel(channelIdOrUrl: String?): Boolean {
        val normalized = normalizeChannelId(channelIdOrUrl)
        return storage.musicRemovalEnabled &&
            (normalized == null || normalized !in storage.musicRemovalDisabledChannels)
    }

    fun setPin(pin: String): Boolean = pinStore.setPin(pin)

    fun verifyPin(pin: String): PinVerificationResult = pinStore.verifyPin(pin)

    fun checkPin(pin: String): Boolean = pinStore.checkPin(pin)

    fun changePin(currentPin: String, newPin: String): Boolean =
        pinStore.changePin(currentPin, newPin)

    /**
     * Drops the Channel Opt-Out of a channel being unsubscribed, so re-adding it (which needs no
     * Parent PIN) starts with Music Removal on. Only tightens protection, so it needs no PIN.
     */
    fun clearChannelOptOut(channelIdOrUrl: String) {
        if (isMusicRemovalDisabledForChannel(channelIdOrUrl)) {
            applyMutation(PolicyChange.SetChannelMusicRemoval(channelIdOrUrl, enabled = true))
        }
    }

    // Unsubscribing mutates off the main thread; a lost update could revive an opt-out.
    @Synchronized
    private fun applyMutation(change: PolicyChange) {
        when (change) {
            is PolicyChange.SetAllowlist -> storage.allowlistEnabled = change.enabled
            is PolicyChange.SetMusicRemoval -> {
                storage.musicRemovalEnabled = change.enabled
                _musicRemovalRevision.value++
            }
            is PolicyChange.SetChannelMusicRemoval -> {
                val normalized = normalizeChannelId(change.channelIdOrUrl) ?: return
                val updated = storage.musicRemovalDisabledChannels.toMutableSet()
                if (change.enabled) updated.remove(normalized) else updated.add(normalized)
                storage.musicRemovalDisabledChannels = updated
                _musicRemovalRevision.value++
            }
            is PolicyChange.SetScreenPin -> storage.screenPinEnabled = change.enabled
            is PolicyChange.SetSettingsPinLock -> storage.settingsPinLockEnabled = change.enabled
        }
    }

    companion object {
        val instance: AccessControl by lazy { AccessControl(SettingsAccessControlStorage()) }
    }
}

class SettingsAccessControlStorage(
    private val settings: () -> SettingsStore = { DomainRuntime.settings() },
    private val authSettings: () -> SettingsStore = { DomainRuntime.authSettings() },
) : AccessControlStorage {
    override var pinHash: String?
        get() = authSettings().getStringOrNull(PreferenceKeys.PARENT_PIN_HASH)
        set(value) = authSettings().putString(PreferenceKeys.PARENT_PIN_HASH, value)

    override var pinSalt: String?
        get() = authSettings().getStringOrNull(PreferenceKeys.PARENT_PIN_SALT)
        set(value) = authSettings().putString(PreferenceKeys.PARENT_PIN_SALT, value)

    override var failedPinAttempts: Int
        get() = authSettings().getInt(PreferenceKeys.PARENT_PIN_FAILED_ATTEMPTS, 0)
        set(value) = authSettings().putInt(PreferenceKeys.PARENT_PIN_FAILED_ATTEMPTS, value)

    override var pinLockedUntilEpochMillis: Long
        get() = authSettings().getLong(PreferenceKeys.PARENT_PIN_LOCKED_UNTIL, 0L)
        set(value) = authSettings().putLong(PreferenceKeys.PARENT_PIN_LOCKED_UNTIL, value)

    override var allowlistEnabled: Boolean
        get() = settings().getBoolean(PreferenceKeys.ALLOWLIST_ENABLED, false)
        set(value) = settings().putBoolean(PreferenceKeys.ALLOWLIST_ENABLED, value)

    override var musicRemovalEnabled: Boolean
        get() = settings().getBoolean(PreferenceKeys.MUSIC_REMOVAL_ENABLED, true)
        set(value) = settings().putBoolean(PreferenceKeys.MUSIC_REMOVAL_ENABLED, value)

    override var musicRemovalDisabledChannels: Set<String>
        get() =
            settings()
                .getString(PreferenceKeys.MUSIC_REMOVAL_DISABLED_CHANNELS, "")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        set(value) =
            settings()
                .putString(
                    PreferenceKeys.MUSIC_REMOVAL_DISABLED_CHANNELS,
                    value.map { it.trim() }.filter { it.isNotEmpty() }.sorted().joinToString(","),
                )

    override var screenPinEnabled: Boolean
        get() = settings().getBoolean(PreferenceKeys.SCREEN_PIN_ENABLED, false)
        set(value) = settings().putBoolean(PreferenceKeys.SCREEN_PIN_ENABLED, value)

    override var settingsPinLockEnabled: Boolean
        get() = settings().getBoolean(PreferenceKeys.SETTINGS_PIN_LOCK_ENABLED, false)
        set(value) = settings().putBoolean(PreferenceKeys.SETTINGS_PIN_LOCK_ENABLED, value)
}
