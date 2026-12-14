# 045 · Reuse filtered Downloads rows during progress updates

## Status

DONE · P2 · Effort S · Risk LOW · perf · Planned at `91d6e5b3d`, 2026-12-15.

Run after 043 restores the full gate. There is no runtime dependency.

## Drift check and scope

Run from the repository root before editing.

```sh
git diff --stat 91d6e5b3d..HEAD -- 'shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadsController.kt' 'shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadsScreen.kt' 'shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadItems.kt' 'shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/downloads/DownloadsControllerTest.kt'
git status --short
```

Both commands must exit 0. Compare the live files with the excerpts below even on a clean branch. The audited working tree includes uncommitted queue, thumbnail, screenshot and Downloads accessibility changes. Preserve those edits and record the initial status. Modify only the following paths and your status row in `plans/README.md`.

- `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadsController.kt`
- `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadsScreen.kt`
- `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadItems.kt`
- `shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/downloads/DownloadsControllerTest.kt`

Keep Android and desktop behavior shared. Preserve the Allowlist rule from GLOSSARY.md that only subscribed channels are visible when enabled. Exclude platform wrappers, dependencies, baselines and unrelated formatting.

## Why this matters

Progress events can update state every 500 ms. With the header visible, repeated sorting and list allocation can happen two or three times per state change. Frame-time impact has not been measured.

## Current state

Shared production paths below are relative to `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/`.

DownloadsController.kt:36–46 builds `inTab.associateBy { it.id }` and sorts entries in shown. Line 58 calls `shown.any` again. DownloadsScreen.kt:120 already uses `remember(state)` while DownloadItems.kt:109,114,137 reads canResume and `shown.isNotEmpty()` again. Match the existing immutable state.copy pattern.

## Steps and test plan

1. Use a per-state lazy shown value with the original filter and sort body. Verify all projection inputs are immutable for a state lifetime and each data class copy owns a fresh lazy delegate. In DownloadsControllerTest add assertSame for consecutive reads of nonempty shown, then copy with changed query, sort, playlist and active IDs. Verify order and resume eligibility using the existing cases near lines 345 and 365.

   Run `./tools/quality/gate.sh fast` first. Expect exit 0 with formatting, analysis and compilation clean.

2. Check the playlist path for redundant shownPlaylists evaluation in remember keys. Compute it only in the playlist branch with remember(state). Test progress-only copies return updated byte counts, zero results disable actions, and filtered-out downloads stay excluded. Keep callbacks reading current state. No global cache or change to the 500 ms throttle.

   Run `./gradlew --console=plain :shared-ui:jvmTest --tests "*DownloadsControllerTest"` and expect BUILD SUCCESSFUL with no skipped target cases.

3. Run `./tools/quality/gate.sh fast` then `./tools/quality/gate.sh full`. Both must exit 0. Inspect any reported `*_compare.png` before deciding how to proceed. Never replace references to conceal a regression.

## Done criteria

- [ ] The focused Gradle command passes and the specified cases are covered.
- [ ] Both quality gates pass including screenshot verification and coverage.
- [ ] `git diff --check` exits 0 and `git status --short` shows only scoped changes beyond the initial state.
- [ ] Update row 045 to DONE unless the reviewer owns the index.

## STOP conditions

Rows or selection inputs mutate in place, or callers share unsafe mutable state. Use a screen-local projection design after review in that case. Stop and report if the live behavior differs from the excerpts, a check fails twice after a reasonable fix, or work requires expanding scope.

## Git workflow and maintenance

Suggested branch `advisor/045-downloads-projection`. If committing, group the change and its tests together using the repository’s conventional style, e.g. `perf(shared): reuse filtered downloads rows during progress updates`. Do not push or open a PR without instructions.

The target is one sort per state. Cross-update caching would need independent invalidation and profiling.
