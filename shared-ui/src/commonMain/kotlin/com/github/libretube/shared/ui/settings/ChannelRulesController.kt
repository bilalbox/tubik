package com.github.libretube.shared.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelRuleEntry
import com.github.libretube.util.ChannelRulesSummary
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.PolicyChange
import com.github.libretube.util.buildChannelRulesSummary

/** The per-channel rule sets that never weaken protection, so they need no Parent PIN. */
class ChannelRuleSets(
    val audioOnly: ChannelSettingSet,
    val seriesOnly: ChannelSettingSet,
    val muted: ChannelSettingSet,
)

/** Edits existing Channel Rules. Entries stay listed until [load], so a change can be undone. */
class ChannelRulesController(
    private val accessControl: AccessControl,
    private val pin: ParentPinController,
    private val rules: ChannelRuleSets,
    private val optOuts: () -> Set<String>,
) {
    var summary by mutableStateOf(ChannelRulesSummary(emptyList(), emptyList(), 0))
        private set

    fun load(subscriptions: List<LocalSubscription>) {
        summary =
            buildChannelRulesSummary(
                subscriptions,
                optOuts(),
                rules.audioOnly.channelIds(),
                rules.seriesOnly.channelIds(),
                rules.muted.channelIds(),
            )
    }

    fun setOptOut(entry: ChannelRuleEntry, optOut: Boolean) =
        accessControl.apply(
            PolicyChange.SetChannelMusicRemoval(entry.channelId, enabled = !optOut),
            pin,
        ) {
            update(entry.channelId) { rule -> rule.copy(musicRemovalOptOut = optOut) }
        }

    fun setAudioOnly(entry: ChannelRuleEntry, enabled: Boolean) {
        rules.audioOnly.set(entry.channelId, enabled)
        update(entry.channelId) { it.copy(audioOnlyDefault = enabled) }
    }

    fun setSeriesOnly(entry: ChannelRuleEntry, enabled: Boolean) {
        rules.seriesOnly.set(entry.channelId, enabled)
        update(entry.channelId) { it.copy(seriesOnlyFeedScope = enabled) }
    }

    fun setMuted(entry: ChannelRuleEntry, muted: Boolean) {
        rules.muted.set(entry.channelId, muted)
        update(entry.channelId) { it.copy(notificationsMuted = muted) }
    }

    /** Clears every rule of an unsubscribed channel, which can only tighten protection. */
    fun clear(entry: ChannelRuleEntry) {
        setOptOut(entry, false)
        setAudioOnly(entry, false)
        setSeriesOnly(entry, false)
        setMuted(entry, false)
        summary =
            summary.copy(
                orphanedWithRules =
                    summary.orphanedWithRules.filterNot {
                        it.channelId == entry.channelId
                    },
            )
    }

    private fun update(id: String, change: (ChannelRuleEntry) -> ChannelRuleEntry) {
        fun List<ChannelRuleEntry>.changed() = map { entry ->
            if (entry.channelId == id) change(entry) else entry
        }
        val subscribed = summary.subscribedWithRules.changed()
        val orphaned = summary.orphanedWithRules.changed()
        summary =
            ChannelRulesSummary(
                subscribed,
                orphaned,
                (subscribed + orphaned).count { it.musicRemovalOptOut },
            )
    }
}
