# Plan 029: Series auto-download

## Status

- **Priority**: P2
- **Effort**: L
- **Risk**: MED (background work, deletes files)
- **Depends on**: `plans/027-compose-multiplatform-browse-library-downloads-wave.md`
- **Category**: feature
- **Planned at**: 2026-11-30

## What to build

`docs/design/series-auto-download.md` is the specification; its Decisions were made by the maintainer.

## Steps

1. Room columns, schema export and migration test; backups restore without starting downloads.
2. A pure planner in `:core-domain` (what to download, what to delete) with JVM tests for the **Allowlist**, the 2 GB cap, watched videos and playing or queued videos.
3. The global Wi-Fi/mobile download setting, also honored by manual downloads.
4. `SeriesDownloadWorker`, 480p, deletion after watching.
5. The **Series** opt-in in the Playlist and Library screens of Plan 027.
6. Deleting downloads when the **Allowlist** is turned on, behind a confirmation.

Each step runs `./tools/quality/gate.sh fast`; the plan ends with `./tools/quality/gate.sh full` and a device test.

## STOP conditions

- Before step 2: confirm what happens at the cap.
- Before step 6: confirm with the maintainer that manual downloads are deleted too.
- Any path that deletes a file the planner did not choose, or downloads from a channel that isn't an **Allowed Channel**.
