package com.github.libretube.util

import com.github.libretube.db.obj.LocalSubscription

/** Per-channel overrides of one channel, with display details when it is subscribed. */
data class ChannelRuleEntry(
    val channelId: String,
    val channelName: String?,
    val uploaderAvatar: String?,
    val isSubscribed: Boolean,
    val musicRemovalOptOut: Boolean,
    val audioOnlyDefault: Boolean,
    val seriesOnlyFeedScope: Boolean,
    val notificationsMuted: Boolean,
)

/**
 * Every channel with at least one rule. [optOutCount] includes unsubscribed channels, because a
 * leftover Channel Opt-Out still bypasses Music Removal.
 */
data class ChannelRulesSummary(
    val subscribedWithRules: List<ChannelRuleEntry>,
    val orphanedWithRules: List<ChannelRuleEntry>,
    val optOutCount: Int,
)

/**
 * Joins the per-channel rule sets with [subscriptions]. IDs use the same normalization as Access
 * Control, so each entry matches what playback enforces; blank IDs are ignored.
 */
fun buildChannelRulesSummary(
    subscriptions: List<LocalSubscription>,
    musicRemovalDisabledChannels: Set<String>,
    audioOnlyChannels: Set<String>,
    seriesOnlyChannels: Set<String>,
    mutedNotificationChannels: Set<String>,
): ChannelRulesSummary {
    val optOut = musicRemovalDisabledChannels.normalized()
    val audioOnly = audioOnlyChannels.normalized()
    val seriesOnly = seriesOnlyChannels.normalized()
    val muted = mutedNotificationChannels.normalized()
    val subscriptionsById = subscriptions.associateBy { normalizeChannelId(it.channelId) }

    val entries =
        (optOut + audioOnly + seriesOnly + muted)
            .map { id ->
                val subscription = subscriptionsById[id]
                ChannelRuleEntry(
                    channelId = id,
                    channelName = subscription?.name,
                    uploaderAvatar = subscription?.avatar,
                    isSubscribed = subscription != null,
                    musicRemovalOptOut = id in optOut,
                    audioOnlyDefault = id in audioOnly,
                    seriesOnlyFeedScope = id in seriesOnly,
                    notificationsMuted = id in muted,
                )
            }
            .sortedWith(
                compareByDescending(ChannelRuleEntry::musicRemovalOptOut)
                    .thenBy(String.CASE_INSENSITIVE_ORDER) {
                        it.channelName?.takeIf(String::isNotBlank) ?: it.channelId
                    }
                    .thenBy(ChannelRuleEntry::channelId),
            )
    val (subscribed, orphaned) = entries.partition { it.isSubscribed }
    return ChannelRulesSummary(subscribed, orphaned, optOut.size)
}

private fun Set<String>.normalized(): Set<String> =
    mapNotNullTo(mutableSetOf()) {
        normalizeChannelId(it.trim())
    }
