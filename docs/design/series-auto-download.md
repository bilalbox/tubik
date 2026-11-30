# Series auto-download

Status: proposed. Nothing here is built. Implementation waits for answers to the open questions below.

## Purpose

New videos of a **Series** are found by the daily refresh but have to be downloaded by hand. This lets a user opt in, per **Series**, to having the latest unwatched videos downloaded, so that Episodes work offline.

## What exists today

- `SeriesRepository.refreshIfDue` checks visible **Series** once a day as part of a feed refresh and stores new videos. The first check records a baseline and marks nothing new.
- `NotificationWorker` refreshes the feed in the background (hourly by default). It is not scheduled when notifications are off, and returns early outside the configured notification hours. Its network constraint follows the notification setting, not a download setting.
- `PlaylistDownloadEnqueueService` downloads a playlist with qualities picked in a dialog. `DownloadService` takes one `DownloadData` per video, runs as a `dataSync` foreground service and does not resume after being killed.
- Neither service checks the network type or the battery.

## Data model

Two columns on `Series` (table `playlistBookmark`):

| Column | Default | Meaning |
|---|---|---|
| `autoDownload: Boolean` | `0` | Opt-in |
| `autoDownloadLimit: Int` | `3` | Unwatched videos to keep |

- Room auto-migration, defaults only; existing **Series** stay off. Export the new schema and add a migration test.
- `Series` is part of the backup file. Both fields have defaults, so old backups still restore. Restoring must not start downloads by itself.
- Cleanup may only delete what auto-download created, so a download also needs its origin: a nullable `autoDownloadSeriesId` on `Download`. A manual download of the same video clears it.

## Trigger

Not inside `NotificationWorker`: it does not run when notifications are off or outside the notification hours, and it has the wrong network constraint. Instead:

1. A `SeriesDownloadWorker` (unique periodic work, daily) exists only while at least one **Series** has `autoDownload` on.
2. Constraints: `NetworkType.UNMETERED`, battery not low, storage not low.
3. It calls `refreshIfDue`, then a pure planner in `:core-domain` decides what to download and delete. The planner is covered by JVM tests.
4. Downloads run inside the worker as a foreground worker of type `dataSync`. Starting `DownloadService` from the background is restricted since Android 12, and Android 15 limits `dataSync` services to six hours a day, so unfinished downloads continue on the next run.
5. When the network becomes metered, WorkManager stops the worker. Partial files are kept and resumed.

Data saver mode skips the run.

## What gets downloaded

- The newest unwatched videos up to the limit, in the **Series** order. Videos from before the baseline are eligible only if the user asks for them when opting in.
- Audio only when the owner's channel is in `ChannelSettingSet.audioOnlyDefault`; otherwise video and audio. Quality follows the last choice in the download dialog (see question 4).
- Live and upcoming videos are skipped, and so are videos already downloaded.

## Allowlist and Parent PIN

- Candidates come from `visibleSeries()` and `visibleSeriesVideos()`, so a **Series** whose owner isn't an **Allowed Channel** is skipped, and so is each video from another channel that isn't allowed.
- The **Allowlist** is checked again immediately before each download starts.
- Turning the **Allowlist** on does not delete existing downloads. Hiding already downloaded videos is a separate, known gap (Security #27 in `plans/README.md`).
- Auto-download shows nothing that could not be watched already, so it does not weaken the **Allowlist**, **Music Removal** or **Screen Pin**. Proposal: no **Parent PIN** to turn it on or off (see question 3).
- **Music Removal** applies while playing, so downloads are stored unprocessed, like manual ones.

## Retention

- Keep the newest N unwatched auto-downloads per **Series**; delete older ones.
- Delete an auto-download after it is watched, using the app's own rule (`WatchedRule.isVideoWatched`), but never the video that is playing or queued, and not before its Undo has expired.
- Unfollowing stops auto-download and keeps the files, which become manual downloads.
- Manual downloads are never deleted.

## Errors

A failed video is retried on the next run, at most three times. Failures are shown in Downloads, not as notifications. A full disk stops the run and shows one notification.

## Out of scope

Pre-processing downloads with **Music Removal**, and auto-download for channels that aren't a **Series**.

## Open questions for the maintainer

1. **Retention**: is keeping 3 unwatched videos per **Series** the right default, and should there also be a total storage cap?
2. **Metered networks**: Wi-Fi only with no override, or a per-**Series** override?
3. **Parent PIN**: none, or required to turn auto-download on because it uses storage and data on a child's device?
4. **Quality**: one global auto-download quality, or the last choice in the download dialog?
5. **Delete after watching**: on by default, off by default, or a choice when opting in?
6. **Allowlist**: should turning it on also delete auto-downloads of channels that are no longer allowed?
7. **Music Removal**: should a later version store processed audio, so that offline playback needs less battery?
