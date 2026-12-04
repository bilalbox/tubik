# Plan 036: Desktop installers, CI matrix, `desktop-v*` releases and website downloads

> **Executor instructions**: as in plan 030. Never push a tag without explicit user confirmation.

## Status

- **Priority**: P1
- **Effort**: L
- **Risk**: MEDIUM (release automation)
- **Depends on**: 030. The workflow can land early and produce artifacts from the skeleton; the public release waits for 034.
- **Category**: release
- **Planned at**: commit `9eeb34476`, 2026-12-02
- **Progress**: steps 1–4 done locally. Linux matrix stand-in proven on this host: `:app:buildHostTubikDspJni` + `:desktopApp:packageReleaseDeb` → `tubik_0.1.0_amd64.deb` (121 MB) + `desktop_packaged_smoke.sh --release` (db/version/dsp 64 ms/clip decode). Tag-isolation dry-run in gate. Website parental/kiosk + contrast. **Still blocked on user push:** Windows/macOS runners via `workflow_dispatch` + optional `desktop-v*` tag. Step 5 Homebrew optional.
- **2026-12-04: macOS deferred** (user decision) until it can be tested on a Mac. The matrix ships Linux and Windows only; the website drops the macOS buttons and Open Anyway note. ONNX Runtime ≥ 1.24 has no `osx-x86_64` library (1.23.2 is the last), so Intel Macs need a pinned ORT or a dropped target when macOS returns.

## Decisions this implements ([ADR-0006](../docs/adr/0006-desktop-distribution-and-platform-scope.md))

| OS | Artifacts | Signing |
|---|---|---|
| Windows x64 | `.msi` + portable `.zip` | none (apply to SignPath Foundation separately) |
| Linux x64 | `.deb` + portable `.tar.gz` | none |
| macOS arm64, x64 | `.dmg` each | ad-hoc (`codesign -s -`), not notarized |

## Steps

1. **Lockfile strategy.** Compose desktop resolves OS-specific Skiko and `desktop-jvm-<os>-<arch>` artifacts, and the committed lockfiles pin `linux-x64`.
   - Use Gradle's `dependencyLocking { ignoredDependencies.add(...) }` for the OS-suffixed coordinates only: `org.jetbrains.skiko:skiko-awt-runtime-*` and `org.jetbrains.compose.desktop:desktop-jvm-*`.
   - Every other dependency stays strictly locked.
   - Record the rule in `AGENTS.md` next to the lockfile note.
   - The pre-push `full` gate stays Linux.
2. **Workflow `.github/workflows/desktop-release.yml`.**
   - Triggers on `desktop-v*` tags and on `workflow_dispatch` (artifacts only, no release).
   - Matrix: `ubuntu-latest`, `windows-latest`, `macos-14` (arm64), `macos-15-intel` (x64; `macos-13` was retired in Dec 2025, and `macos-15-intel` is the last Intel image, supported until Aug 2027. After that, build x64 under Rosetta on an arm64 runner with an x64 JDK, or drop Intel Macs), on JDK 21.
   - Per runner: build `tubik_dsp` plus JNI and the playback natives chosen in 033, then `packageReleaseDistributionForCurrentOS`, then the portable archive.
   - macOS signing order:
     1. `createReleaseDistributable` builds the `.app`, not the dmg.
     2. Ad-hoc sign (`codesign --force -s -`) every nested `.dylib`/`.jnilib`/executable, then the `.app` itself.
     3. Verify with `codesign --verify --deep --strict`.
     4. Build the `.dmg` from the signed `.app` with `hdiutil create`, or jpackage `--app-image`.
     5. Mount the dmg and verify the app *inside* it.

     Signing after `packageDmg` would sign a copy that isn't in the installer.
   - Upload artifacts plus `SHA256SUMS`. On tags, create the GitHub release `Tubik Desktop x.y.z` and publish `desktop-update.json` (and R2 upload, if the Android workflow's R2 step is reusable without touching it).
   - The Android `build-release.yml` must not change, and its `v*` filter must not match `desktop-v*`. Verify the glob: `v*` does **not** match `desktop-v1.0.0`, because tag filters anchor at the start.
2b. **Desktop natives and canary (from spikes 032/033):**
   - Build `tubik_dsp_jni` per runner. Linux/macOS use the `buildHostTubikDspJni` path (moved to a shared place). Windows needs MSVC or clang-cl plus `onnxruntime.dll` from the ORT Maven jar.
   - Pre-extract JavaCPP/FFmpeg and ORT natives into the app image (`appResourcesRootDir`), so nothing extracts to a user cache at runtime and macOS signs them with the bundle.
   - Smoke test on every runner, including both macOS ones: launch the packaged app headless, decode a bundled clip, run the DSP on a fixture, and check that Music Removal fails closed when the library is removed.
   - Add a weekly `workflow_dispatch`-able **YouTube canary** job that runs the 032 probe and opens an issue on failure. It runs on Linux only and stays out of `gate.sh`.
   - Track FFmpeg releases (Renovate on `org.bytedeco:ffmpeg`): OSV's Maven data doesn't carry FFmpeg's C CVEs.
3. **Versioning.** `desktopApp` gets its own `version` (start at `0.1.0`, beta). The tag must match, or the workflow fails, mirroring the Android check.
4. **Website** (`website/`). Every push to `master` redeploys the site through `build-release.yml`'s `deploy-website` job. That job renders from the live Android manifest (`tools/release/update_website_manifest.py`). Make that script also read the live `desktop-update.json` when it exists, and tolerate its absence. Leave the Android rendering byte-identical when no desktop release exists. This is the one sanctioned edit near the Android release path; ask first if it needs more than the script.
   - a Desktop download section with per-OS buttons and checksums
   - a macOS page: "Open Anyway" in Privacy & Security, with screenshots, plus the Terminal alternative `xattr -dr com.apple.quarantine /Applications/Tubik.app`
   - a Windows SmartScreen note
   - make clear that desktop has no **Screen Pin**, and link to OS kiosk/parental-control guides
   - say plainly that on a shared OS account, a child can clear the **Parent PIN** and **Allowlist** by deleting Tubik's data files. Recommend a separate standard (non-admin) account for the child, with per-OS steps (ADR-0006)
5. **Optional:** a personal Homebrew tap (`bilalbox/homebrew-tubik`) with a cask that strips quarantine in `postflight`. Confirm with the user first; it lives in a separate repo.

## Verification

- `workflow_dispatch` run is green on all four runners. Download each artifact and launch it where possible (the user tests macOS and Windows). **Still needs user push.**
- Tag-isolation dry-run: `tools/release/test_release_tag_filters.py` (also via `./tools/quality/run-release-python-tests.sh` / `gate.sh full`) asserts `desktop-v0.0.0-test` / `desktop-v0.1.0` match `desktop-release.yml` only and `v2.0.0` matches Android `build-release.yml` only. Uses `fnmatch` from start — same for these patterns as Actions tag globs. Remote `act`/fork push of `desktop-v0.0.0-test` remains optional confirmation after a user push.

## STOP conditions

- Any change to `build-release.yml` or the Android update manifest seems necessary. Ask first.
