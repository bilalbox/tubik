# 044 · Prevent duplicate video IDs in the playback queue

## Status

DONE · P1 · Effort M · Risk MED · bug · Planned at `91d6e5b3d`, 2026-12-15.

Run after 043 restores the full gate. There is no runtime dependency.

## Drift check and scope

Run from the repository root before editing.

```sh
git diff --stat 91d6e5b3d..HEAD -- 'core-domain/src/commonMain/kotlin/com/github/libretube/util/PlayingQueue.kt' 'core-domain/src/jvmTest/kotlin/com/github/libretube/util/PlayingQueueTest.kt' 'shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/player/QueueControllerTest.kt'
git status --short
```

Both commands must exit 0. Compare the live files with the excerpts below even on a clean branch. The audited working tree includes uncommitted queue, thumbnail, screenshot and Downloads accessibility changes. Preserve those edits and record the initial status. Modify only the following paths and your status row in `plans/README.md`.

- `core-domain/src/commonMain/kotlin/com/github/libretube/util/PlayingQueue.kt`
- `core-domain/src/jvmTest/kotlin/com/github/libretube/util/PlayingQueueTest.kt`
- `shared-ui/src/jvmTest/kotlin/com/github/libretube/shared/ui/player/QueueControllerTest.kt`

Keep Android and desktop behavior shared. Preserve the Allowlist rule from GLOSSARY.md that only subscribed channels are visible when enabled. Exclude platform wrappers, dependencies, baselines and unrelated formatting.

## Why this matters

Two entries for the same video can collide in a Compose lazy list and route a move or removal to the first entry. Both platforms share the queue.

## Current state

Shared production paths below are relative to `shared-ui/src/commonMain/kotlin/com/github/libretube/shared/ui/`.

PlayingQueue.kt:85–93 uses `queue.remove(stream)` with full object equality. The working tree addAsNext already compares normalized IDs. player/Queue.kt:274 uses `key = { _, item -> item.videoId }` and QueueController.kt:77 uses `indexOfFirst`. Follow PlayingQueueTest.kt’s item helper and before/after singleton cleanup.

## Steps and test plan

1. Test add(a,b,updatedA) with a watch URL and changed metadata. Expect b,updatedA for normal add and a,b with skipExisting. Cover duplicate setStreams inputs, blank titles, current pointer, adding as next and moving an allowed row past a hidden row. Implement ordered normalization under the queue lock with String.toID() on nonblank IDs. For batches use an insertion-ordered map with remove then insert for last-wins. Keep first occurrence for skipExisting. Preserve existing title rules and one notification per mutation.

   Run `./tools/quality/gate.sh fast` first. Expect exit 0 with formatting, analysis and compilation clean.

2. Apply the same uniqueness rule to setStreams at line 177, preserving the first occurrence and order on restore. Verify updateCurrent keeps the index for a metadata refresh. In QueueControllerTest use the existing filtered queue fixture to assert unique visible keys, selection and removal of the intended row. Retain distinct URL-less domain items. Do not use the list index as a UI key.

   Run `./gradlew --console=plain :core-domain:jvmTest --tests "*PlayingQueueTest" :shared-ui:jvmTest --tests "*QueueControllerTest"` and expect BUILD SUCCESSFUL with no skipped target cases.

3. Run `./tools/quality/gate.sh fast` then `./tools/quality/gate.sh full`. Both must exit 0. Inspect any reported `*_compare.png` before deciding how to proceed. Never replace references to conceal a regression.

## Done criteria

- [ ] The focused Gradle command passes and the specified cases are covered.
- [ ] Both quality gates pass including screenshot verification and coverage.
- [ ] `git diff --check` exits 0 and `git status --short` shows only scoped changes beyond the initial state.
- [ ] Update row 044 to DONE unless the reviewer owns the index.

## STOP conditions

Repeated playable IDs are required by a caller, or multiple blank IDs reach the UI. Those cases require stable entry identity and a separate review before collapsing them. Stop and report if the live behavior differs from the excerpts, a check fails twice after a reasonable fix, or work requires expanding scope.

## Git workflow and maintenance

Suggested branch `advisor/044-queue-identity`. If committing, group the change and its tests together using the repository’s conventional style, e.g. `fix(shared): prevent duplicate video ids in the playback queue`. Do not push or open a PR without instructions.

Review restore order and playlist pagination whenever queue construction changes.
