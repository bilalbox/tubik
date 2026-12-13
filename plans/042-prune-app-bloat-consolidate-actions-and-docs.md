# Plan 042: Prune `:app` dead resources, clean up LibreTube docs, and consolidate duplicated item actions / download enqueue

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat ccbaf0d1d..HEAD -- app/src/main/java/com/github/libretube/extensions/RunSafely.kt app/src/main/res/ app/lint-baseline.xml gradle/libs.versions.toml .github/FUNDING.yml .github/ISSUE_TEMPLATE/report_bug.yml RELEASE.md ROADMAP.md SCREEN_SHOT.md README.md CONTRIBUTING.md fastlane/metadata/android/en-US/ shared-ui/ app/src/main/java/com/github/libretube/ui/sheets/ app/src/main/java/com/github/libretube/services/ desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/ core-downloads/`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P2
- **Effort**: M
- **Risk**: MED
- **Depends on**: `plans/040-fix-download-engine-race-and-tests.md`, `plans/041-harden-ci-supply-chain-and-coverage-ratchet.md`
- **Category**: tech-debt
- **Planned at**: commit `ccbaf0d1d`, 2026-12-13

## Why this matters

Three cleanup and consolidation items remain after the Compose Multiplatform & Desktop cutovers:
1. `:app` still carries dead resources and lint noise (`app/lint-baseline.xml` is 6,559 lines / 597 entries, 93% of which are stale `ExtraTranslation`/`MissingTranslation`/`UnusedResources` from deleted XML layouts), plus 9 unused drawables, 24 unreferenced Piped-era strings, `RunSafely.kt`, and unused `libs.versions.toml` entries.
2. Repo docs and GitHub metadata still contain LibreTube leftovers (`.github/FUNDING.yml` points to `Bnyro`, `report_bug.yml` asks for "LibreTube" and requires an Android version, `RELEASE.md`/`ROADMAP.md`/`fastlane/` reference LibreTube, `SCREEN_SHOT.md` has 12 broken image links, and `README.md`/`CONTRIBUTING.md` omit Desktop and `shared-ui` strings).
3. `VideoActions`/`ChannelActions`/`PlaylistActions` and playlist/single-video download enqueue logic are duplicated between `:app` and `:desktopApp` and have already drifted (`DesktopVideoActions` hardcodes `tracksWatching = true` and ignores `watchHistoryEnabled`).

## Current state

- `app/src/main/java/com/github/libretube/extensions/RunSafely.kt` — unreferenced in main or test sources.
- `app/src/main/res/drawable/` — 9 unreferenced drawables: `ic_add_instance.xml`, `ic_aspect_ratio.xml`, `ic_auth.xml`, `ic_help.xml`, `ic_lemmy.xml`, `ic_mastodon.xml`, `ic_matrix.xml`, `ic_title.xml`, `ic_trash.xml`.
- `app/src/main/res/values/strings.xml` — 24 unreferenced Piped/LibreTube strings (e.g. `customInstance_summary`, `deleteAccount_summary`, `load_data_from_piped`, `full_local_mode`) duplicated across 72 `values-*/strings.xml` files.
- `gradle/libs.versions.toml:52-53, 73-75, 104` — unused `vectordrawable = "1.2.0"`, `viewpager = "1.0.0"`, and unreferenced library aliases (`javacv`, `javacpp`, `ffmpeg`, `lifecycle-livedata` — verify with `git grep` before deleting).
- `.github/FUNDING.yml:1-2` — `github: Bnyro` / `liberapay: Bnyro`.
- `.github/ISSUE_TEMPLATE/report_bug.yml:2, 40-59` — "Report a issue in LibreTube", "LibreTube version", required "Android version".
- `RELEASE.md:7, 15, 21` — references `ilharp/sign-android-release`, `versionNumber` in `build.gradle.kts`, `fosstodon.org/@libretube`, and omits `desktop-v*` releases.
- `SCREEN_SHOT.md:5-16` — 12 broken links to `fastlane/metadata/android/en-US/images/phoneScreenshots/Screenshot_1..12.jpg`.
- `app/src/main/java/com/github/libretube/ui/sheets/VideoActions.kt:36-41` vs `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopTubikPlatform.kt:257-269` — `VideoActions.kt` checks `PlayerHelper.watchPositionsAny || PlayerHelper.watchHistoryEnabled` and `PlayingQueueMode.ONLINE`, whereas `DesktopVideoActions` hardcodes `tracksWatching = true` and `PlayingQueue.isNotEmpty()`.
- `app/src/main/java/com/github/libretube/services/PlaylistDownloadEnqueueService.kt:119-205` vs `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopPlaylistDownloadEnqueue.kt:59-149` — duplicated pagination, single-retry, `DownloadPlaylist` + cross-ref DB persistence, and stream enqueueing.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Regenerate lint baseline | `./gradlew :app:updateLintBaseline --no-daemon` | exit 0 |
| Shared UI & download tests | `./gradlew :shared-ui:jvmTest :core-downloads:jvmTest :desktopApp:jvmTest --no-daemon` | exit 0 |
| Format fix | `./tools/quality/kotlin-android/run-format.sh --fix` | exit 0 |
| Full gate (required) | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope**:
- `app/src/main/java/com/github/libretube/extensions/RunSafely.kt` (delete)
- 9 unused drawables in `app/src/main/res/drawable/` and 24 unused strings in `app/src/main/res/values*/strings.xml`
- `app/lint-baseline.xml`
- Unused entries in `gradle/libs.versions.toml`
- `.github/FUNDING.yml`, `.github/ISSUE_TEMPLATE/report_bug.yml`, `RELEASE.md`, `ROADMAP.md`, `SCREEN_SHOT.md`, `README.md`, `CONTRIBUTING.md`, `fastlane/metadata/android/en-US/short_description.txt`, `fastlane/metadata/android/en-US/full_description.txt`
- `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/` (shared `DefaultVideoActions`, `DefaultChannelActions`, `DefaultPlaylistActions`)
- `app/src/main/java/com/github/libretube/ui/sheets/VideoActions.kt`, `ChannelActions.kt`, `PlaylistActions.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopTubikPlatform.kt`
- `core-downloads/src/commonMain/kotlin/com/github/libretube/downloads/` (shared playlist-download enqueue + metadata persistence coordinator)
- `app/src/main/java/com/github/libretube/services/PlaylistDownloadEnqueueService.kt`, `DownloadService.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopPlaylistDownloadEnqueue.kt`, `DesktopDownloadStarter.kt`
- New tests in `shared-ui/src/jvmTest/` and `core-downloads/src/jvmTest/`

**Out of scope**:
- `fastlane/metadata/android/en-US/changelogs/` (read by `build-release.yml`)
- Removing `androidx.preference`, `com.google.android.material:material`, or `lifecycle-livedata-core` from `app/build.gradle.kts`
- `DesktopBrowse` / `Main` Compose UI tests

## Git workflow

- Branch: `advisor/042-prune-app-bloat-consolidate-actions-and-docs`
- Commit style: conventional commits, e.g. `chore(app): prune unused resources and regenerate lint baseline`, `docs: remove LibreTube leftovers and document Desktop`, `refactor(shared-ui): consolidate item actions and playlist download enqueue`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Prune dead `:app` code, resources, catalog entries, and regenerate `app/lint-baseline.xml`

1. Verify with `git grep` that `RunSafely`, the 9 drawables, and the 24 unused strings have zero references in `:app` (code, manifests, XML) or tests; delete `RunSafely.kt`, the 9 drawables, and those 24 keys from `app/src/main/res/values/strings.xml` and all `app/src/main/res/values-*/strings.xml` files.
2. Verify with `git grep` and delete unused `vectordrawable`/`viewpager` versions and unused library aliases in `gradle/libs.versions.toml` (do NOT delete versions referenced via `libs.versions.*` in `desktopApp/build.gradle.kts`).
3. Run `./gradlew :app:updateLintBaseline --no-daemon` and confirm `app/lint-baseline.xml` shrinks dramatically.

**Verify**: `./gradlew :app:lintDebug --no-daemon` → exit 0.

### Step 2: Clean up LibreTube leftovers and stale docs

1. Delete `.github/FUNDING.yml` (or replace with Tubik's own funding config if none intended, deleting removes `Bnyro`).
2. Update `.github/ISSUE_TEMPLATE/report_bug.yml` to say "Tubik", ask for "Tubik version", and offer a Platform selector (`Android`, `Linux`, `Windows`) with an optional OS version field.
3. Update `RELEASE.md` (document `versionName`/`versionCode` in `app/build.gradle.kts`, Android `v*` tags, Desktop `desktopApp/version.txt` + `desktop-v*` tags, remove `ilharp/sign-android-release` and `fosstodon.org/@libretube`).
4. Update `ROADMAP.md:14` ("outside of Tubik"), `fastlane/metadata/android/en-US/short_description.txt` and `full_description.txt` (Tubik copy, no LibreTube/Piped/DeArrow/Playlist bookmarks).
5. Delete `SCREEN_SHOT.md` (or replace broken links with `website/assets/screenshots/*`).
6. Update `README.md` (mention Desktop Linux/Windows builds alongside Android) and `CONTRIBUTING.md` (document `shared-ui/src/commonMain/composeResources/values/strings.xml`, KMP/Desktop build, NDK/CMake, and `./tools/quality/gate.sh fast`).

**Verify**: `git grep -i "Bnyro\|fosstodon.org/@libretube" .github/ RELEASE.md ROADMAP.md fastlane/` → exits 1 (zero matches).

### Step 3: Consolidate `VideoActions`, `ChannelActions`, `PlaylistActions` into `:shared-ui`

1. Create `DefaultVideoActions`, `DefaultChannelActions`, and `DefaultPlaylistActions` in `:shared-ui` (taking small platform callback interfaces/lambdas for playback, download, playlist dialog, copy/share, and `UserDataRepository` / `PlayingQueue` / `SeriesRepository` ports).
2. Fix the drift: `DefaultVideoActions` must accept `tracksWatching: () -> Boolean` and `isOnlineQueue: () -> Boolean` so `DesktopVideoActions` respects `watchHistoryEnabled` / `watchPositionsAny` and `PlayingQueueMode.ONLINE`, matching Android `VideoActions.kt`.
3. Update `app/.../VideoActions.kt`, `ChannelActions.kt`, `PlaylistActions.kt` and `desktopApp/.../DesktopTubikPlatform.kt` to delegate to the shared `:shared-ui` implementations.
4. Add unit tests in `shared-ui/src/jvmTest/` verifying `DefaultVideoActions` (including `tracksWatching = false`), `DefaultChannelActions`, and `DefaultPlaylistActions`.

**Verify**: `./gradlew :shared-ui:jvmTest :desktopApp:jvmTest --no-daemon` → exit 0.

### Step 4: Hoist shared playlist-download enqueue & download metadata persistence into `:core-downloads`

1. Extract the shared playlist-download pagination, single-retry, `DownloadPlaylist` + cross-ref persistence, and stream enqueueing into a coordinator in `:core-downloads` (accepting small platform hooks for thumbnail download, notification/notice updates, and enqueueing each video).
2. Extract shared `Download` / `DownloadChapter` / SponsorBlock metadata persistence helper into `:core-downloads` so `DownloadService.kt` and `DesktopDownloadStarter.kt` share one implementation.
3. Add unit tests in `core-downloads/src/jvmTest/` for the playlist-download coordinator (private vs public pagination, single retry on page failure, error notice on second failure).

**Verify**: `./gradlew :core-downloads:jvmTest --no-daemon` → exit 0.

### Step 5: Format and run full quality gate

**Verify**: `./tools/quality/kotlin-android/run-format.sh --fix && ./tools/quality/gate.sh full` → exit 0.

## Test plan

- `shared-ui/src/jvmTest/`: tests for `DefaultVideoActions`, `DefaultChannelActions`, `DefaultPlaylistActions` (including `tracksWatching = false` and `MARK_WATCHED`).
- `core-downloads/src/jvmTest/`: tests for shared playlist-download enqueue coordinator (pagination, single retry, private playlist).
- Verification: `./tools/quality/gate.sh full` → exit 0 (including Android Lint, Roborazzi, Kover, `buildHealth`).

## Done criteria

- [ ] `RunSafely.kt`, 9 unused drawables, and 24 unreferenced strings deleted; `app/lint-baseline.xml` regenerated and reduced
- [ ] LibreTube leftovers removed from `.github/FUNDING.yml`, `report_bug.yml`, `RELEASE.md`, `ROADMAP.md`, `fastlane/`
- [ ] `SCREEN_SHOT.md`, `README.md`, `CONTRIBUTING.md` updated
- [ ] `VideoActions`, `ChannelActions`, `PlaylistActions` consolidated in `:shared-ui` with tests
- [ ] Playlist-download enqueue & download metadata persistence consolidated in `:core-downloads` with tests
- [ ] `./tools/quality/gate.sh full` exits 0
- [ ] `plans/README.md` status row for `042` updated to `DONE`

## STOP conditions

Stop and report back (do not improvise) if:
- The excerpts in "Current state" do not match live code at `HEAD`.
- Any of the 9 drawables or 24 strings has an active reference in `:app` or `:shared-ui` (skip that specific resource and report).
- Consolidating download metadata persistence requires adding new dependencies to `core-downloads/build.gradle.kts` that trigger `buildHealth` or lockfile issues.
- `./tools/quality/gate.sh full` fails twice.

## Maintenance notes

- New video/channel/playlist menu actions belong in `:shared-ui`'s `Default*Actions` so Android and Desktop never drift again.
- Keep `fastlane/metadata/android/en-US/changelogs/` untouched; `build-release.yml` reads those files by `versionCode`.
