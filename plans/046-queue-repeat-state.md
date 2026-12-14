# 046 · Expose the selected repeat mode to screen readers

## Status

DONE · P2 · Effort S · Risk LOW · bug · Planned at `91d6e5b3d`, 2026-12-15.

Run after 043 restores the full gate. There is no runtime dependency.

## Drift check and scope

Run from the repository root before editing.

```sh
git diff --stat 91d6e5b3d..HEAD -- 'shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/player/Queue.kt' 'shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/player/PlayerSheetsTest.kt'
git status --short
```

Both commands must exit 0. Compare the live files with the excerpts below even on a clean branch. The audited working tree includes uncommitted queue, thumbnail, screenshot and Downloads accessibility changes. Preserve those edits and record the initial status. Modify only the following paths and your status row in `plans/README.md`.

- `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/player/Queue.kt`
- `shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/player/PlayerSheetsTest.kt`

Keep Android and desktop behavior shared. Preserve the Allowlist rule from GLOSSARY.md that only subscribed channels are visible when enabled. Exclude platform wrappers, dependencies, baselines and unrelated formatting.

## Why this matters

The button changes icon and opacity while its spoken label remains Repeat. Users of assistive technology cannot tell which mode is active.

## Current state

Shared production paths below are relative to `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/`.

Queue.kt:153–160 passes `Res.string.tooltip_repeat` for every mode. QueueButton at lines 230–243 renders `IconButton(onClick)`. VideoMenu.kt:69–74 already maps off, one and all to localized resources in `RepeatModes`. QueueController.kt:109–112 cycles through that list.

## Steps and test plan

1. Extract an internal composable RepeatButton taking the mode and onClick. Pass a modifier through QueueButton to IconButton and set semantics stateDescription from the localized RepeatModes entry. Resolve stringResource before the semantics lambda. Preserve the existing label, icon, disabled-looking off alpha, click target and switchRepeatMode callback.

   Run `./tools/quality/gate.sh fast` first. Expect exit 0 with formatting, analysis and compilation clean.

2. Use the PlayerSheetsTest.kt:299 show helper with mutable mode state and a click counter. On the merged Repeat node assert SemanticsProperties.StateDescription cycles through None, Current, Repeat all and None in English. Verify three clicks, one accessible button, and unchanged semantics on unrelated actions. Use existing localized strings in production.

   Run `./gradlew --console=plain :shared-ui:jvmTest --tests "*PlayerSheetsTest"` and expect BUILD SUCCESSFUL with no skipped target cases.

3. Run `./tools/quality/gate.sh fast` then `./tools/quality/gate.sh full`. Both must exit 0. Inspect any reported `*_compare.png` before deciding how to proceed. Never replace references to conceal a regression.

## Done criteria

- [ ] The focused Gradle command passes and the specified cases are covered.
- [ ] Both quality gates pass including screenshot verification and coverage.
- [ ] `git diff --check` exits 0 and `git status --short` shows only scoped changes beyond the initial state.
- [ ] Update row 046 to DONE unless the reviewer owns the index.

## STOP conditions

The state is announced twice or the existing repeat mapping lacks a supported mode. Do not change repeat persistence or playback policy. Stop and report if the live behavior differs from the excerpts, a check fails twice after a reasonable fix, or work requires expanding scope.

## Git workflow and maintenance

Suggested branch `advisor/046-queue-repeat-state`. If committing, group the change and its tests together using the repository’s conventional style, e.g. `fix(shared): expose the selected repeat mode to screen readers`. Do not push or open a PR without instructions.

Keep the spoken state tied to RepeatModes when adding modes. Desktop screen reader behavior needs a separate manual smoke test.
