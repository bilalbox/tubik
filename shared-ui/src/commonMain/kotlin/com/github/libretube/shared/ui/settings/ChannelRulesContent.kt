package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.audio_only_default
import com.github.libretube.shared.ui.resources.channel_rules_channels
import com.github.libretube.shared.ui.resources.channel_rules_clear
import com.github.libretube.shared.ui.resources.channel_rules_empty
import com.github.libretube.shared.ui.resources.channel_rules_global_off
import com.github.libretube.shared.ui.resources.channel_rules_none
import com.github.libretube.shared.ui.resources.channel_rules_opt_outs
import com.github.libretube.shared.ui.resources.channel_rules_subscribed
import com.github.libretube.shared.ui.resources.channel_rules_unsubscribed
import com.github.libretube.shared.ui.resources.feed_scope_series_only
import com.github.libretube.shared.ui.resources.rule_muted
import com.github.libretube.shared.ui.resources.rule_opt_out
import com.github.libretube.util.ChannelRuleEntry
import com.github.libretube.util.ChannelRulesSummary
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun channelRulesSummaryText(summary: ChannelRulesSummary): String {
    val count = summary.subscribedWithRules.size + summary.orphanedWithRules.size
    val optOuts = summary.optOutCount
    return listOfNotNull(
            pluralStringResource(Res.plurals.channel_rules_opt_outs, optOuts, optOuts).takeIf {
                optOuts > 0
            },
            pluralStringResource(Res.plurals.channel_rules_channels, count, count).takeIf {
                count > 0
            },
        )
        .joinToString(" · ")
        .ifEmpty { stringResource(Res.string.channel_rules_none) }
}

internal fun LazyListScope.channelRules(
    controller: ChannelRulesController,
    musicRemovalEnabled: Boolean,
) {
    val summary = controller.summary
    if (!musicRemovalEnabled) {
        item("global-off") {
            Text(
                stringResource(Res.string.channel_rules_global_off),
                Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
    if (summary.subscribedWithRules.isEmpty() && summary.orphanedWithRules.isEmpty()) {
        item("empty") {
            Text(stringResource(Res.string.channel_rules_empty), Modifier.padding(24.dp))
        }
    }
    if (summary.subscribedWithRules.isNotEmpty()) {
        item(key = "subscribed", contentType = "section") {
            SectionTitle(stringResource(Res.string.channel_rules_subscribed))
        }
        items(
            summary.subscribedWithRules,
            key = { it.channelId },
            contentType = { "channel_rule" },
        ) {
            ChannelRule(it, controller)
        }
    }
    if (summary.orphanedWithRules.isNotEmpty()) {
        item(key = "orphaned", contentType = "section") {
            SectionTitle(stringResource(Res.string.channel_rules_unsubscribed))
        }
        items(
            summary.orphanedWithRules,
            key = { it.channelId },
            contentType = { "channel_rule" },
        ) {
            ChannelRule(it, controller)
        }
    }
}

@Composable
private fun ChannelRule(
    entry: ChannelRuleEntry,
    controller: ChannelRulesController,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val optOut = stringResource(Res.string.rule_opt_out)
    val audio = stringResource(Res.string.audio_only_default)
    val series = stringResource(Res.string.feed_scope_series_only)
    val muted = stringResource(Res.string.rule_muted)
    val active =
        listOfNotNull(
            optOut.takeIf { entry.musicRemovalOptOut },
            audio.takeIf { entry.audioOnlyDefault },
            series.takeIf { entry.seriesOnlyFeedScope },
            muted.takeIf { entry.notificationsMuted },
        )
    Column(modifier) {
        ClickableRow(
            entry.channelName?.takeIf { it.isNotBlank() } ?: entry.channelId,
            active.joinToString(" · "),
            { expanded = !expanded },
        )
        if (expanded) {
            Column(Modifier.padding(start = 16.dp)) {
                ToggleRow(
                    optOut,
                    null,
                    entry.musicRemovalOptOut,
                    { controller.setOptOut(entry, it) },
                )
                ToggleRow(
                    audio,
                    null,
                    entry.audioOnlyDefault,
                    { controller.setAudioOnly(entry, it) },
                )
                ToggleRow(
                    series,
                    null,
                    entry.seriesOnlyFeedScope,
                    { controller.setSeriesOnly(entry, it) },
                )
                ToggleRow(
                    muted,
                    null,
                    entry.notificationsMuted,
                    { controller.setMuted(entry, it) },
                )
                if (!entry.isSubscribed) {
                    TextButton(
                        { controller.clear(entry) },
                        Modifier.padding(horizontal = 12.dp),
                    ) {
                        Text(stringResource(Res.string.channel_rules_clear))
                    }
                }
            }
        }
    }
}
