# Plan 026: Compose Multiplatform foundation (`:shared-ui`) and Wave 1 Settings/Safety screens

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat 32af881c8..HEAD -- gradle/libs.versions.toml app/build.gradle.kts app/src/main/java/com/github/libretube/ui/preferences/ app/src/main/java/com/github/libretube/ui/dialogs/`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: L
- **Risk**: MED
- **Depends on**: `plans/020-spike-channel-rules-settings-screen.md`, `plans/024-kmp-build-foundation-and-core-model-data.md`, `plans/025-kmp-core-youtube-sabr-and-domain.md`
- **Category**: architecture
- **Planned at**: commit `32af881c8`, 2026-11-29

## Amendment (2026-11-30)

- **Drift check:** `libs.versions.toml`, `app/build.gradle.kts` and several dialogs changed in 024 and 025. There were still no Compose dependencies, so the plan holds.
- **Previews:** `:shared-ui` previews are scanned by `:app`, whose namespace is a prefix of theirs. Goldens live in `app/src/test/screenshots`.
- **Scanner pin:** ComposablePreviewScanner stays on 0.9.x while Roborazzi is built against it.
- **Reset settings** needs the Parent PIN when one is set (maintainer decision).
- **Channel Rules** is edit-only; unsubscribing drops the Channel Opt-Out.
- **Staging:** the old screens were removed after the maintainer tested build `15bc5831b`.
- **Strings:** `:shared-ui` owns the Settings strings.

- **Locales:** Compose Multiplatform has no qualifier for `es-419` or `en-Shaw`; they fall back to Spanish and English. New Channel Rules strings are English only.
- **Backup/Import:** the page and its pickers are shared. Playlist export outside Settings keeps an Android dialog until Plan 027.
- **PIN goldens** cover the form without its dialog window, which never settles under Robolectric. `SettingsScreenTest` covers the dialogs on the JVM.

## Why this matters

Establishes `:shared-ui` (Compose Multiplatform) with Material 3 adaptive theming, multiplatform string resources, and Roborazzi `@Preview` screenshot coverage, and migrates Wave 1 (Settings, **Parent PIN**, Safety switches, Channel Rules, Backup/Import) into `:app` via `ComposeView` without breaking Waves 2–3.

## Current state

- `gradle/libs.versions.toml` and `app/build.gradle.kts`: zero Compose dependencies; `AGENTS.md` already configures Compose detekt rules and Roborazzi screenshot tests.
- `app/src/main/res/values*/strings.xml`: localized strings across supported locales.
- `app/src/main/java/com/github/libretube/ui/preferences/` and PIN/Backup dialogs: `PreferenceFragmentCompat` + XML preference screens.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Record previews | `./tools/quality/kotlin-android/screenshots.sh record` | goldens generated cleanly |
| Fast gate | `./tools/quality/gate.sh fast` | exit 0 |
| Full gate | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope** (the only files you should modify/create):
- `settings.gradle.kts`, `gradle/libs.versions.toml`, `build-logic/quality/` (Compose Multiplatform + Roborazzi preview wiring for `:shared-ui`; regenerate lockfiles)
- `shared-ui/` (create KMP `androidTarget` + `jvm`: `TubikTheme`, adaptive window-size helpers, Compose Multiplatform string resources for migrated locales, shared KMP ViewModels, Wave 1 screens: **Parent PIN** setup/verify/backoff dialog, Settings root with Lock Settings gate, Safety toggles [**Allowlist**, **Music Removal**, **Screen Pin**], Channel Rules per Plan 020, Backup/Import, General/Player/Downloads/Updates/About settings, and `@Preview` functions + Roborazzi goldens)
- `app/` (host `:shared-ui` Wave 1 screens via `ComposeView` in `SettingsActivity`/`MainActivity`; remove replaced `PreferenceFragmentCompat` classes and preference XMLs)

**Out of scope** (do NOT touch):
- Browse/Library/Downloads Fragments (Plan 027) or Player/Mini-player Fragments (Plan 028)

## Git workflow

- Branch: `arch/026-compose-multiplatform-foundation-and-settings-wave`
- Commit style: `feat(ui): add shared-ui Compose Multiplatform module and migrate Settings and Parent PIN`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Configure `:shared-ui` with Compose Multiplatform and Roborazzi

Add Compose Multiplatform plugin/dependencies to `gradle/libs.versions.toml`, create `:shared-ui` (`androidTarget` + `jvm`), configure `quality-kit.kmp` + Compose detekt rules + Roborazzi `@Preview` test generation, and refresh lockfiles.

**Verify**: `./gradlew :shared-ui:compileKotlinJvm :shared-ui:compileKotlinAndroid` → exit 0; `./tools/quality/gate.sh fast` → exit 0.

### Step 2: Build `TubikTheme`, adaptive helpers, and localized resources

Implement Material 3 `TubikTheme` (light/dark, optional Android dynamic color), `WindowSizeClass` helpers, and migrate Settings/Safety strings across all supported locales into `shared-ui/src/commonMain/composeResources/`.

**Verify**: `./gradlew :shared-ui:generateComposeResClass` → exit 0.

### Step 3: Implement Wave 1 screens & shared KMP ViewModels

Build **Parent PIN** setup/verify/backoff UI, Settings root (enforcing Lock Settings), Safety toggles (**Allowlist**, **Music Removal**, **Screen Pin**), Channel Rules (Plan 020), Backup/Import, and General/Player/Downloads/Updates/About settings in `:shared-ui` backed by `:core-data` and `:core-domain`.

**Verify**: `./gradlew :shared-ui:jvmTest` → all ViewModel & PIN-gating tests pass.

### Step 4: Add Roborazzi `@Preview`s and wire `ComposeView` in `:app`

Add `@Preview` functions (light, dark, large-font, phone & tablet widths) for every Wave 1 screen, run `./tools/quality/kotlin-android/screenshots.sh record`, visually inspect every generated PNG, and wire `SettingsActivity` in `:app` to render `:shared-ui` via `ComposeView`.

**Verify**: `./tools/quality/gate.sh full` → exit 0 with Roborazzi verification passing.

### Step 5: Remove replaced `PreferenceFragmentCompat` screens and preference XMLs

Delete superseded `ui/preferences/` classes and `res/xml/` preference files, and re-run the full gate.

**Verify**: `./tools/quality/gate.sh full` → exit 0.

## Test plan

- `:shared-ui:jvmTest` (ViewModel & **Parent PIN** gating state tests).
- Roborazzi `@Preview` screenshot tests (light, dark, large-font, phone & tablet).
- Verification: `./tools/quality/gate.sh full` → exit 0.

## STOP conditions

- Any **Parent PIN** bypass path (loosening **Allowlist**, **Music Removal**, **Screen Pin**, Lock Settings, **Channel Opt-Out**, unsubscribe, or Backup/Import without PIN when set).
- Uninspected or failing Roborazzi screenshot diffs.
- Any Compose detekt rule suppressed without an inline justification.

## Done criteria

- [ ] `:shared-ui` builds for `androidTarget` and `jvm` with localized Compose resources.
- [ ] Wave 1 Settings, **Parent PIN**, Safety toggles, Channel Rules, and Backup/Import run in `:app` via `ComposeView`.
- [ ] Roborazzi goldens recorded, inspected, and committed.
- [ ] `./tools/quality/gate.sh full` exits 0.
- [ ] `plans/README.md` status row updated.
