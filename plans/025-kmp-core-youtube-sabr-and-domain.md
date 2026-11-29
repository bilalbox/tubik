# Plan 025: Extract `:core-youtube` (NewPipe + SABR + PoToken) and `:core-domain`

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat 32af881c8..HEAD -- app/src/main/java/com/github/libretube/api/ app/src/main/java/com/github/libretube/player/parser/ app/src/main/java/com/github/libretube/player/manifest/ app/src/main/java/com/github/libretube/repo/ app/src/main/java/com/github/libretube/util/AccessControl.kt`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: L
- **Risk**: MED
- **Depends on**: `plans/012-fix-sabr-client-concurrency-and-download-resume.md`, `plans/018-decompose-player-god-classes.md`, `plans/024-kmp-build-foundation-and-core-model-data.md`
- **Category**: architecture
- **Planned at**: commit `32af881c8`, 2026-11-29

## Why this matters

Moves YouTube extraction (`NewPipeExtractor`, `SabrClient`, `PoTokenGenerator` interface, SponsorBlock/DeArrow/RYD) and all Tubik domain policies (**Allowlist**, **Series**, **Episodes**, **Feed Scope**, **Channel Opt-Out**, **Preferred Speed**, playback queue/state) into KMP modules (`:core-youtube`, `:core-domain`)—leaving `:app` with only thin Android adapters and proving JVM portability via `:core-youtube:jvmTest`.

## Current state

- `app/src/main/java/com/github/libretube/player/parser/SabrClient.kt` and `player/manifest/`: largely pure JVM Kotlin, coupled only to `android.util.Log`, `android.net.Uri`/`Base64`, and Media3 `MimeTypes`/`Format`/`DefaultBandwidthMeter`/`C`.
- `app/src/main/proto/`: SABR/UMP protobuf definitions.
- `app/src/main/java/com/github/libretube/api/{NewPipeMediaServiceRepository,AllowlistMediaServiceRepository,ExternalApi,poToken/PoTokenGenerator}.kt`.
- `app/src/main/java/com/github/libretube/repo/{LocalFeedRepository,SeriesRepository,Episodes,LocalUserDataRepository}.kt` and `util/{AccessControl,ChannelSettingSet,PlayingQueue}.kt`.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| KMP core tests | `./gradlew :core-youtube:jvmTest :core-domain:jvmTest` | BUILD SUCCESSFUL, all pass |
| Fast gate | `./tools/quality/gate.sh fast` | exit 0 |
| Full gate | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope** (the only files you should modify/create):
- `settings.gradle.kts`, `gradle/libs.versions.toml` (register `:core-youtube` and `:core-domain`)
- `core-youtube/` (create KMP `androidTarget` + `jvm`: protos, pure-JVM `SabrClient` + `UmpParser` + `SabrManifest`, `NewPipeMediaServiceRepository`, `OkHttp` downloader, `ExternalApi`, `PoTokenGenerator` depending only on `WebPoTokenSession`)
- `core-domain/` (create KMP `androidTarget` + `jvm`: `AccessControl`, `AllowlistMediaServiceRepository`, `LocalFeedRepository`, `SeriesRepository`, `Episodes`, `LocalUserDataRepository`, `ChannelSettingSet`, `PlaybackPolicy`, `PlayingQueue`)
- `app/` (keep thin Android adapters: `PoTokenWebView : WebPoTokenSession`, `SabrMediaSource` / `DefaultSabrChunkSource`, `MediaSessionService`, `DownloadService`, `NotificationWorker`, `AppUpdater`, **Screen Pin**; update callers and lockfiles)

**Out of scope** (do NOT touch):
- Compose Multiplatform UI or Android XML/Fragments (Plans 026–028)
- `native/tubik-dsp` internals (Plans 022–023)

## Git workflow

- Branch: `arch/025-kmp-core-youtube-sabr-and-domain`
- Commit style: `refactor(kmp): extract core-youtube (SABR/NewPipe) and core-domain modules`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Create `:core-youtube` and decouple `SabrClient` & `PoTokenGenerator`

Move `app/src/main/proto/` and `player/parser/` + `player/manifest/` into `:core-youtube`, replacing `android.util.Log`, `Uri`/`Base64`, and Media3 `Format`/`MimeTypes`/`DefaultBandwidthMeter` with pure-Kotlin/JVM types (`SabrFormat`, `BandwidthEstimator`, logger interface). Move `NewPipeMediaServiceRepository`, `ExternalApi`, and `PoTokenGenerator` (injecting `WebPoTokenSession` factory and clock/coroutine seams).

**Verify**: `./gradlew :core-youtube:compileKotlinJvm :core-youtube:compileKotlinAndroid` → exit 0 with zero `android.*` or `androidx.media3.*` imports in `:core-youtube`.

### Step 2: Create `:core-domain` for Allowlist, Series, Episodes, and PlaybackPolicy

Move `AccessControl`, `AllowlistMediaServiceRepository`, `LocalFeedRepository`, `SeriesRepository`, `Episodes`, `LocalUserDataRepository`, `ChannelSettingSet`, `PlaybackPolicy` (**Preferred Speed** 1.5× cap, **Channel Opt-Out**, audio-only default), and `PlayingQueue` into `:core-domain`.

**Verify**: `./gradlew :core-domain:compileKotlinJvm :core-domain:compileKotlinAndroid` → exit 0.

### Step 3: Migrate unit tests to `:core-youtube:jvmTest` and `:core-domain:jvmTest`

Move existing unit tests for **Allowlist**, **Series**, **Feed Scope**, **Episodes**, `SabrClient`, and `PoTokenGenerator` into `:core-youtube/src/jvmTest/` and `:core-domain/src/jvmTest/`.

**Verify**: `./gradlew :core-youtube:jvmTest :core-domain:jvmTest` → all pass on plain JVM.

### Step 4: Wire `:app` adapters

Update `:app`'s `PoTokenWebView`, `SabrMediaSource`/`DefaultSabrChunkSource`, `DownloadService`, and UI callers to depend on `:core-youtube` and `:core-domain` (if the stashed `spikes/windows-player` is restored later, it can depend on `:core-youtube` + `native/tubik-dsp` directly).

**Verify**: `./tools/quality/gate.sh full` → exit 0.

## Test plan

- `:core-youtube:jvmTest`, `:core-domain:jvmTest`.
- `:app` unit + Roborazzi tests.
- Verification: `./tools/quality/gate.sh full` → exit 0.

## STOP conditions

- Any **Allowlist** enforcement gap in `AllowlistMediaServiceRepository` (disallowed channel search, playback, or **Series** leakage).
- Any SABR playback or download resume regression on Android.
- Any `android.*` or `androidx.media3.*` import remaining in `:core-youtube` or `:core-domain`.

## Done criteria

- [ ] `:core-youtube` and `:core-domain` compile for `androidTarget` and `jvm` with zero Android/Media3 imports.
- [ ] All `:core-youtube:jvmTest` and `:core-domain:jvmTest` tests pass.
- [ ] `./tools/quality/gate.sh full` exits 0.
- [ ] `plans/README.md` status row updated.
