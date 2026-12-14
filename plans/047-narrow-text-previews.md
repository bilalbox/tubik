# 047 · Cover narrow media rows at double font size

## Status

DONE · P2 · Effort S · Risk LOW · tests · Planned at `91d6e5b3d`, 2026-12-15.

Run after 043 restores the full gate. There is no runtime dependency.

## Drift check and scope

Run from the repository root before editing.

```sh
git diff --stat 91d6e5b3d..HEAD -- 'shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadsPreviews.kt' 'shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/player/PlayerSheetsPreviews.kt' 'app/src/test/screenshots/*NarrowLargeText*.png'
git status --short
```

Both commands must exit 0. Compare the live files with the excerpts below even on a clean branch. The audited working tree includes uncommitted queue, thumbnail, screenshot and Downloads accessibility changes. Preserve those edits and record the initial status. Modify only the following paths and your status row in `plans/README.md`.

- `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/downloads/DownloadsPreviews.kt`
- `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/player/PlayerSheetsPreviews.kt`
- `app/src/test/screenshots/*NarrowLargeText*.png`

Keep Android and desktop behavior shared. Preserve the Allowlist rule from GLOSSARY.md that only subscribed channels are visible when enabled. Exclude platform wrappers, dependencies, baselines and unrelated formatting.

## Why this matters

The shared preview matrix tests large fonts and tablets independently. Narrow windows with enlarged text can squeeze titles and progress controls even when the default large-font preview passes.

## Current state

Shared production paths below are relative to `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/`.

theme/PreviewScreens.kt:7–10 includes `@Preview(name = "largeFont", fontScale = 2f)` without a narrow width. browse/MediaRow.kt:79 selects CompactThumbnailWidth above 1.3 in the working tree. DownloadsPreviews.kt:69 calls `PreviewDownloads(PreviewState)` and PlayerSheetsPreviews.kt:148 uses `PreviewSheet` for QueuePreview.

## Steps and test plan

1. Add one named NarrowLargeText preview beside each existing preview with androidx.compose.ui.tooling.preview.Preview, widthDp 320, heightDp 640 and fontScale 2f. Reuse the existing themed content, active download sample and queue rows. Use distinct function names containing NarrowLargeText. Leave PreviewScreens unchanged to avoid multiplying unrelated snapshots.

   Run `./tools/quality/gate.sh fast` first. Expect exit 0 with formatting, analysis and compilation clean.

2. Run `./tools/quality/kotlin-android/screenshots.sh record` and expect exit 0. Open both new PNGs and check the pause control, drag handle, duration badge and title ellipsis. Confirm `find app/src/test/screenshots -name "*NarrowLargeText*.png" | wc -l` prints 2. Include only those new goldens with the preview changes.

   Run `./gradlew --console=plain :shared-ui:jvmTest --tests "*DownloadsScreenTest"` and expect BUILD SUCCESSFUL with no skipped target cases.

3. Run `./tools/quality/gate.sh fast` then `./tools/quality/gate.sh full`. Both must exit 0. Inspect any reported `*_compare.png` before deciding how to proceed. Never replace references to conceal a regression.

## Done criteria

- [ ] The focused Gradle command passes and the specified cases are covered.
- [ ] Both quality gates pass including screenshot verification and coverage.
- [ ] `git diff --check` exits 0 and `git status --short` shows only scoped changes beyond the initial state.
- [ ] Update row 047 to DONE unless the reviewer owns the index.

## STOP conditions

Controls overlap, a badge clips, either preview is missing, or unrelated goldens change. Report the precise screenshot and avoid approving broken output. Stop and report if the live behavior differs from the excerpts, a check fails twice after a reasonable fix, or work requires expanding scope.

## Git workflow and maintenance

Suggested branch `advisor/047-narrow-text-previews`. If committing, group the change and its tests together using the repository’s conventional style, e.g. `test(shared): cover narrow media rows at double font size`. Do not push or open a PR without instructions.

Keep these fixtures narrow even when tablet defaults change. Screenshot tests cannot validate accessibility actions.
