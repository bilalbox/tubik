# Contributing

Ideas, translations, design, and code are welcome. Please follow the [Code of Conduct](CODE_OF_CONDUCT.md).

Issues and pull requests belong in [this repository](https://github.com/bilalbox/tubik).

## What this app is for

Tubik is a YouTube client for a child's device: no trending, an Allowlist of subscribed channels, Music Removal, and a Parent PIN on Settings. A change should fit that. For a larger feature, open an issue before writing it.

## Translations

Shared UI strings live in `shared-ui/src/commonMain/composeResources/values/strings.xml` (and locale variants under `shared-ui/src/commonMain/composeResources/values-<language>/`). Android-specific strings live under `app/src/main/res/values/strings.xml` and `app/src/main/res/values-<language>/strings.xml`.

## Code & Building

Tubik is a Kotlin Multiplatform project targeting Android (`:app`) and Desktop (`:desktopApp`, Linux and Windows) with shared core and Compose Multiplatform UI modules (`:shared-ui`, `:core-*`).

- **Android:** Open the project in Android Studio with the Android SDK, NDK, and CMake installed, or build from the command line with `./gradlew :app:assembleDebug`.
- **Desktop (JVM):** Run `./gradlew :desktopApp:run` (or `./gradlew :desktopApp:jvmTest` for desktop tests).
- **Quality gate:** Before opening a pull request, run `./tools/quality/gate.sh fast` (or `./tools/quality/gate.sh full` for UI, test, dependency, or manifest changes).

Pull request titles and commit messages use [conventional commit types](https://github.com/commitizen/conventional-commit-types/blob/master/index.json), for example `feat: explain the Allowlist on first launch`. Common types in this repo are `feat`, `fix`, `refactor`, `ci`, and `chore`.
