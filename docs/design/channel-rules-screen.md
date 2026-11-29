# Channel rules screen

Status: approved. Plan 026 builds the screen in `:shared-ui`.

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
| Muted notifications | `ChannelSettingSet.mutedNotifications.set(...)` | No |

- Never write `musicRemovalDisabledChannels` directly: that skips the PIN and the revision that live playback observes.
- The **Channel Opt-Out** switch changes only in `onApplied`; on cancel it stays as it was.
- Undoing the removal of a **Channel Opt-Out** adds one, so it goes through the same PIN check.
- Global **Music Removal** off: show "Music Removal is off for all channels"; opt-outs stay editable.

## Decisions (2026-11-30)

1. **Unsubscribing** drops the **Channel Opt-Out** and keeps the other rules, listed under "Unsubscribed channels" with one-tap "Clear rules". Done in `LocalUserDataRepository.unsubscribe`. Undoing an unsubscribe does not restore the opt-out; adding it again needs the **Parent PIN**.
2. **Edit only**: the screen does not add rules to channels without one.

Leftover opt-outs from before this change stay until cleared here. Rules saved under an `@handle` by older versions also stay: moving one to its `UC...` ID could activate an opt-out without the **Parent PIN**.
