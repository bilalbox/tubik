# Tubik

A YouTube client for children's devices: only subscribed channels are visible when **Allowlist** is on, music is removed from audio as it plays, and the device can be pinned to the app.

## Language

### Access Control

**Allowed Channel**:
A channel the user is subscribed to while the **Allowlist** is on; subscriptions are the single source of truth.
_Avoid_: whitelisted channel, approved channel

**Allowlist**:
A switch that hides all content not from an **Allowed Channel** across every surface. Adding a subscription never needs the **Parent PIN**; removing one does.
_Avoid_: whitelist, filter, fence

**Parent PIN**:
The parent code that gates Settings and any action that could weaken the **Allowlist**, **Music Removal**, or **Screen Pin**.
_Avoid_: password, passcode, lock

**Screen Pin**:
A switch offering one-touch locking of the device to the app via Android's screen pinning.
_Avoid_: kiosk mode, lock mode, app lock

### Music Removal & Playback

**Music Removal**:
A switch that removes music from all playback audio in realtime, keeping speech only in mono and muting on failure. When switched on during playback, only processed speech fades in from silence.
_Avoid_: noise suppression, enhancement, filtering, vocal isolation

**Channel Opt-Out**:
A per-channel override that turns off **Music Removal** for one channel while the global **Music Removal** switch stays on.
_Avoid_: channel whitelist, music bypass

**Overload Mute**:
Silencing playback audio when **Music Removal** cannot run its speech model or sustain the required realtime throughput. When playback recovers, processed speech fades in from silence.
_Avoid_: fallback passthrough, audio dropout

**Preferred Speed**:
The user's chosen playback speed before **Music Removal** caps effective playback speed, preserved across channels that temporarily restrict speed.
_Avoid_: clamped speed, temporary speed

**Autoplay**:
A switch for whether the next video starts by itself when one ends. While it is off, playback stops there unless the user goes on, whatever is queued.
_Avoid_: autoplay related, play next, continuous play

**Queue**:
The videos lined up around the current one, in the order they play. It is filled by what the user started from: a playlist, a channel, or the downloads shown at that moment.
_Avoid_: up next, play list, playing list

### Following

**Series**:
A playlist the user follows so its new videos reach the feed alongside subscribed channels; it belongs to its owning channel, and is hidden (not removed) while the **Allowlist** is on and that channel is not an **Allowed Channel**.
_Avoid_: playlist bookmark, followed playlist, podcast, show

**Feed Scope**:
A per-subscription choice of whether all of a channel's uploads reach the feed or only those in its followed **Series**; it never changes whether the channel is an **Allowed Channel**.
_Avoid_: feed filter, mute channel, series-only subscription
