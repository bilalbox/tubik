# Plan 038: Harden desktop OTA updater and Desktop Allowlist / URI enforcement

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat ccbaf0d1d..HEAD -- desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopUpdater.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopUpdateCheck.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopTubikPlatform.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopBrowse.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopAboutHost.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopVideoSession.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopItemResolver.kt desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: M
- **Risk**: LOW
- **Depends on**: none
- **Category**: security
- **Planned at**: commit `ccbaf0d1d`, 2026-12-13

## Why this matters

Four desktop security boundaries have gaps compared to Android:
1. `DesktopUpdater` resolves remote `artifact.name` directly into `updatesDir` and passes it to `msiexec`/`open`/`xdg-open` without filename sanitization, extension allowlisting, or path confinement.
2. `DesktopUpdateChecker` reuses the shared `OkHttpClient` without disabling SSL-downgrade redirects, verifying the final post-redirect URL host, or bounding manifest/artifact byte sizes.
3. `DesktopItemResolver.resolveOffline` plays downloaded videos without checking whether the channel is still an **Allowed Channel** under the **Allowlist**.
4. `DesktopOutside.openLink`/`showImage`/`copy` forward arbitrary URI schemes (not just `http`/`https`) to `Desktop.getDesktop().browse(...)` and allow escaping the **Allowlist** from video descriptions, About links, and update banners without **Parent PIN** authorization.

## Current state

- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopUpdater.kt:82-85, 128-130` — unsanitized remote filename resolved into `updatesDir`:
  ```kotlin
  fun artifactFileName(selected: SelectedDesktopArtifact, version: String): String =
      selected.artifact.name.takeIf { it.isNotBlank() }
          ?: selected.artifact.url.substringAfterLast('/').takeIf { it.isNotBlank() }
          ?: "Tubik-$version-${selected.key}"
  ```
  `DesktopUpdater.kt:128-129`:
  ```kotlin
  val target =
      updatesDir.resolve(DesktopUpdateInstaller.artifactFileName(selected, manifest.version))
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopUpdateCheck.kt:159-163, 234-249, 267-286` — shared client without HTTPS-only interceptor or post-redirect host check, and unbounded `copyWithProgress`:
  ```kotlin
  private val http: OkHttpClient =
      NewPipeExtractorInstance.httpClient
          .newBuilder()
          .callTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
          .build(),
  ```
- **Exemplar** (`app/src/main/java/com/github/libretube/updater/AppUpdater.kt:642-656` — Android's OTA HTTP client):
  ```kotlin
  fun buildHttpClient(): OkHttpClient =
      OkHttpClient.Builder()
          .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
          .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
          .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
          .followRedirects(true)
          .followSslRedirects(false)
          .addNetworkInterceptor { chain ->
              val request = chain.request()
              if (!request.url.isHttps) {
                  throw IOException("Refusing non-HTTPS OTA request: ${request.url}")
              }
              chain.proceed(request)
          }
          .build()
  ```
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopItemResolver.kt:38-52` — `resolveOffline` fetches `findDownload(request.videoId)` with no `AccessControl.snapshot().isChannelAllowed(entry.download.uploaderUrl)` check.
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopTubikPlatform.kt:90-101` — `DesktopOutside` has no scheme check and no `ProtectedAction.OpenExternalLink` authorization:
  ```kotlin
  class DesktopOutside(private val onNotice: (String) -> Unit) : Outside {
      override fun copy(text: String) {
          Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
          onNotice("Copied")
      }

      override fun openLink(url: String) {
          runCatching { Desktop.getDesktop().browse(URI(url)) }
              .onFailure { onNotice(it.message ?: "Could not open link") }
      }

      override fun showImage(url: String) = openLink(url)
  ```
- **Domain constraints (`GLOSSARY.md` & `ADR-0006`)**:
  - **Allowlist**: "A switch that hides all content not from an **Allowed Channel** across every surface."
  - **Parent PIN**: "The parent code that gates Settings and any action that could weaken the **Allowlist**, **Music Removal**, or **Screen Pin**."
  - By-design per ADR-0006 (do NOT change): unsigned desktop installers, no Screen Pin on desktop, plain `settings.json`/`auth.json` in user data dir.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Desktop tests | `./gradlew :desktopApp:jvmTest --no-daemon` | exit 0, all tests pass |
| Format fix | `./tools/quality/kotlin-android/run-format.sh --fix` | exit 0 |
| Fast gate (required) | `./tools/quality/gate.sh fast` | exit 0 |

## Scope

**In scope**:
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopUpdater.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopUpdateCheck.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopTubikPlatform.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopBrowse.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/DesktopAboutHost.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopVideoSession.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopItemResolver.kt`
- `desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopPlayerLayer.kt`
- Tests in `desktopApp/src/jvmTest/kotlin/com/github/libretube/desktop/`

**Out of scope**:
- Android `AppUpdater.kt`, `OfflinePlayerService.kt`, `LinkOpener.kt` (read-only exemplars only)
- Unsigned desktop packaging or encrypting desktop `settings.json` (ADR-0006)

## Git workflow

- Branch: `advisor/038-harden-desktop-ota-and-allowlist`
- Commit style: conventional commits, e.g. `fix(desktop): confine OTA artifact paths and enforce redirect checks`, `fix(desktop): enforce Allowlist on offline playback and external links`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Sanitize and confine OTA artifact filenames in `DesktopUpdater`

In `DesktopUpdater.kt`:
1. Add an expected-extension mapping per artifact key:
   - `"windows-msi"` -> `".msi"`
   - `"windows-zip"` -> `".zip"`
   - `"macos-arm64"`, `"macos-x64"` -> `".dmg"`
   - `"linux-deb"` -> `".deb"`
   - `"linux-tar"` -> `".tar.gz"`
2. Update `DesktopUpdateInstaller.artifactFileName(selected, version)`:
   - Accept candidate from `selected.artifact.name` (or URL last path segment) ONLY if it matches `^[A-Za-z0-9._-]+$`, does NOT start with `.`, does NOT contain `..`, and ends with the expected extension for `selected.key`.
   - Otherwise fall back to `"Tubik-${safeVersion}-${selected.key}${expectedExt}"` (sanitizing `version` to `[A-Za-z0-9._-]`).
3. In `DesktopUpdateController.downloadAndInstall()` and `launchInstaller()`, verify `val base = updatesDir.normalize()` and `val resolved = target.normalize(); require(resolved.startsWith(base) && resolved != base)` before writing or launching.

**Verify**: `./gradlew :desktopApp:jvmTest --tests "*DesktopUpdaterTest*" --no-daemon` → exit 0.

### Step 2: Enforce OTA redirect host/HTTPS validation and byte caps in `DesktopUpdateCheck`

In `DesktopUpdateCheck.kt`:
1. Add a helper `DesktopUpdateManifests.buildHttpClient(): OkHttpClient` modeled after `AppUpdater.buildHttpClient()` with `followRedirects(true)`, `followSslRedirects(false)`, and an HTTPS-only network interceptor (`if (!request.url.isHttps) throw IOException(...)`), and use it as the default `http` client in `DesktopUpdateChecker`.
2. In `fetchAndEvaluate()`:
   - Check `response.request.url` is HTTPS and matches `DesktopUpdateManifests.ALLOWED_HOST` (or the configured URL's host if injected for tests) after redirects.
   - Read the manifest body with a size cap (e.g., `MAX_MANIFEST_BYTES = 1L * 1024 * 1024`), failing with `IOException` if exceeded.
3. In `downloadVerified()`:
   - Check `response.request.url` after redirects with `DesktopUpdateManifests.isAllowedArtifactUrl(response.request.url.toString())` (or allow test localhost when `http` is injected). Note: `DesktopUpdateCheckerTest` uses `MockWebServer` on `http://localhost` or custom URLs — check how existing `DesktopUpdateCheckTest` constructs `DesktopUpdateChecker` and preserve testability (e.g. only enforce HTTPS/host when using the default client or via an injectable `isAllowedUrl` / `http` constructor param).
   - Enforce `MAX_ARTIFACT_BYTES = 512L * 1024 * 1024` inside `copyWithProgress` (and reject `body.contentLength() > MAX_ARTIFACT_BYTES`), deleting `.part` on failure.

**Verify**: `./gradlew :desktopApp:jvmTest --tests "*DesktopUpdateCheckTest*" --no-daemon` → exit 0.

### Step 3: Enforce Allowlist on desktop offline playback

In `DesktopItemResolver.kt` and `DesktopPlayerLayer.kt`:
1. Pass `accessControl: AccessControl` (or `isChannelAllowed: (String?) -> Boolean`) into `DesktopItemResolver`.
2. In `DesktopItemResolver.resolveOffline(request, channelOptOut)`: after `findDownload(request.videoId)` succeeds, check `isChannelAllowed(entry.download.uploaderUrl)`. If `false`, throw `IllegalStateException` (e.g. `"Channel is not in your Allowed Channels"`), refusing playback.

**Verify**: `./gradlew :desktopApp:jvmTest --tests "*DesktopItemResolverTest*" --no-daemon` → exit 0.

### Step 4: Enforce `http`/`https` scheme allowlist and `ProtectedAction.OpenExternalLink` on desktop links/clipboard

In `DesktopTubikPlatform.kt`, `DesktopVideoSession.kt`, `DesktopBrowse.kt`, and `DesktopAboutHost.kt`:
1. In `DesktopOutside.openLink(url)`:
   - Parse `URI(url)` and require `uri.scheme?.lowercase() in setOf("http", "https")` and `!uri.host.isNullOrBlank()`; otherwise notify `"Blocked unsafe link"` and return without calling `Desktop.getDesktop().browse(...)`.
2. Wire an optional authorization callback (e.g. `authorizeExternal: (action: () -> Unit) -> Unit`) into `DesktopOutside` (defaulting to direct execution in unit tests where no PIN controller is attached, and wired in `DesktopTubikPlatform` / `Main.kt` to `AccessControl.authorize(ProtectedAction.OpenExternalLink, ...)` + desktop `ParentPinController` prompt).
3. Route `DesktopOutside.openLink`, `DesktopOutside.showImage`, and `DesktopOutside.copy` through `authorizeExternal` so when **Allowlist** is on, external links/clipboard require **Parent PIN** (or are blocked if no PIN is set, matching `AccessControl` policy).

**Verify**: `./gradlew :desktopApp:jvmTest --no-daemon` → exit 0.

### Step 5: Add security unit tests and run fast gate

**Verify**: `./tools/quality/kotlin-android/run-format.sh --fix && ./tools/quality/gate.sh fast` → exit 0.

## Test plan

- `DesktopUpdaterTest.kt`: test `artifactFileName` with `../../evil`, `foo/bar.exe`, `.hidden`, wrong extension `.exe` for `windows-msi`, and verify path confinement inside `updatesDir`.
- `DesktopUpdateCheckTest.kt`: use `MockWebServer` to verify off-host redirect rejection, manifest > 1 MiB rejection, and artifact > cap rejection with `.part` cleanup.
- `DesktopItemResolverTest.kt`: verify `resolveOffline` rejects a downloaded video whose `uploaderUrl` is not in `AllowedSnapshot`.
- New/existing `DesktopOutsideTest.kt`: verify `file://`, `javascript:`, `smb://` URIs are rejected, and `openLink`/`copy` invoke `authorizeExternal` when Allowlist is enabled.
- Verification: `./gradlew :desktopApp:jvmTest --no-daemon` → all pass.

## Done criteria

- [ ] `DesktopUpdater` sanitizes artifact names, enforces per-key extensions, and confines paths to `updatesDir`
- [ ] `DesktopUpdateChecker` uses `followSslRedirects(false)`, HTTPS interceptor, post-redirect host check, and manifest/artifact byte caps
- [ ] `DesktopItemResolver.resolveOffline` enforces `isChannelAllowed`
- [ ] `DesktopOutside` enforces `http`/`https` scheme and `ProtectedAction.OpenExternalLink`
- [ ] `./gradlew :desktopApp:jvmTest --no-daemon` and `./tools/quality/gate.sh fast` exit 0
- [ ] `plans/README.md` status row for `038` updated to `DONE`

## STOP conditions

Stop and report back (do not improvise) if:
- The excerpts in "Current state" do not match live code at `HEAD`.
- Existing `DesktopUpdateCheckTest` relies on `http://localhost` `MockWebServer` and cannot be cleanly accommodated without weakening production HTTPS enforcement (if so, design a clean constructor seam and verify production default uses `buildHttpClient()`).
- A verification command fails twice.

## Maintenance notes

- If new desktop installer artifact keys (e.g., `linux-appimage`, `linux-flatpak`) are added in `DesktopUpdater`, update the extension allowlist map in `DesktopUpdateInstaller` in lockstep.
- Keep `DesktopOutside`'s `http`/`https` check aligned with Android's `LinkOpener.kt`.
