# Plan 034: Desktop player, mini-player and Music Removal (outline; finalize after 033)

> **Executor instructions**: Do not execute until the user has accepted plan 033's recommendation and
> this plan has been rewritten with concrete steps against it.

## Status

- **Priority**: P1
- **Effort**: XL
- **Risk**: HIGH
- **Depends on**: 031, 032, 033 (and any ADR amendment from 033)
- **Category**: architecture
- **Planned at**: commit `9eeb34476`, 2026-12-02 (outline only)

## Inputs

Spike 033 recommends JavaCV/FFmpeg + OkHttp ranged I/O + the `AudioPipeline` design + frames drawn in Compose ([docs/design/desktop-playback.md](../docs/design/desktop-playback.md)). Spike 032 says no PoToken is needed today. Rewrite this plan against them once the user accepts the ADR amendment.

## Intended shape

Independent of the engine choice:
- `:shared-ui` already owns the player UI (plan 028): overlay controls, queue, quality/audio/captions/chapters/SponsorBlock sheets, the **Music Removal** / **Overload Mute** banner, and the **Preferred Speed** cap. The desktop work is a `PlaybackController` implementation plus a video surface passed into `TubikApp`'s player slot.
- `PlaybackSession` / `PlaybackStreamResolver` become platform-neutral once their Media3 imports (`HttpDataSource` error types) go behind a small error-classification seam. That lets desktop reuse the 403/410 recovery and SABR reload logic.
- **Channel Opt-Out**, **Preferred Speed** and **Overload Mute** state come from `:core-domain`, as on Android.
- Desktop extras:
  - keyboard shortcuts (space, ←/→, F, M)
  - real fullscreen
  - OS media keys via the native Now Playing / MPRIS / SMTC integration, where cheap
  - "PiP" maps to an always-on-top compact window

## Gates

- **Music Removal** safety breaks, as in 033 task 4, become unit or integration tests.
- The 1.5× cap is tested against keyboard shortcuts as well as the UI.
