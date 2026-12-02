# Plan 030: `:desktopApp` walking skeleton (window, bootstrap, Settings, Parent PIN, packaged run)

> **Executor instructions**: Follow this plan step by step. Run every verification command and
> confirm the expected result before moving to the next step. If anything in "STOP conditions"
> occurs, stop and report. When done, update this plan's row in `plans/README.md`.
>
> **Drift check (run first)**: `git diff --stat 9eeb34476..HEAD -- settings.gradle.kts shared-ui/build.gradle.kts core-data/src/jvmMain core-youtube/src/commonMain/kotlin/com/github/libretube/youtube/YouTubeRuntime.kt app/src/main/java/com/github/libretube/TubikCoreBootstrap.kt`

## Status

- **Priority**: P1
- **Effort**: M
- **Risk**: MEDIUM
- **Depends on**: 028 (done), [ADR-0006](../docs/adr/0006-desktop-distribution-and-platform-scope.md)
- **Category**: architecture
- **Planned at**: commit `9eeb34476`, 2026-12-02

## Why this matters

This is the first end-to-end desktop build. Packaging traps only show up in a packaged app, so they get exposed before any feature work depends on them: jlink modules, bundled-SQLite natives, Compose resources, and the app-data location. It also proves the shared Settings / **Parent PIN** UI (Wave 1) runs unchanged on desktop.

## Current state

- Every `:core-*` module and `:shared-ui` already have a `jvm()` target. `:core-data` has `jvmMain` actuals: `PinCryptoPlatform.jvm.kt`, `FileSettingsStore.kt`, and the Room constructor/`pathToFileUri`.
- `YouTubeRuntime` (core-youtube) has defaults for every hook except `poTokenSessionFactory`, which throws.
- The Android composition lives in `TubikCoreBootstrap.kt` (138 LOC), `AndroidSettingsHost.kt` (137 LOC) and `MainActivity.kt` (271 LOC).
- `shared-ui/gradle.lockfile` pins `desktop-jvm-linux-x64` and `skiko-awt-runtime-linux-x64`. Strict locking will break on non-Linux runners (handled in plan 036; this plan stays Linux-only).

## Scope

**In scope**
- `settings.gradle.kts` (`include(":desktopApp")`)
- New `desktopApp/` with `build.gradle.kts`, `src/jvmMain`, `src/jvmTest`, and `gradle.lockfile`. Use `kotlin("jvm")` or KMP `jvm()`, whichever the quality-kit convention plugins support; prefer `quality-kit.kmp` with `jvm()` only.
- `gradle/libs.versions.toml` (Compose desktop plugin alias, if missing)
- `:shared-ui` only for a `PlatformDefaults`/capability flag that hides **Screen Pin** and other Android-only settings rows on desktop
- `baselines/coverage.json` (only to add the new module at its measured value; never lower an existing entry)

**Out of scope**: browse/feed glue (031), PoToken (032), playback (033/034), downloads (035), installers and CI (036).

## Steps

1. **Module.** Create `:desktopApp` applying Compose Multiplatform plus the Compose compiler. Add `compose.desktop { application { mainClass = "com.github.libretube.desktop.MainKt"; nativeDistributions { packageName = "Tubik"; modules(...) } } }`. Add the jlink modules found in step 5 (expect `java.sql`, `jdk.unsupported`, `java.net.http`, `jdk.crypto.ec`).
2. **App data.** Add `DesktopPaths`: `%APPDATA%\Tubik` on Windows, `~/Library/Application Support/Tubik` on macOS, `$XDG_DATA_HOME/tubik` (falling back to `~/.local/share/tubik`) on Linux. Use it for the Room DB file (`BundledSQLiteDriver`), `FileSettingsStore`, and caches.
3. **Bootstrap.** Add `DesktopBootstrap.initialize()`, mirroring `TubikCoreBootstrap` without Android:
   - logger: slf4j-simple or stdout, whichever adds no new CVEs
   - `transportParameters = DefaultTransportParametersProvider` (ADR-0006)
   - `supportsWebViewProvider = { false }` until 032
   - `DomainRuntime.databaseProvider`
4. **Window.** `application { Window(title = "Tubik") { TubikTheme { SettingsHost(...) } } }`: render the shared Settings with a desktop `SettingsHost` implementation. Hide **Screen Pin** through the capability flag. Covers Parent PIN set, verify and backoff, and the **Allowlist** and **Music Removal** switches (persisted only, no effect yet).
5. **Packaged run.** `./gradlew :desktopApp:runDistributable`. Then run `./gradlew :desktopApp:suggestRuntimeModules` and add what it prints. Also run `:desktopApp:createReleaseDistributable` (ProGuard), and add keep rules for Room, kotlinx-serialization, NewPipeExtractor (Rhino), and protobuf-lite.
6. **Tests.**
   - A `jvmTest` that boots `DesktopBootstrap` against a temp app-data dir, creates the DB, sets a **Parent PIN**, and verifies it.
   - A test that `DesktopPaths` resolves each OS branch from injected env/properties.
7. **Gate.**
   - `./tools/quality/gate.sh fast`, then `full`.
   - Fix detekt and `buildHealth` advice in the new module.
   - Add `desktopApp` to the coverage baseline at its measured value.

## Verification

| Check | Command | Expected |
|---|---|---|
| Packaged run (Linux/WSLg) | `./gradlew :desktopApp:runDistributable` | window opens; setting a PIN survives restart |
| ProGuard build | `./gradlew :desktopApp:createReleaseDistributable` | BUILD SUCCESSFUL; the app in `build/compose/binaries/main-release/app` launches |
| Gates | `./tools/quality/gate.sh fast` then `full` | exit 0 |

WSL note: if no display is available (no WSLg), verify with the jvmTest plus a headless `createDistributable` and a `--version`/smoke main flag, and say so in the report.

## STOP conditions

- `:shared-ui` needs Android-only types to render Settings on JVM. Report which ones; that is plan 031's hoist work.
- Compose desktop or a new dependency adds an osv finding without a fix.
- Android goldens change. This plan must not alter Android UI apart from the capability flag, which defaults to Android's current behavior.

## Execution notes (2026-12-02)

- **Screen Pin:** `SettingsHost.supportsScreenPin` defaults to `true`, so Android is unchanged (goldens pass), and `DesktopSettingsHost` sets it to `false`.
- **Allowlist:** the desktop bootstrap wires `AllowlistMediaServiceRepository`. A test checks it, and a deliberate break (plain `NewPipeMediaServiceRepository`) made that test fail.
- **Runtime modules:** `java.instrument`, `java.net.http`, `jdk.dynalink`, `jdk.unsupported`, plus `jdk.crypto.ec` for TLS.
- **Release build:** ProGuard needs `desktopApp/proguard-rules.pro`. It shrinks only; obfuscation is off. Both `createDistributable` and `createReleaseDistributable` start under WSLg (OpenGL falls back to software) and create the DB and settings in `$XDG_DATA_HOME/tubik`.
- **Not verified:** the window was never seen. WSLg refuses root-window capture, so Settings content is checked by `DesktopSettingsTest` instead.
- **buildHealth:** the Compose `-desktop` redirect exclusions follow the `:shared-ui` precedent. The Guava constraint for `ui-test-junit4` is copied from `:shared-ui`.
- **Coverage:** baseline 36.94 (`Main.kt` is not unit-tested).

## Git workflow

Branch `desktop/030-walking-skeleton`; commit style `feat(desktop): …`. Do not push.
