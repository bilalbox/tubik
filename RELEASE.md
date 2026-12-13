# Release instructions

The following sections describe how to create a new Android or Desktop release for Tubik.

## Prerequisites

- All commit messages should follow the [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) specification.
- The following GitHub Actions secrets must be configured for Android release signing:
  - `ANDROID_RELEASE_SIGNING_KEY`
  - `ANDROID_RELEASE_KEY_ALIAS`
  - `ANDROID_RELEASE_KEYSTORE_PASSWORD`
  - `ANDROID_RELEASE_KEY_PASSWORD`
- GitHub Actions workflows must have "Read and write permissions" enabled in the repository settings.

## Android release process (`v*` tags)

1. Increment `versionName` and `versionCode` in `app/build.gradle.kts`.
2. Create `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` with a short summary of the release.
3. Merge the changes to `master`.
4. Create and push an annotated or lightweight `v*` tag from `master`, e.g. `git tag v1.3.0 && git push origin v1.3.0`.

## Desktop release process (`desktop-v*` tags)

1. Update the version in `desktopApp/version.txt`.
2. Merge the changes to `master`.
3. Create and push a `desktop-v*` tag from `master`, e.g. `git tag desktop-v0.1.0 && git push origin desktop-v0.1.0`.
