# 043 · Verify Shuffle on compact and wide Downloads screens

## Status

DONE · P1 · Effort S · Risk LOW · tests · Planned at `91d6e5b3d`, 2026-12-15.

No dependencies.

## Drift check and scope

Run from the repository root before editing.

```sh
git diff --stat 91d6e5b3d..HEAD -- 'shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/downloads/DownloadsScreenTest.kt'
git status --short
```

Both commands must exit 0. Compare the live files with the excerpts below even on a clean branch. The audited working tree includes uncommitted queue, thumbnail, screenshot and Downloads accessibility changes. Preserve those edits and record the initial status. Modify only the following paths and your status row in `plans/README.md`.

- `shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/downloads/DownloadsScreenTest.kt`

Keep Android and desktop behavior shared. Preserve the Allowlist rule from GLOSSARY.md that only subscribed channels are visible when enabled. Exclude platform wrappers, dependencies, baselines and unrelated formatting.

## Why this matters

The full gate failed at DownloadsScreenTest.kt:93 after the inline icons became decorative. The negative check at line 139 can now silently miss a visible Shuffle button.

## Current state

Shared production paths below are relative to `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/`.

downloads/DownloadsScreen.kt:109,127 switches at `720.dp`. DownloadItems.kt:114–133 in the working tree pairs `contentDescription = null` with visible text. The compact floating buttons still need their icon descriptions. DownloadsScreenTest.kt:93 uses `compose.onNodeWithContentDescription("Shuffle").performClick()`. Follow the local `click("Audio")` helper for visible labels.

## Steps and test plan

1. Constrain the test host explicitly to 800 dp using requiredWidth and to 360 dp in a separate case. Keep the existing event sequence and use click("Shuffle") for the wide case. Verify a single clickable text node and no redundant Shuffle icon description. Keep the compact case on the icon description and verify exactly one shuffle event.

   Run `./tools/quality/gate.sh fast` first. Expect exit 0 with formatting, analysis and compilation clean.

2. Extend the playlist test at line 139 to assert both text and description are absent. Cover empty rows and confirm the labeled Delete All button still has visible text from its resource. Leave the production semantics and event order intact.

   Run `./gradlew --console=plain :shared-ui:jvmTest --tests "*DownloadsScreenTest"` and expect BUILD SUCCESSFUL with no skipped target cases.

3. Run `./tools/quality/gate.sh fast` then `./tools/quality/gate.sh full`. Both must exit 0. Inspect any reported `*_compare.png` before deciding how to proceed. Never replace references to conceal a regression.

## Done criteria

- [ ] The focused Gradle command passes and the specified cases are covered.
- [ ] Both quality gates pass including screenshot verification and coverage.
- [ ] `git diff --check` exits 0 and `git status --short` shows only scoped changes beyond the initial state.
- [ ] Update row 043 to DONE unless the reviewer owns the index.

## STOP conditions

The test host cannot actually reach both sides of 720 dp or the compact button lacks an accessible name. Check the rendered semantics before changing any expectation. Stop and report if the live behavior differs from the excerpts, a check fails twice after a reasonable fix, or work requires expanding scope.

## Git workflow and maintenance

Suggested branch `advisor/043-downloads-semantics`. If committing, group the change and its tests together using the repository’s conventional style, e.g. `test(shared): verify shuffle on compact and wide downloads screens`. Do not push or open a PR without instructions.

Keep both selectors covered when toolbar breakpoints change.
