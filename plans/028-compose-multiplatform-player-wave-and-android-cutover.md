# Plan 028: Compose Multiplatform Wave 3 (Player + Mini-player) and full Android cutover

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat 32af881c8..HEAD -- app/src/main/java/com/github/libretube/ui/activities/MainActivity.kt app/src/main/java/com/github/libretube/ui/fragments/PlayerFragment.kt app/src/main/java/com/github/libretube/ui/fragments/AudioPlayerFragment.kt app/src/main/java/com/github/libretube/ui/views/CustomExoPlayerView.kt app/build.gradle.kts`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: XL
- **Risk**: HIGH
- **Depends on**: `plans/018-decompose-player-god-classes.md`, `plans/023-android-media3-native-dsp-integration.md`, `plans/027-compose-multiplatform-browse-library-downloads-wave.md`
- **Category**: architecture
- **Planned at**: commit `32af881c8`, 2026-11-29

## Why this matters

Completes the full Android port to [ADR-0004](../docs/adr/0004-native-cpp-dsp-c-abi.md) + [ADR-0005](../docs/adr/0005-kotlin-multiplatform-and-compose-multiplatform.md) by migrating the video/audio player and unified mini-player shell to `:shared-ui` over an `expect`/`actual` `VideoSurface`, removing all legacy XML/Fragment/ViewBinding dependencies, and executing end-to-end Android validation before Phase 4 Desktop begins.

## Current state

- `CustomExoPlayerView.kt` (1,625 LOC), `PlayerFragment.kt` (1,589 LOC), `AudioPlayerFragment.kt` (665 LOC), `MainActivity.kt` (836 LOC).
- `app/build.gradle.kts`: `viewBinding.enable = true`, `androidx.navigation.safeargs`, legacy View dependencies (`recyclerview`, `viewpager2`, `constraintlayout`, `preference`, `swiperefreshlayout`).
- `app/detekt-baseline.xml`, `app/lint-baseline.xml`, `baselines/file-size.json`, and `:baselineprofile`.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Record previews | `./tools/quality/kotlin-android/screenshots.sh record` | goldens updated |
| Release APK build | `./gradlew :app:assembleRelease` | BUILD SUCCESSFUL |
| Fast gate | `./tools/quality/gate.sh fast` | exit 0 |
| Full gate | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope** (the only files you should modify/create/remove):
- `shared-ui/` (`PlaybackController` interface, `expect @Composable fun VideoSurface(...)`, Video Player overlay controls, Audio-only Player, Playing Queue sheet, quality/audio/captions/chapters/SponsorBlock sheets, unified draggable Mini-player + predictive-back handling, **Music Removal** / **Overload Mute** status banner, **Preferred Speed** picker capped at 1.5× when Music Removal is active, **Screen Pin** action hook, and Roborazzi `@Preview`s)
- `app/` (Android `actual` `VideoSurface` wrapping Media3 `PlayerView`/`SurfaceView`, `MainActivity` pure `setContent { TubikApp(...) }` preserving PiP, **Screen Pin** `startLockTask`, deep links, `MediaSessionService`, and Media3 binding; delete all remaining Fragments, XML layouts, adapters, ViewBinding, and unused View dependencies; regenerate `app/gradle.lockfile`)
- `gradle/libs.versions.toml`, `app/detekt-baseline.xml`, `app/lint-baseline.xml`, `baselines/file-size.json`, `baselineprofile/` (remove unused View deps, prune baselines, update baseline profile for Compose)

**Out of scope** (do NOT touch):
- Building `:desktopApp` or `libmpv` desktop shell (Phase 4, started only after this plan's Android validation passes)

## Git workflow

- Branch: `arch/028-compose-multiplatform-player-wave-and-android-cutover`
- Commit style: `feat(ui): migrate player to shared-ui Compose and complete Android cutover`
- Do NOT push or open a PR unless instructed.

## Execution notes (agreed 2026-12-01)

The drift check found all five in-scope files changed. The changes come from Plans 018 and 027, the
SponsorBlock rework and lifecycle fixes; the user accepted them as expected.

- **Video surface:** Kotlin can't split `expect`/`actual` across modules, so `:app` passes the
  Media3 surface into `:shared-ui` instead. Desktop can later pass in `libmpv`.
- **Device checks:** this plan stays "awaiting device validation" until the user finishes stage 6.
- **Native library in tests:** a Robolectric test that uses `PlaybackSession` loads `tubik_dsp_jni`
  in Robolectric's class loader, and the **Music Removal** tests of the same process then fail. Such
  a test must do what `AppPlaybackControllerTest.withoutNativeLibrary` does; make that a shared rule
  with the next one (stage 2 or 3).
- **Stage 2 host:** the `ScrollView` below the video stays the only vertical scroller and holds the
  shared page, which includes the action buttons; screenshots and picture-in-picture stay in `:app`.
  Comments keep the undimmed Android sheet, like chapters. Both go away with the video in stage 3.
  (Done in 5d: both are a panel inside the player's layout, over the space below the video, the
  related videos in landscape, or part of a full-screen video, so the rest stays usable.)
- **Stage 3 slices:** (a) audio player; (b) video controls, time bar and gestures (**Overload Mute**,
  **Screen Pin** button, long-press speed); (c) video surface, full screen and mini-player. Each is
  committed and checked like a stage.
- **Links:** with the **Allowlist** on, only links that `VideoLink` knows are opened, in the app.
  Since 4a also handles (`/@name`), which other apps can open in Tubik too.
- **Mini-player:** moved from 3c to stage 4, as it is tied to `MainActivity` (agreed 2026-12-01).
- **3c:** also moves the gestures, which 3b left to the player view. The `SurfaceView` and the
  `SubtitleView` of Media3 stay. Keys reach the player, but not yet the overlay's buttons.

- **Full screen and surface slot:** moved from 3c to stage 4, like the mini-player (agreed
  2026-12-01). Stage 3 is done: 3c passed the
  user's basic checks. 4d's checklist repeats 3c's **Music Removal** and long-press speed items.
- **Stage 4 slices (agreed 2026-12-01):** navigation before the player, so that
  an **Allowlist** failure and a **Music Removal** failure can't be confused.
  - (a) Routing in shared code, not shown yet: destinations, a back stack per tab, the order of Back,
    intent extras to destinations, `/@name`, and `NAVBAR_ITEMS`/`START_FRAGMENT`, which store indices
    into `bottom_menu.xml` and must keep their meaning on upgrade.
  - (b) App root: `TubikScaffold`, top bar and search, the eight browse screens without fragments, and
    the same root with only Downloads in `NoInternetActivity`. The player fragments stay as they are,
    in a plain `R.id.container` next to the `ComposeView` and not inside it, as the player recreates
    the activity on rotation. `nav.xml` and safeargs go.
    The baseline profile waits for a view called `bottomNav`, so the new bar needs that as its id.
    Compare `Navigator` with the old graph first, or list where it differs on purpose. Known: the
    search icon pushes the search onto the shown tab, while the old one goes back to the search at the
    bottom of the stack; selecting the shown tab goes to its first screen. `LEAVE_APP` must use the
    platform's own Back, so that **Screen Pin** can refuse it; test that.
    Done 2026-12-02. Compared with the old graph by driving it in a test. Differences: the two above;
    Back to the first tab shows what was open there, not its first screen; a channel opened from the
    results has no search field; a launch intent isn't handled again when the activity is recreated;
    no fade between screens. State saved by older versions is dropped, as it names removed fragments.
    The baseline profile generator looks for the test tag `bottomNav`, but couldn't be run here.
  - (c) Audio player and the shared mini-player, with predictive Back.
    Done 2026-12-02: a layer of `BrowseRoot`, with its connection in the `AudioSession` view model. Only
    the audio player uses the shared `PlayerFrame` and `MiniPlayer` yet, as the video's mini player needs
    the surface slot of 4d. 4b passed all of the user's checks.
  - (d) Video player: surface slot, full screen without the dialog, picture-in-picture, rotation.
    `PlayerFragment`, `MiniPlayerMotionController` and `AbstractPlayerHostActivity` go.
    Done 2026-12-02; it passed the user's checks. `PlayerFragment`, `MiniPlayerMotionController` and the
    fragment container are gone; `AbstractPlayerHostActivity` stays, as it hosts the screens and both
    players. Instead of an `expect` `VideoSurface` (step 1) the shared `PlayerFrame` has a slot that the
    app fills with its player view, so `shared-ui` needs no Media3. One view stays in one place in every
    size, and rotating no longer recreates the activity. 4c passed the user's checks.

The app stays releasable after each stage. Each gets both gates, inspected screenshots, and its
protections broken on purpose to check that the tests notice.

1. `PlaybackController` and the player sheets, opened from the existing players (**Music Removal**
   speed cap, **Preferred Speed**, queue under the **Allowlist**).
2. Description, channel row, related videos and comments (**Allowlist**).
3. Video surface, controls, gestures, audio player and mini-player (**Overload Mute**,
   **Screen Pin**).
4. App root: bottom bar and rail, navigation, search, Back, picture-in-picture, links, no-internet.
5. Cleanup: remaining dialogs and screens, layouts, dependencies, baselines, baseline profile.
   Slices (agreed 2026-12-02): (a) Parent PIN prompt, error, restart, tab order, About, image
   viewer, link chooser; (b) playlist dialogs; (c) share, download, play offline, export, update;
   (d) comments, chapters and video options sheets, and splitting `CustomExoPlayerView`, after
   (a)-(c) passed; (e) unused code, layouts, view libraries and binding, baselines, a shrunk APK for
   the phone; (f) tests. `PlayerView`, `AppCompatActivity`, the theme and Material stay. Every
   dialog keeps its behavior and wording. `MusicRemovalBenchmark` stays for stage 6.
   (a) done 2026-12-02: one Parent PIN prompt per activity, shown over its dialogs; it refuses
   where there is no activity, and ends with it.
   (b) done 2026-12-02: the playlist dialogs share one `PlaylistEditor`, whose writes outlive the
   dialog; an empty name is told in the dialog instead of a toast.
   (c) done 2026-12-02, phone-checked: share, download, playlist download, play offline,
   export and app update are kinds of the activity dialog overlay; sharing and the update's links
   still go through the Parent PIN and Screen Pin checks, and a refused channel closes the download.
   (d) done 2026-12-02, phone-checked: the player's video options use the activity's
   options sheet; comments and chapters are a panel in the player's layout instead of undimmed
   sheets; `CustomExoPlayerView` is split below 500 lines into gestures, keys, captions, timeline,
   levels and events. The panel's places in landscape and full screen were accepted.
   (e) done 2026-12-02, phone-checked: no view binding; unused view code, ConstraintLayout,
   RecyclerView and AppCompat resources removed; detekt and lint baselines pruned without additions;
   `assembleRelease` passes. `PlayerView` and its layouts stay. The baseline profile still names
   a few removed methods until it is regenerated on a device.
   (f) done 2026-12-02: tests for the watched state from the player's options (with an in-memory
   database through `DatabaseHolder.testDatabase`) and for the chapter button; four core tests moved
   from `:app` to plain JVM tests; detekt's duplicate Android pass, lint on test sources and
   buildHealth's release variant dropped. Measured cold: task time 1,774 s to 1,306 s; wall time not
   shown to improve (one run each).
6. The user's device validation (step 5 below).

## Steps

### Step 1: Define `PlaybackController` and `VideoSurface` (`expect`/`actual`)

Define `PlaybackController` + `expect @Composable fun VideoSurface(...)` in `:shared-ui`, and implement the Android `actual` in `:app` wrapping Media3 `PlayerView`/`SurfaceView` inside `AndroidView` (keeping desktop `libmpv` surface compatibility clean).

**Verify**: `./gradlew :shared-ui:compileKotlinJvm :app:compileDebugKotlin` → exit 0.

### Step 2: Implement Player UI, Audio Player, Queue sheet, and Mini-player in `:shared-ui`

Build the video player overlay controls, gestures/brightness/volume HUD, **Music Removal** & **Overload Mute** indicators, **Preferred Speed** picker (1.5× cap while active), **Screen Pin** button, Audio-only player, Queue/Option sheets, and unified draggable Mini-player. Add Roborazzi `@Preview`s (portrait, landscape, tablet, **Overload Mute**, **Allowlist** hiding related videos/comments) and record/inspect goldens.

**Verify**: `./tools/quality/gate.sh full` → exit 0.

### Step 3: Cut over `MainActivity` to pure Compose root

Replace `MainActivity`'s XML/Fragment host with `setContent { TubikApp(...) }`, verifying Picture-in-Picture transitions, **Screen Pin** (`startLockTask`), predictive back from player → mini-player → browse, deep-link **Allowlist** refusal, and background/MediaSession playback.

**Verify**: `./gradlew :app:testDebugUnitTest` → all pass; manual smoke check on Android emulator/device for PiP, rotation, and **Screen Pin**.

### Step 4: Remove legacy Views, XML layouts, and unused dependencies

Delete remaining Fragments, XML layouts, adapters, ViewBinding (`viewBinding.enable = false`), SafeArgs plugin, and unused Android View dependencies from `app/build.gradle.kts` + `gradle/libs.versions.toml`, regenerate `app/gradle.lockfile`, prune baselines, and update `:baselineprofile`.

**Verify**: `./tools/quality/gate.sh full` → exit 0; `./gradlew :app:assembleRelease` → exit 0.

### Step 5: Execute full Android Validation Gate

1. Upgrade-install over v1.3.2 release APK: verify subscriptions, **Series**, **Parent PIN**, watch history, downloads, and settings survive intact.
2. Security audit: verify **Allowlist**, **Parent PIN**, **Screen Pin**, and fail-closed **Music Removal** across seek, toggle, PiP, and offline playback.
3. Run Plan 021 on-device benchmark + 30-minute listening & lip-sync QA on physical hardware.
4. Verify tablet & Chromebook adaptive navigation rail / multi-pane layouts.

**Verify**: `./tools/quality/gate.sh full` → exit 0 with all validation checks documented as passing.

## Test plan

- `:shared-ui:jvmTest`, `:app:testDebugUnitTest`, Roborazzi `@Preview` screenshots.
- Physical Android device upgrade (v1.3.2 → new architecture), 30-minute listening/lip-sync QA, and Plan 021 benchmark.
- Verification: `./tools/quality/gate.sh full` → exit 0.

## STOP conditions

- Any **Music Removal** raw-audio leak or A/V sync drift on PiP, rotation, or seek.
- Any **Allowlist**, **Parent PIN**, or **Screen Pin** security regression.
- Any data loss when upgrading from v1.3.2.
- `:baselineprofile` or `./tools/quality/gate.sh full` failure.

## Done criteria

- [x] Android app runs 100% on `:shared-ui` + `:core-*` + `native/tubik-dsp` with zero legacy XML/Fragment UI, except the agreed Media3 `PlayerView` and its three layouts (`video_player.xml`, `custom_exo_player_view.xml`, `custom_exo_player_view_template.xml`); no fragments are left.
- [x] All unused View dependencies removed and `app/gradle.lockfile` + baselines updated.
- [x] Full Android Validation Gate, partly: on 2026-12-02 the CI-signed release APK upgraded the
  official v1.4.0 install with data intact, and the security checks passed on the user's phone. The
  on-device Music Removal benchmark, the 30-minute listening/lip-sync QA and the tablet/Chromebook
  layouts were not run; the user accepted that risk and released v2.0.0 (95).
- [x] `./tools/quality/gate.sh full` exits 0 (ef6bcf310, 2026-12-02).
- [x] `plans/README.md` status row updated.
