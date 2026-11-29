# Channel rules screen

Status: proposed, awaiting maintainer review. Plan 026 builds the screen in `:shared-ui`.

## Purpose

Per-channel rules live in four preference sets and can only be seen one channel at a time. This screen lists every channel with a rule, so a parent can audit each **Channel Opt-Out** in one place. Data comes from `buildChannelRulesSummary` in `:core-domain`.

## Entry point

A "Channel rules" row in the Tubik category of Settings, after **Music Removal**.

- Summary: non-zero counts only, e.g. `2 Music Removal opt-outs · 3 audio-only`; otherwise `No channel rules`. Counts use plural resources.
- `optOutCount` includes unsubscribed channels: a leftover **Channel Opt-Out** still bypasses **Music Removal**.
- The row follows Lock Settings like the rest of Settings. Viewing needs no additional **Parent PIN**.

## Layout

1. **Subscribed channels**: avatar, name (channel ID if unknown) and chips for active rules. **Channel Opt-Out** rows sort first and carry a text label, never color alone.
2. **Unsubscribed channels**: collapsed by default, unless it contains a **Channel Opt-Out**.
3. Empty state: explains that rules are set from a channel's page.

Tapping a row expands its toggles. A row whose last rule is turned off stays until the screen is left, so the change can be undone.

## Toggles and the Parent PIN

| Rule | Write path | **Parent PIN** |
|---|---|---|
| **Channel Opt-Out** | `AccessControl.apply(PolicyChange.SetChannelMusicRemoval(id, enabled), ...)` | To add an opt-out (`enabled = false`) when a PIN is set; removing one needs none |
| **Play as audio by default** | `ChannelSettingSet.audioOnlyDefault.set(...)` | No |
| **Feed Scope** | `ChannelSettingSet.seriesOnlyFeedScope.set(...)` | No |
| Muted notifications | Needs a shared set-style writer (below) | No |

- Never write `musicRemovalDisabledChannels` directly: that skips the PIN and the revision that live playback observes.
- The **Channel Opt-Out** switch changes only in `onApplied`; on cancel it stays as it was.
- Undoing the removal of a **Channel Opt-Out** adds one, so it goes through the same PIN check.
- Global **Music Removal** off: show "Music Removal is off for all channels"; opt-outs stay editable.

## Work needed before the screen

- Muted notifications only have `PreferenceHelper.toggleIgnorableNotificationChannel` in `:app`, which compares raw IDs. Move it to `:core-domain` as a `ChannelSettingSet` so `NotificationWorker`, the bell and this screen agree.
- Normalization strips URL prefixes only. An `@handle` is not resolved to its `UC...` ID, so a rule stored under a handle shows as unsubscribed.

## Open decisions

1. **Orphaned rules**
   - A (recommended): keep them, list them under "Unsubscribed channels" with one-tap "Clear rules". Nothing is lost if a channel is re-added, and the parent sees what remains. Clearing only tightens **Music Removal**, so it needs no PIN.
   - B: prune on unsubscribe. Simpler, but re-adding a channel silently loses its settings.
   - Consequence of A: with the **Allowlist** on, unsubscribing hides the channel, but re-adding it needs no PIN and revives its **Channel Opt-Out**.
2. **Variant of A**: on unsubscribe, drop only the **Channel Opt-Out** and keep the harmless rules. This closes that revival path.
3. **Adding rules here**: this spec only edits channels that already have a rule. Should a parent be able to pick any subscription?
