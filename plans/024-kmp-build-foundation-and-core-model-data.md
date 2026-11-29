# Plan 024: KMP build foundation and `:core-model` / `:core-data` extraction

> **Executor instructions**: Follow this plan step by step. Run every
> verification command and confirm the expected result before moving to the
> next step. If anything in the "STOP conditions" section occurs, stop and
> report — do not improvise. When done, update the status row for this plan
> in `plans/README.md` — unless a reviewer dispatched you and told you they
> maintain the index.
>
> **Drift check (run first)**: `git diff --stat 32af881c8..HEAD -- settings.gradle.kts gradle/libs.versions.toml gradle.properties app/build.gradle.kts app/src/main/java/com/github/libretube/db/AppDatabase.kt app/src/main/java/com/github/libretube/helpers/PreferenceHelper.kt`
> If any in-scope file changed since this plan was written, compare the
> "Current state" excerpts against the live code before proceeding; on a
> mismatch, treat it as a STOP condition.

## Status

- **Priority**: P1
- **Effort**: L
- **Risk**: MED
- **Depends on**: `plans/011-room-migration-26-to-27-dead-code-and-deps-cleanup.md`, `plans/016-consolidate-user-data-repo-and-warnings-as-errors.md`, `plans/017-fix-build-languages-and-agp9-migration.md`
- **Category**: architecture
- **Planned at**: commit `32af881c8`, 2026-11-29

## Why this matters

Per [ADR-0005](../docs/adr/0005-kotlin-multiplatform-and-compose-multiplatform.md), introducing the KMP build/quality foundation and extracting `:core-model` + `:core-data` (Room KMP, settings, **Parent PIN**, and local Backup/Import) enforces compiler-checked separation from Android `Context`/`SharedPreferences` and enables fast pure-JVM SQLite migration and DAO tests without Robolectric.

## Current state

- `settings.gradle.kts`: single `:app` + `:baselineprofile` modules.
- `build-logic/quality`: provides `quality-kit.root` and `quality-kit.android`; no KMP convention plugin yet.
- `app/src/main/java/com/github/libretube/db/`: Room 2.8.5 (`AppDatabase`, DAOs, entities, `DatabaseHolder`), v27 after Plan 011, schemas under `app/schemas/`.
- `app/src/main/java/com/github/libretube/helpers/PreferenceHelper.kt`: Android `SharedPreferences` + `LibreTubeApp.instance`.
- `ParentPinHelper` (PBKDF2-HMAC-SHA256 + backoff from Plan 004) and `BackupHelper`/`ImportHelper`: live in `:app`.

## Commands you will need

| Purpose | Command | Expected on success |
|---|---|---|
| KMP JVM tests | `./gradlew :core-model:jvmTest :core-data:jvmTest` | BUILD SUCCESSFUL, all pass |
| Lockfile refresh | `./gradlew :app:dependencies :core-model:dependencies :core-data:dependencies --write-locks` | exit 0; lockfiles updated |
| Fast gate | `./tools/quality/gate.sh fast` | exit 0 |
| Full gate | `./tools/quality/gate.sh full` | exit 0 |

## Scope

**In scope** (the only files you should modify/create):
- `settings.gradle.kts`, `gradle/libs.versions.toml`, `build-logic/quality/` (add `quality-kit.kmp` plugin), `tools/quality/kotlin-android/gate.sh` (include KMP modules in format/detekt/tests/Kover/osv-scanner)
- `core-model/` (create KMP module `androidTarget` + `jvm`: pure domain/API/DB DTOs, enums, constants, backup schemas)
- `core-data/` (create KMP module `androidTarget` + `jvm`: Room KMP `AppDatabase` + DAOs + migrations + `BundledSQLiteDriver`, `SettingsStore` `expect`/`actual`, `ParentPinStore`, `BackupSerializer`/`ImportParser`, migrated schemas under `core-data/schemas/`)
- `app/` (rewire `DatabaseHolder`, `PreferenceHelper`, `ParentPinHelper`, `BackupHelper`/`ImportHelper` onto `:core-data`; remove moved source files; update `app/gradle.lockfile`)

**Out of scope** (do NOT touch):
- `NewPipeExtractor`, `SabrClient`, `AllowlistMediaServiceRepository`, `SeriesRepository` (Plan 025)
- Compose Multiplatform UI or Android XML/Fragments (Plans 026–028)

## Git workflow

- Branch: `arch/024-kmp-build-foundation-and-core-model-data`
- Commit style: `refactor(kmp): add KMP build foundation and extract core-model and core-data`
- Do NOT push or open a PR unless instructed.

## Steps

### Step 1: Add KMP build & `quality-kit.kmp` foundation

Add Kotlin Multiplatform plugin and `androidx.sqlite:sqlite-bundled` to `gradle/libs.versions.toml`, create `quality-kit.kmp` in `build-logic/quality/` (wiring ktfmt, detekt, dependency locking, `jvmTest`, Kover), and ensure `qualityFast` / `qualityFull` cover all KMP modules.

**Verify**: `./gradlew help --configuration-cache` → exit 0.

### Step 2: Create `:core-model` and migrate pure DTOs & enums

Move `api/obj`, `db/obj` (or pure model representations), `enums`, `constants`, and backup JSON models into `core-model/src/commonMain/`. Strip `@Parcelize` from shared models (keep thin Android `Parcelable` wrappers only at Android `Intent` boundaries if still required).

**Verify**: `./gradlew :core-model:jvmTest :core-model:compileKotlinAndroid` → exit 0 with zero `android.*` imports in `commonMain`.

### Step 3: Create `:core-data` with Room KMP, `SettingsStore`, `ParentPinStore`, and Backup/Import

1. Configure Room KMP (`room-compiler` KSP for `android` + `jvm`) in `:core-data`, move `AppDatabase` (v27), DAOs, converters, and all migrations (`7→27`), and copy `app/schemas/` into `core-data/schemas/`.
2. Implement `SettingsStore` (`expect`/`actual`: `SharedPreferences` on Android preserving all existing preference keys and `MIGRATIONS`, file-backed store on JVM), `ParentPinStore` (PBKDF2-HMAC-SHA256 + retry backoff), and `BackupSerializer`/`ImportParser`.

**Verify**: `./gradlew :core-data:kspCommonMainKotlinMetadata :core-data:jvmMainClasses` → exit 0; exported v27 schema matches `app/schemas/` v27 identity hash.

### Step 4: Add pure JVM Room migration, PIN, and Backup tests

Write JVM tests in `core-data/src/jvmTest/` using `BundledSQLiteDriver` (`:memory:` and temp-file DBs) covering v7→v27 / v26→v27 migrations, watch-position/playlist/**Series** DAO queries, `ParentPinStore` PBKDF2 + backoff, and v1.3.2 backup import/export round-trips.

**Verify**: `./gradlew :core-data:jvmTest` → all pass in seconds without Robolectric.

### Step 5: Rewire `:app` onto `:core-data` and verify full gate

Update `DatabaseHolder`, `PreferenceHelper`, `ParentPinHelper`, and `BackupHelper`/`ImportHelper` in `:app` to delegate to `:core-data`, regenerate lockfiles, and run `./tools/quality/gate.sh full`.

**Verify**: `./tools/quality/gate.sh full` → exit 0.

## Test plan

- `:core-model:jvmTest`, `:core-data:jvmTest` (real SQLite via `BundledSQLiteDriver`).
- Existing `:app` unit & Roborazzi tests + v1.3.2 database upgrade sanity check.
- Verification: `./tools/quality/gate.sh full` → exit 0.

## STOP conditions

- Room KMP exported v27 schema identity hash differs from `app/schemas/` v27.
- `osv-scanner` fails to scan KMP lockfiles.
- Coverage ratchet in `gate.sh full` regresses.

## Done criteria

- [ ] `:core-model` and `:core-data` compile for both `androidTarget` and `jvm` with zero `android.*` imports in `commonMain`.
- [ ] Room KMP migrations, `ParentPinStore`, and backup round-trips pass in `:core-data:jvmTest`.
- [ ] `./tools/quality/gate.sh full` exits 0.
- [ ] `plans/README.md` status row updated.
