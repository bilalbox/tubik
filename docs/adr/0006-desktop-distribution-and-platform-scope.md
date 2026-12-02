# Desktop ships unsigned from a separate release line, without Screen Pin, on plain transport defaults

Tubik Desktop (`:desktopApp`, Compose Multiplatform on the JVM) reuses `:core-*` and `:shared-ui` and ships for Windows, Linux and macOS (arm64 and x64). Decided with the user on 2026-12-02, after the Android v2.0.0 release.

## Decisions

- **Separate release line.** Desktop releases use `desktop-v*` tags, their own workflow, and their own update manifest. The Android `v*` tag path in `.github/workflows/build-release.yml` stays untouched, so a desktop release never offers an update to installed Android apps.
- **macOS: unsigned beta.** `.dmg` builds for arm64 and x64, ad-hoc signed because Apple Silicon refuses unsigned code, and not notarized. First launch goes through System Settings → Privacy & Security → **Open Anyway**. The website gives step-by-step instructions. Homebrew: personal tap only, since the official cask repo disables Gatekeeper-failing casks from September 2026. Notarization can be added later as a CI-only change ($99/yr Apple Developer ID).
- **Windows: unsigned first.** An MSI plus a portable zip. SmartScreen shows "More info → Run anyway" until reputation builds. Apply to the SignPath Foundation OSS program in parallel. Azure Artifact Signing is deferred.
- **Linux:** `.deb` plus a portable tarball. AppImage or Flatpak are optional later; they don't need signing.
- **Screen Pin is omitted on desktop.** Desktop OSes have no equivalent of Android screen pinning, so desktop hides the switch rather than offering something weaker under the same name. **Allowlist**, **Parent PIN**, **Series**, **Feed Scope**, **Channel Opt-Out** and **Music Removal** carry over unchanged.
- **Transport integrity: plain defaults.** Desktop uses `DefaultTransportParametersProvider`, with no certificate binding and no `tubik_native` on desktop. These defaults were verified equal to the strings `tubik_native.cpp` decodes (`tools/quality/kotlin-android/native-decode-check.cpp`), and a verified Android build has UMP mask `0`, as the defaults do. Binding to a code-signing identity can be revisited if paid signing arrives.

## Considered options

- **Pay for notarization and Windows signing from day one.** Deferred: adds recurring cost and account setup before there's a desktop user base. Both are CI-only additions later.
- **A PIN-gated always-on-top fullscreen "Lock to Tubik" mode.** Rejected for now: it can be escaped through OS shortcuts, and naming it **Screen Pin** would promise a lock it can't deliver.
- **Ship `tubik_native` on desktop for obfuscation without binding.** Rejected: it adds a native build per OS and architecture for a deterrent that a plain JVM decompile of the call site defeats.

## Consequences

- `PlatformDefaults` or an equivalent capability flag in `:shared-ui` must allow hiding **Screen Pin** (and other Android-only rows) per platform.
- **Parent PIN** and **Allowlist** work the same way on desktop, but they are not tamper-proof there. Android keeps their storage app-private. On desktop it is plain files in the user's data folder (`auth.json`, `settings.json`), so a child using the same OS account can delete or edit them to clear the PIN or turn the **Allowlist** off. The setup guide recommends a separate standard (non-admin) OS account for the child. Hardened storage, such as policy written system-wide by the installer, is a separate decision.
- The playback path, PoToken provider and **Music Removal** host on desktop are decided by spikes (plans 032 and 033). ADR-0004 and ADR-0005 name `libmpv` + `libavfilter` and OS WebViews. If a spike finds a cheaper fail-closed path, it amends those ADRs explicitly.
