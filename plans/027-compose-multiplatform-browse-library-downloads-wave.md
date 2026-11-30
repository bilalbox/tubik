# Plan 027: Compose Multiplatform Wave 2 — Browse, Library, Series, and Downloads

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat 32af881c8..HEAD -- app/src/main/java/com/github/libretube/ui/fragments/ app/src/main/java/com/github/libretube/ui/adapters/`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: XL
- **Risk**: MED
- **Depends on**: `plans/019-spike-episodes-series-offline-workflow.md`, `plans/026-compose-multiplatform-foundation-and-settings-wave.md`
- **Category**: architecture
- **Planned at**: commit `32af881c8`, 2026-11-29

## Why this matters

Migrates all non-player browsing, **Series**, **Episodes**, **Allowlist**, and offline management surfaces to `:shared-ui` with adaptive phone (bottom bar) and tablet/desktop (navigation rail + multi-pane) layouts, eliminating legacy `RecyclerView` adapter coroutine leaks and ViewBinding boilerplate.

## Current state

- `app/src/main/java/com/github/libretube/ui/fragments/{Subscriptions,Library,Search,SearchResult,Channel,Playlist,Downloads}Fragment.kt`, adapters, viewholders, bottom sheets, and XML layouts.
- Coil 3 and Paging 3 are already in `gradle/libs.versions.toml` and support KMP/Compose.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Shared UI tests | `./gradlew :shared-ui:jvmTest` | BUILD SUCCESSFUL, all pass |
| Record previews | `./tools/quality/kotlin-android/screenshots.sh record` | goldens updated |
| Fast gate | `./tools/quality/gate.sh fast` | exit 0 |
| Full gate | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope** (the only files you should modify/create):
- `gradle/libs.versions.toml` (add `coil-compose` / `paging-compose` KMP artifacts if missing; update lockfiles)
- `shared-ui/` (adaptive `TubikScaffold` [Search, Subscriptions, Library, optional Downloads — no Trending], shared video/channel/**Series** cards & action sheets, Search + Search Results, Subscriptions + **Episodes** [Listen audio-only, swipe-to-mark-watched with Undo, Plan 019 offline actions], Library + **Series**, Channel [subscribe PIN gate, **Channel Opt-Out**, **Feed Scope**, audio-only default], Playlist [Follow/Unfollow as **Series**], Downloads tab via platform `DownloadController` interface, plus `@Preview` goldens)
- `app/` (host Wave 2 Compose screens in `MainActivity` while tapping a video/episode still launches existing `PlayerFragment`/`AudioPlayerFragment` until Plan 028; delete replaced Wave 2 Fragments, adapters, viewholders, and XML layouts)

**Out of scope** (do NOT touch):
- `PlayerFragment`, `AudioPlayerFragment`, `CustomExoPlayerView`, or mini-player MotionLayout (Plan 028)

## Git workflow

- Branch: `arch/027-compose-multiplatform-browse-library-downloads-wave`
- Commit style: `feat(ui): migrate browse, Subscriptions, Episodes, Series, and Downloads to shared-ui`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Build adaptive `TubikScaffold` and shared media card/sheet components

Create `TubikScaffold` (bottom navigation bar on compact width, navigation rail on medium/expanded width; Search, Subscriptions, Library, optional Downloads; zero Trending entry points) and reusable video, channel, **Series**, and action-sheet composables using Coil 3 Compose.

**Verify**: `./gradlew :shared-ui:compileKotlinJvm :shared-ui:compileKotlinAndroid` → exit 0.

### Step 2: Migrate Search, Subscriptions + **Episodes**, and Library + **Series**

Implement Search/SearchResults, Subscriptions + **Episodes** (Listen audio-only, swipe-to-mark-watched + Undo, Plan 019 long-press offline actions), and Library + **Series** (unwatched counts/dots, sort order, next-unwatched play) with shared KMP ViewModels and JVM tests.

**Verify**: `./gradlew :shared-ui:jvmTest` → all pass.

### Step 3: Migrate Channel, Playlist, and Downloads screens

Implement Channel (PIN-gated unsubscribe, **Channel Opt-Out**, **Feed Scope**, play-as-audio default), Playlist (Follow/Unfollow as **Series**, hidden Follow for non-allowed channels while **Allowlist** is on), and Downloads tab backed by a platform `DownloadController` interface.

**Verify**: `./gradlew :shared-ui:jvmTest` → all **Allowlist** visibility & **Parent PIN** tests pass.

### Step 4: Record Roborazzi previews and bridge Wave 2 into `:app`

Add `@Preview` functions (phone + tablet widths, light + dark, **Allowlist** on/off), record and inspect Roborazzi PNGs, and host Wave 2 tabs in `:app`'s `MainActivity` with playback callbacks opening existing `PlayerFragment` / `AudioPlayerFragment`.

**Verify**: `./tools/quality/gate.sh full` → exit 0.

### Step 5: Delete replaced Wave 2 Fragments, adapters, ViewHolders, and XMLs

Agreed with the maintainer on 2026-11-30: also convert the Subscriptions list sheet (`SubscriptionsBottomSheet`) and the channel group sheets (`ChannelGroupsSheet`, `EditChannelGroupSheet`, `AddChannelToGroupSheet`) to `:shared-ui`, so that the old subscription code can be deleted completely. Unsubscribing there stays behind the **Parent PIN** and stays hidden while it is not allowed.

Remove superseded Wave 2 classes/layouts from `:app`, prune resolved baseline entries, and re-verify `./tools/quality/gate.sh full`.

**Verify**: `./tools/quality/gate.sh full` → exit 0.

## Test plan

- `:shared-ui:jvmTest` covering **Allowlist** filtering, **Series**/**Episodes** state, and **Parent PIN** gates.
- Roborazzi `@Preview` screenshot tests for Wave 2 screens.
- Verification: `./tools/quality/gate.sh full` → exit 0.

## Stages agreed with the maintainer

Each stage gets both gates, **Allowlist** tests, inspected screenshots and a test APK; old screens stay until stage 5.

1. DONE: shared rows, options sheets, `TubikScaffold`, Library, **Series** and Watch History
2. DONE: Subscriptions and **Episodes**
3. DONE: Search suggestions and results
4. DONE: Channel and Playlist
5. DONE: Downloads (also in the no-internet screen), the subscription and channel group sheets, deleting what is replaced

`TubikScaffold` is hosted in Plan 028, because the bottom bar is part of the mini-player MotionLayout. Rows, sheets and adapters that the players still use stay until then.

## STOP conditions

- Any **Allowlist** leak in Search, Channel, Playlist, Library, **Series**, or Downloads.
- Any Trending tab, feed, or shortcut reappearing.
- Uninspected or failing Roborazzi screenshot diffs.

## Done criteria

- [x] All Wave 2 screens run from `:shared-ui` on Android; the adaptive `TubikScaffold` is hosted in Plan 028.
- [x] Replaced Wave 2 Fragments, adapters, and XML layouts deleted.
- [x] `./tools/quality/gate.sh full` exits 0.
- [x] `plans/README.md` status row updated.
