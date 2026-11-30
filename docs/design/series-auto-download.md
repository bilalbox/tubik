# Series auto-download

Status: direction decided by the maintainer on 2026-11-30 (see Decisions). Nothing here is built. Implementation waits for the remaining questions at the end.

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
2. Constraints: the network allowed by the global download setting (Wi-Fi only, or Wi-Fi and mobile data), battery not low, storage not low. The same setting also applies to manual downloads; there is no override per **Series**.
3. It calls `refreshIfDue`, then a pure planner in `:core-domain` decides what to download and delete. The planner is covered by JVM tests.
4. Downloads run inside the worker as a foreground worker of type `dataSync`. Starting `DownloadService` from the background is restricted since Android 12, and Android 15 limits `dataSync` services to six hours a day, so unfinished downloads continue on the next run.
5. When the network no longer matches the setting, WorkManager stops the worker. Partial files are kept and resumed.

Data saver mode skips the run.

## What gets downloaded

- The newest unwatched videos up to the limit, in the **Series** order. Videos from before the baseline are eligible only if the user asks for them when opting in.
- Audio only when the owner's channel is in `ChannelSettingSet.audioOnlyDefault`; otherwise video and audio. Quality is one fixed auto-download setting for all **Series**.
- Live and upcoming videos are skipped, and so are videos already downloaded.

## Allowlist and Parent PIN

- Candidates come from `visibleSeries()` and `visibleSeriesVideos()`, so a **Series** whose owner isn't an **Allowed Channel** is skipped, and so is each video from another channel that isn't allowed.
- The **Allowlist** is checked again immediately before each download starts.
- Turning the **Allowlist** on deletes downloads from channels that aren't an **Allowed Channel**, including queued and partial ones. Whether that covers manual downloads is question 1.
- Auto-download shows nothing that could not be watched already, so it does not weaken the **Allowlist**, **Music Removal** or **Screen Pin**. Turning it on or off needs no **Parent PIN**.
- **Music Removal** stays runtime-only: it applies while playing, and downloads are always stored unprocessed.

## Retention

- Keep the newest N unwatched auto-downloads per **Series**; delete older ones.
- A total storage cap covers all auto-downloads. A video that would exceed it is not downloaded.
- Delete an auto-download after it is watched, using the app's own rule (`WatchedRule.isVideoWatched`), but never the video that is playing or queued, and not before its Undo has expired.
- Unfollowing stops auto-download and keeps the files, which become manual downloads.
- Retention, the cap and watching never delete manual downloads.

## Errors

A failed video is retried on the next run, at most three times. Failures are shown in Downloads, not as notifications. A full disk stops the run and shows one notification.

## Out of scope

Pre-processing downloads with **Music Removal**, and auto-download for channels that aren't a **Series**.

## Decisions

1. **Storage**: there is a total storage cap.
2. **Network**: Wi-Fi or mobile is one global download setting.
3. **Parent PIN**: not required.
4. **Quality**: one fixed quality.
5. **Watched**: an auto-download is deleted after it is watched.
6. **Allowlist**: turning it on deletes downloads from channels that aren't allowed.
7. **Music Removal**: never stored; runtime only.

## Remaining questions for the maintainer

1. **Allowlist**: does turning it on delete manual downloads too, or only auto-downloads? Deleting can't be undone, so it needs a confirmation either way.
2. **Numbers**: are 3 unwatched videos per **Series** and a 2 GB cap the right defaults?
3. **Quality**: which fixed quality? Proposal: 480p.
