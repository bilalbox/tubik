# Plan 031: Hoist the browse shell from `:app` into `:shared-ui` and run it on desktop

> **Executor instructions**: as in plan 030.
>
> **Drift check (run first)**: `git diff --stat 9eeb34476..HEAD -- app/src/main/java/com/github/libretube/ui/browse app/src/main/java/com/github/libretube/ui/compose app/src/main/java/com/github/libretube/helpers/PreferenceHelper.kt app/src/main/java/com/github/libretube/helpers/ImageHelper.kt`

## Status

- **Priority**: P1
- **Effort**: L
- **Risk**: MEDIUM (touches the released Android shell)
- **Depends on**: 030
- **Category**: architecture
- **Planned at**: commit `9eeb34476`, 2026-12-02

## Why this matters

The shared screens already live in `:shared-ui`, but the code that assembles them into an app still lives in `:app`: navigation state, page factories, back handling, the grid layout, and the subscription and download controllers (`ui/browse/*`, 1,807 LOC).
- Without this plan, `:desktopApp` would re-implement that shell.
- The two apps would then drift in UX, and "faithful" would erode over time.

After this plan, one `TubikApp` composable serves both platforms. Each platform passes a small set of platform ports.

## Current state

- `ui/browse/`:
  - `BrowseRoot.kt` (80): scaffold, top bar, player overlay slots
  - `BrowseHost.kt` (118): navigation stack
  - `BrowsePage(s).kt` (168)
  - pages: Subscriptions 311, Channel 123, Playlist 144, Library 116, Downloads 154, WatchHistory 85, SearchResults 90, SearchSuggestions 42
  - `BrowseBack.kt`, `BrowseSheets.kt`, `AppSubscriptionStore.kt`, `AppDownloadController.kt`
- Android touch points in that glue:
  - `PreferenceHelper`, which has a `SettingsStore` equivalent in `:core-data`
  - `ImageHelper.imageLoader`, which is Coil; Coil 3 is multiplatform
  - `R.integer`/`R.string` resources
  - `LocalConfiguration` orientation, `DataSaverMode`
  - sharing/intents, and `ShownLifecycle`
- An import scan on 2026-12-02 found about 2.6k fully Android-free lines in `:app`, with most of the rest thinly coupled.

## Target shape

- `:shared-ui` → `shared/ui/app/`:
  - `TubikApp(platform: TubikPlatform, player: PlayerSlot?)`
  - `BrowseHost`, `BrowseRoot`, and the page composables
- `TubikPlatform` is a single interface with small members. It's an interface, not `expect`/`actual`, because plan 028 found Kotlin can't split `expect`/`actual` across modules:
  - `settings: SettingsStore`
  - `images: MediaImages`
  - `share(text)`
  - `openExternal(url)`
  - `isDataSaver(): Boolean`
  - `downloads: DownloadController?` (null hides download actions until 035)
  - `capabilities` (screen pin, PiP, background play, and so on)
- Orientation becomes window size class (`WindowSizeClass` from width). This is also the right desktop and tablet behavior.
- `:app` keeps the Android implementation of `TubikPlatform` and its Android-only code paths: PiP, Screen Pin, and the Media3 player slot.

## Steps (one commit each; `gate.sh fast` green after each, including Android goldens)

1. Introduce `TubikPlatform` and an Android implementation. Route existing `:app` glue through it without moving files. No behavior change.
2. Move pages that are already pure (SubscriptionsPage, ChannelPage, WatchHistoryPage, SearchSuggestionsPage, BrowsePages, BrowseFrame) into `:shared-ui`, with `@Preview`s where missing.
3. Move `BrowseHost`/`BrowseRoot`/`BrowseBack`/`BrowseSheets`, replacing `R.*` with Compose resources. *Move* strings, with all their translations, that only hoisted code uses into `composeResources/values-*`. Android then reads them through `Res`. Strings still used by Android-only code stay in `R.string`; never keep two copies. The Wave 1/2 migrations show the pattern.
4. Move the remaining pages (Playlist, Library, SearchResults, Downloads behind the nullable controller).
5. Desktop: implement `DesktopPlatform` and render `TubikApp` with `player = null`. Tapping a video shows a "Playback arrives in a later build" placeholder.
6. Verify on desktop:
   - search, channel, playlist, subscribe and unsubscribe (with the **Parent PIN** prompt on removal)
   - **Allowlist** hiding non-allowed content in search and feed
   - **Series** follow and **Feed Scope** on the feed

## Verification

- `./tools/quality/gate.sh full` passes. Android screenshot goldens are unchanged, except for intended moves (open every `*_compare.png`).
- Desktop `runDistributable`: the feed loads for an allowed channel, and search hides a non-allowed channel when **Allowlist** is on.
- Release build: run one search, open a channel, and load the feed in `./gradlew :desktopApp:createReleaseDistributable` output, not only `runDistributable`. This is the first time serialization, Retrofit, NewPipe and Rhino run after ProGuard shrinking. A failure means a keep rule is missing in `desktopApp/proguard-rules.pro`.
- Allowlist safety break (per the slice budget): temporarily make the shared search filter pass everything. A test must fail on both Android and desktop. Revert.

## STOP conditions

- An Android golden changes unintentionally and the cause isn't obvious.
- Moving a page needs Media3 or Android `Context` in `commonMain`. Leave that page in `:app` and report it.

## Execution notes (2026-12-02)

- **Hoist:** browse pages, `BrowseHost`, sheets, `FeedSession`, and `BrowseShell` live in `:shared-ui`. Android keeps `BrowseRoot`/`BrowseFrame`/`DownloadsPage`/`AndroidTubikPlatform`.
- **`TubikPlatform`:** split into `actions` / `text` / `outside` after detekt `TooManyFunctions`.
- **Desktop:** `DesktopTubikPlatform` + `DesktopBrowse`; `play()` shows "Playback arrives in a later build". Downloads tab hidden. `kotlinx-coroutines-swing` supplies `Dispatchers.Main` for `lifecycleScope` (kept through ProGuard).
- **Gates:** `gate.sh fast` and `gate.sh full` green. Coverage baselines updated for the hoist (`core-domain`, `shared-ui`, `desktopApp`).
- **Allowlist break:** temporarily made shared search pass everything; shared + desktop tests failed; reverted.
- **Packaged smoke:** `createDistributable` and `createReleaseDistributable` both start under WSLg (Skiko software fallback), create `$XDG_DATA_HOME/tubik` DB + settings. Live feed/search/Allowlist covered by `DesktopNetworkSmokeTest` (NewPipe init required).

## Git workflow

Branch `desktop/031-hoist-browse-shell`; commit style `refactor(ui): …` / `feat(desktop): …`. Do not push.
