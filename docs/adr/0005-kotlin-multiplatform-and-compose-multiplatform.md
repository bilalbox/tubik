# Shared core and UI migrate to Kotlin Multiplatform and Compose Multiplatform, validated on Android first

Tubik modularizes from a monolithic Android Views/XML `:app` module into Kotlin Multiplatform (`androidTarget` + `jvm`) core modules (`:core-model`, `:core-data`, `:core-youtube`, `:core-domain`) plus a shared Compose Multiplatform UI module (`:shared-ui`). The full Android port is completed and validated first—keeping Android releasable at every phase—before building `:desktopApp`.

## Considered options

- **Fork FreeTube for desktop.** Rejected: splits product features (**Allowlist**, **Parent PIN**, **Series**, **Feed Scope**, **Channel Opt-Out**, offline downloads) and **Music Removal** across two unrelated stacks forever, while creating ongoing upstream merge friction when trimming FreeTube's UI.
- **Big-bang KMP + desktop rewrite.** Rejected: freezes Android releases for months and compounds migration risk across Room, SABR, player, and 84 UI screens simultaneously.
- **KMP core only, keep Android XML Views permanently + separate desktop UI.** Rejected: preserves 373 legacy LibreTube XML layouts, ViewBinding/Fragment lifecycle bugs, and dual-UI maintenance, while missing free adaptive layouts for Android tablets and Chromebooks.

## Consequences

- Phase 0 prerequisites (`plans/021`, `017`, `011`, `012`, `016`) land first so KMP extraction starts from a clean Room v27 schema, AGP 9/configuration-cache build, thread-safe `SabrClient`, warnings-as-errors baseline, and recorded Android DSP benchmarks.
- Compiler-enforced boundaries prevent Android `Context`, `Fragment`, or `SharedPreferences` from leaking into **Allowlist**, **Parent PIN**, **Series**, **Feed Scope**, or SABR logic.
- Room KMP (`BundledSQLiteDriver`) and `:core-*` JVM tests execute in seconds without Robolectric; Compose Multiplatform activates the repo's existing Roborazzi `@Preview` screenshot tests and Compose detekt rules.
- Platform shells stay thin (`expect`/`actual`): Android retains Media3, `PoTokenWebView`, **Screen Pin**, `MediaSessionService`, `WorkManager`, and `DownloadService`; desktop later supplies `libmpv` + `libavfilter`, a localhost SABR bridge, hidden OS WebView (`WebView2`/`WKWebView`/`WebKitGTK`) for `WebPoTokenSession`, and OS installers.
