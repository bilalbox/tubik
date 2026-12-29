# 049 · Share the playback and settings rules between Android and Desktop

## Status

DONE · P1 · Effort L · Risk MED · architecture and bugs · Planned at `644e32323`, 2026-12-29.

| Step | Module | Status |
|---|---|---|
| 1 | Settings: `AppSettings` | DONE |
| 2 | Watch progress: `WatchProgress` | DONE |
| 3 | Channel binding: `PlaybackSession` | DONE |
| — | Release both apps (also ships `644e32323`) | DONE: Android v2.6.0, Desktop v0.8.0 |
| — | Hand testing of steps 1–3 on the released builds | TODO |
| 4 | What plays next: `PlaybackQueue` | DONE |
| 5 | SponsorBlock: `SkipSegments` | DONE |
| 6 | Stream choice and recovery: `PlaybackStreamResolver`, `StreamRecovery` | DONE |
| 7 | Update download: `UpdateDownload` | DONE |
| — | Hand testing, then release both apps | DONE: Android v2.6.1 / Desktop v0.8.1, 2026-12-29, after the user's tests. Desktop from source on 2026-12-29 found two faults, both fixed: a new video began at the time already played, and one refused from the start was not opened again |

One commit per step, each after `./tools/quality/gate.sh fast` and then `full` pass. Commit locally. **Ask the user before every push.**

## Why this matters

Android and Desktop implement the same rules separately, and they have drifted apart. `UpdateRules` (`644e32323`) fixed that for updates. This plan does the same for playback and settings. An architecture review on 2026-12-29 found these bugs by reading the code; none has been reproduced on a device:

- Desktop saves searches while search history is off (`DesktopBrowse.kt`, `remember`).
- Desktop shows 53 settings and never reads 34 of them.
- Android's autoplay countdown ends and nothing plays: `playNextVideo` returns early because the countdown itself turned automatic play off.
- Android saves watch positions while "Remembered playback positions" is off, if watch history is on.
- On Android, a timestamped link to a downloaded video makes the downloads that play after it start at that time too.
- Desktop saves SponsorBlock segments with a download and never reads them.
- Desktop and downloads ask SponsorBlock without naming action types, and the server then only answers with `skip` (checked on 2026-12-29). Desktop never shows a label for a whole video, and downloads save no highlight or label.
- Desktop treats a lost HLS stream as the end of the video. Its link recovery may also switch to another format at the same byte position.

## Decisions (agreed with the user, 2026-12-29)

**All steps**

- Both apps behave the same. Android's behaviour is the default unless a decision below says otherwise.
- Players report events and carry out one returned instruction. They keep no rules of their own.
- New modules live in `:core-domain` beside `UpdateRules`, because `:shared-ui` cannot see `:core-player`. Stream choice and channel binding stay in `:core-player`.
- When a rule moves, its tests move to the shared module and the copies on each side are deleted. Every bug above gets a test that fails before the fix. The coverage ratchet stays.

**1. Settings**

- Each app lists the settings it supports, and only those rows are shown.
- A test fails if a listed setting is never read by that app's code, or if one is read but not listed.
- Desktop gains 8 settings: search history, default resolution, audio quality, seek step, audio-only mode (including the per-channel default), autoplay countdown, play automatically, default caption language. The other 26 are hidden there.
- Autoplay countdown stays hidden on Desktop until step 4 makes it work.
- Hidden settings keep their stored values, so restoring a phone backup on Desktop loses nothing.
- On Desktop, "Auto" resolution keeps the current height limit. An explicit choice may go above it.

**2. Watch progress**

- `DesktopWatchHistory` becomes the shared module.
- With "Remembered playback positions" off, nothing is saved, and saved positions are kept. Videos watched meanwhile are not marked as watched.
- Android also saves every 15 seconds.

**3. Channel binding**

- While the next video's channel is unknown, Music Removal stays on. The Channel Opt-Out applies once the channel is certain. This follows ADR-0002 and closes the `navigateVideo` half of deferred Security #2.

**4. What plays next**

- `PlaybackQueue` owns the Queue and replaces the global `PlayingQueue` in all 29 files that use it.
- Autoplay off means nothing starts by itself, whatever is queued. It also wins over Repeat All. Next and Repeat One still work.
- When the Queue runs out, a related video plays, unless the Allowlist or the related videos setting prevents it.
- The countdown runs before any next video while the video is visible, including in picture-in-picture. In audio-only mode or with the screen off, the next video starts at once. Cancelling leaves playback stopped.
- Tapping or shuffling downloads queues the rows shown, in the order shown.
- Desktop remembers Repeat and Autoplay, and queues the rest of a playlist.

**5. SponsorBlock**

- Request only `skip`, `poi` and `full` segments. Offer Skip only on `skip`.
- A download uses its saved segments. The server is asked only if none were saved.
- The skip switch turns back on with each new video.

**6. Stream choice and recovery**

- Renew a link only for the exact same format. Otherwise reopen the video at the same time in the new format.
- For each loss: one renewal, then one reopen, then Retry. A loss within 30 seconds of recovering goes straight to Retry.
- A lost stream never counts as the end of the video, including HLS.

**7. Update download**

- Share fetching and verification. Each app passes its own manifest address and allowed hosts. Installing stays separate, and so do the release lines (ADR-0006).

**Not doing:** moving the download host code into the engine. It is stable, and the gain is mostly tidiness.

## Testing by hand before each release

No device is available in the development environment. Give the user a short list for an Android device and for Desktop, covering what the finished steps changed. For the second release it must include the countdown, picture-in-picture and screen-off behaviour.

## Stop and ask

- A step needs a Room schema change.
- A step changes how processed audio reaches the sound device (ADR-0002, ADR-0004), or touches the A/V sync work in plan 048.
- A decision above turns out not to fit the code.
