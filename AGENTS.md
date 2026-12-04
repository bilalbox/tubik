# Tubik

See [GLOSSARY.md](GLOSSARY.md) for product context and domain terminology.

## Agent skills

### Issue tracker

Issues and specs live as GitHub issues on bilalbox/tubik. See `docs/agents/issue-tracker.md`.

### Triage labels

Default role names (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context. See `docs/agents/domain.md`.

## Definition of Done (Mandatory Gate)

Before considering any code change or task done (even when not pushing), **always run `./tools/quality/gate.sh fast` first** (or `make gate-fast`). Run **`./tools/quality/gate.sh full`** before declaring UI, test, dependency, or manifest work complete.

Do not declare completion with only piecemeal checks (a single Gradle task, one test class, or format alone). Each gate runs every step and reports all failures in one pass; only coverage is skipped if Gradle failed.

`gate.sh fast`:

1. ktfmt (`--kotlinlang-style`) check — fix with `./tools/quality/kotlin-android/run-format.sh --fix`
2. Betterleaks secret scan
3. `./gradlew qualityFast` — detekt (with Compose rules) + compile main and unit-test sources with warnings as errors

`gate.sh full` = fast + osv-scanner (lockfile vulns) + Android Lint (warnings as errors), unit tests, Roborazzi screenshot verification, Kover XML + coverage ratchet (`baselines/coverage.json`), dependency analysis (`buildHealth`), the native decode check (compiles `tubik_native.cpp` with the pinned NDK clang and verifies the decoded transport strings; `tools/quality/kotlin-android/native-decode-check.sh`), native DSP check, and `tools/release` Python unittests (`tools/quality/run-release-python-tests.sh`, including desktop tag-isolation). CI and pre-push run `full`. Acknowledge a finding only with an `id` + `reason` in `osv-scanner.toml`.

A task is not complete until `gate.sh fast` passes cleanly (and `full` for UI/dependency changes).

- When changing dependencies in `gradle/libs.versions.toml`, regenerate `app/gradle.lockfile` with `./gradlew :app:dependencies --write-locks` and commit it.
- KMP lockfiles ignore OS-suffixed `org.jetbrains.skiko:skiko-awt-runtime-*` and `org.jetbrains.compose.desktop:desktop-jvm-*` only (see `QualityKitKmpPlugin`); regenerate `:desktopApp` / `:shared-ui` locks with `./gradlew :desktopApp:dependencies :shared-ui:dependencies --write-locks` after related dependency changes.

## Screenshot tests (Roborazzi, JVM-only)

- Every `@Preview` in a module's namespace becomes a screenshot test automatically; no emulator or device is needed.
- Goldens live in `<module>/src/test/screenshots/` and are committed.
- When the gate reports screenshot diffs, **open the listed `*_compare.png` images** (Reference | Diff | New) before deciding anything.
- Intended visual change: `./tools/quality/kotlin-android/screenshots.sh record`, inspect the changed PNGs, and commit them with the code change.
- Unintended change: fix the code; never re-record to make a failing gate pass.
- New UI should come with a `@Preview` (light and, where relevant, dark / large-font variants).

## Fixing failures

- detekt / Compose rules: fix the code. Suppress (`@Suppress("RuleId")`) only with a reason in the same change; never add to `detekt-baseline.xml` for new code.
- Lint: fix the issue. `lint-baseline.xml` is for legacy findings only.
- `buildHealth`: apply the printed dependency advice exactly (add, remove, or change configuration).
- Environment problems (SDK, JDK, tools): run `./tools/quality/kotlin-android/doctor.sh`.
