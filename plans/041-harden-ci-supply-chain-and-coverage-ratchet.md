# Plan 041: Harden CI/release supply chain, close desktop CI gaps, add `website/_headers`, and re-baseline coverage

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat ccbaf0d1d..HEAD -- .github/workflows/ .github/actions/ website/ gradle/libs.versions.toml desktopApp/build.gradle.kts desktopApp/gradle.lockfile baselineprofile/src/main/java/com/github/libretube/baselineprofile/BaselineProfileGenerator.kt baselines/coverage.json`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P2
- **Effort**: M
- **Risk**: LOW
- **Depends on**: `plans/037-fix-desktop-music-removal-and-jni-close-race.md`, `plans/038-harden-desktop-ota-and-allowlist.md`, `plans/039-fix-desktop-player-lifecycle-and-clock.md`, `plans/040-fix-download-engine-race-and-tests.md` (soft — recommended after 037–040 so `baselines/coverage.json` locks in their new tests)
- **Category**: security
- **Planned at**: commit `ccbaf0d1d`, 2026-12-13

## Why this matters

Several build, CI, and supply-chain gaps weaken Tubik's security and regression posture:
1. Release workflows with signing keys, R2 secrets, and Cloudflare tokens reference mutable GitHub Action tags (`@v4`, `@v6`, `@v3`) and unpinned `npx --yes wrangler@4`, and `desktop-release.yml` grants `permissions: contents: write` to every job instead of only the `release` job.
2. `website/` (`tubik.23p.dev`, also serving `/updates/latest.json`) has no Cloudflare Pages `_headers` file for CSP, `X-Frame-Options`, `X-Content-Type-Options`, or update-manifest cache revalidation.
3. `.github/workflows/ci.yml` skips `osv-scanner`, `buildHealth`, and `check-baseline-growth` on `scope=desktop` PRs, while `desktop-release.yml` uses `continue-on-error: true` on the Windows DSP JNI build even for tagged releases.
4. `desktopApp/build.gradle.kts` hardcodes 6 Compose/Lifecycle/Skiko versions outside `gradle/libs.versions.toml`, `BaselineProfileGenerator` still waits on a deleted XML `By.res("bottomNav")` view, and `baselines/coverage.json` still has stale `11–17%` floors vs `~46–49%` actual coverage.

## Current state

- `.github/workflows/desktop-release.yml:20-21` — top-level `permissions: contents: write` applies to all jobs (`package`, `release`, `republish-manifest`). Lines `73-81` and `147-159` set `continue-on-error: true` on Windows DSP JNI build and Windows smoke.
- `.github/actions/deploy-pages/action.yml:19` — runs `npx --yes wrangler@4 pages deploy website ...` with `CLOUDFLARE_API_TOKEN` in env.
- `.github/workflows/ci.yml:60-75` — `check-baseline-growth` (line 61) and `setup-osv-scanner` (line 64) only run when `scope == 'full'`, skipping `scope == 'desktop'`.
- `website/` — contains `index.html`, `styles.css`, `stats.js`, `privacy/`, `assets/`, `updates/`, with no `_headers` file.
- `desktopApp/build.gradle.kts:84-89, 111` — hardcodes `org.jetbrains.compose.animation:animation:1.12.2`, `animation-core:1.12.2`, `ui-tooling-preview-desktop:1.12.2`, `org.jetbrains.skiko:skiko-awt:0.150.2`, `androidx.lifecycle:lifecycle-runtime-desktop:2.11.1`, `org.jetbrains.compose.ui:ui-util:1.12.2`.
- `baselineprofile/src/main/java/com/github/libretube/baselineprofile/BaselineProfileGenerator.kt:79` — `device.wait(Until.hasObject(By.res("bottomNav")), START_SCREEN_TIMEOUT_MS)`.
- `baselines/coverage.json:4-48` — stale floors (`app: 12.05`, `desktopApp: 11.94`, `core-downloads: 17.0`).

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| Regenerate desktop lockfile | `./gradlew :desktopApp:dependencies --write-locks --no-daemon` | exit 0 |
| Update coverage ratchet | `./tools/quality/run-coverage-ratchet.sh --update` | exit 0 |
| Full gate (required) | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope**:
- `.github/workflows/ci.yml`, `build-release.yml`, `desktop-release.yml`, `codeql.yml`, `deploy-website.yml`, `desktop-youtube-canary.yml`, `update-download-stats.yml`
- `.github/actions/deploy-pages/action.yml`, `.github/actions/setup-android/action.yml` (and any other composite action with external `uses:`)
- `website/_headers` (create)
- `gradle/libs.versions.toml`, `desktopApp/build.gradle.kts`, `desktopApp/gradle.lockfile`
- `baselineprofile/src/main/java/com/github/libretube/baselineprofile/BaselineProfileGenerator.kt`
- `baselines/coverage.json`

**Out of scope**:
- `tools/quality/` vendored scripts (do not modify)
- Regenerating `app/src/release/generated/baselineProfiles/baseline-prof.txt` (requires an API 33+ emulator/device)

## Git workflow

- Branch: `advisor/041-harden-ci-supply-chain-and-coverage-ratchet`
- Commit style: conventional commits, e.g. `ci: pin actions to commit SHAs and tighten desktop CI gates`, `chore(deps): move desktopApp hardcoded versions to catalog`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Pin GitHub Actions + `wrangler` and scope `desktop-release.yml` permissions

1. Resolve the exact 40-character commit SHA for every external `uses: owner/repo@vX` (and `uses: owner/repo/path@vX`) across `.github/workflows/*.yml` and `.github/actions/*/action.yml` (e.g. via `gh api repos/<owner>/<repo>/git/ref/tags/<tag>` or `git ls-remote`). Replace each mutable tag with `<sha> # <tag>`.
2. In `.github/actions/deploy-pages/action.yml:19`, replace `wrangler@4` with an exact `wrangler@<X.Y.Z>` version (check latest `4.x` via `npm view wrangler version`).
3. In `.github/workflows/desktop-release.yml:20-21`, change top-level `permissions:` to `contents: read` and add `permissions: contents: write` on the `release` job only.

**Verify**: `git grep -E 'uses:\s+[^./].*@v[0-9]' .github/` → exits 1 (zero matches).

### Step 2: Add `website/_headers`

Create `website/_headers`:
```text
/*
  Content-Security-Policy: default-src 'self'; connect-src https://tubik-releases.23p.dev; frame-ancestors 'none'; base-uri 'self'; object-src 'none'
  X-Content-Type-Options: nosniff
  X-Frame-Options: DENY
  Referrer-Policy: no-referrer

/updates/latest.json
  Cache-Control: public, max-age=0, must-revalidate
```
(Verify `website/index.html`, `website/privacy/index.html`, and `website/stats.js` do not use inline `<script>`/`<style>` or external origins before finalizing; if inline styles/scripts exist, adjust CSP or report in STOP conditions.)

**Verify**: `test -f website/_headers` → exits 0.

### Step 3: Close `scope=desktop` CI gaps and tighten Windows DSP release check

1. In `.github/workflows/ci.yml:60-75`:
   - Allow `check-baseline-growth` (on PRs) and `setup-osv-scanner` to run for `scope == 'desktop'` as well as `scope == 'full'`.
   - In the `Desktop-only quality gate` step (`scope == 'desktop'`), also run `./tools/quality/run-vuln-scan.sh` and `./gradlew :desktopApp:projectHealth --no-daemon` (or `buildHealth`).
2. In `.github/workflows/desktop-release.yml:73-81, 147-159`:
   - Change `continue-on-error: true` on `Build host DSP JNI (Windows)` and Windows packaged smoke to `continue-on-error: ${{ github.ref_type != 'tag' }}` so manual `workflow_dispatch` experiments stay non-blocking while tagged `desktop-v*` releases fail if Windows DSP is broken.

**Verify**: `python3 -c 'import yaml, glob; [yaml.safe_load(open(f)) for f in glob.glob(".github/workflows/*.yml")]'` → exits 0.

### Step 4: Move hardcoded `desktopApp` versions to `libs.versions.toml` and fix `BaselineProfileGenerator`

1. In `gradle/libs.versions.toml`, add `skiko = "0.150.2"` under `[versions]` and library entries for `compose-multiplatform-animation`, `compose-multiplatform-animation-core`, `compose-multiplatform-ui-tooling-preview-desktop`, `compose-multiplatform-ui-util`, `skiko-awt`, and `lifecycle-runtime-desktop` referencing `composeMultiplatform`, `skiko`, and `lifecycle`.
2. Replace the 6 hardcoded strings in `desktopApp/build.gradle.kts:84-89, 111` with `libs.*` references, then run `./gradlew :desktopApp:dependencies --write-locks --no-daemon`.
3. Update `BaselineProfileGenerator.kt:79` to wait for the Compose bottom navigation bar (check `shared-ui` bottom bar `testTag` / `contentDescription` / semantics first; e.g. `By.desc(...)` or add/use existing tag) instead of deleted XML `By.res("bottomNav")`.

**Verify**: `./gradlew :desktopApp:jvmTest :baselineprofile:compileDebugAndroidTestKotlin --no-daemon` → exit 0.

### Step 5: Run full gate and re-baseline `baselines/coverage.json`

1. Run `./tools/quality/gate.sh full` to generate fresh Kover XML reports.
2. Run `./tools/quality/run-coverage-ratchet.sh --update` to update `baselines/coverage.json` to current measured levels.
3. Re-run `./tools/quality/gate.sh full` → exit 0.

## Test plan

- YAML syntax check on all `.github/workflows/*.yml` and `.github/actions/*/action.yml`.
- Action SHA-pinning grep check (`git grep -E 'uses:\s+[^./].*@v[0-9]' .github/` returns 0 matches).
- Full quality gate (`./tools/quality/gate.sh full`) including `osv-scanner`, `buildHealth`, `desktopApp:jvmTest`, and coverage ratchet.

## Done criteria

- [ ] All external GitHub Actions in `.github/` pinned to 40-char commit SHAs; `wrangler` pinned to exact version; `desktop-release.yml` uses `contents: read` at top level
- [ ] `website/_headers` created
- [ ] `.github/workflows/ci.yml` runs OSV + `projectHealth` + baseline-growth on `scope=desktop`; `desktop-release.yml` fails tagged releases if Windows DSP fails
- [ ] `desktopApp/build.gradle.kts` uses `libs.*` for all 6 previously hardcoded deps and `desktopApp/gradle.lockfile` is updated
- [ ] `BaselineProfileGenerator.kt` no longer references `By.res("bottomNav")`
- [ ] `baselines/coverage.json` ratcheted to current coverage and `./tools/quality/gate.sh full` exits 0
- [ ] `plans/README.md` status row for `041` updated to `DONE`

## STOP conditions

Stop and report back (do not improvise) if:
- `website/index.html` or `website/privacy/index.html` relies on inline scripts/styles that would be blocked by the strict CSP in `website/_headers`.
- `:desktopApp:dependencies --write-locks` introduces unexpected major version changes.
- `./tools/quality/gate.sh full` fails twice.

## Maintenance notes

- Dependabot/Renovate updates for GitHub Actions will update the pinned commit SHAs alongside the `# vX.Y.Z` comment.
- Re-run `./gradlew :app:generateReleaseBaselineProfile` on an API 33+ emulator in a follow-up to refresh `baseline-prof.txt`.
