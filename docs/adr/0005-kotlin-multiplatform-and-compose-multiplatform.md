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
- Platform shells stay thin (`expect`/`actual`): Android retains Media3, `PoTokenWebView`, **Screen Pin**, `MediaSessionService`, `WorkManager`, and `DownloadService`; desktop supplies JavaCV/FFmpeg playback with OkHttp ranged reads, video frames drawn in Compose, a fail-closed Kotlin audio pipeline into `tubik-dsp` ([ADR-0004](0004-native-cpp-dsp-c-abi.md)), and OS installers ([ADR-0006](0006-desktop-distribution-and-platform-scope.md)).

> **Amended 2026-12-02** (spikes 032 and 033: [desktop-potoken.md](../design/desktop-potoken.md), [desktop-playback.md](../design/desktop-playback.md)). The desktop shell originally listed `libmpv` + `libavfilter`, a localhost SABR bridge, and a hidden OS WebView for `WebPoTokenSession`.
> - **Playback:** JavaCV/FFmpeg replaces `libmpv` + `libavfilter`. It uses the same prebuilt LGPL natives on every target, and FFmpeg reads through a Kotlin `InputStream`.
> - **SABR:** no localhost bridge is needed. Without a PoToken provider, NewPipe uses token-free clients whose adaptive streams are plain HTTPS. SABR segments could feed the same `InputStream` if that ever changes.
> - **PoToken:** none is shipped today. A weekly canary on a maintainer's machine (`tools/release/youtube_canary.py`) watches for YouTube starting to require one; GitHub's runners can't, because YouTube's bot check blocks them (#29). The OS WebView (`WebView2`, `WebKitGTK`, `WKWebView`) stays the fallback.

> **Amended 2026-12-29** ([plan 050](../../plans/050-refused-links.md), [desktop-potoken.md](../design/desktop-potoken.md)). The OS WebView is no longer the planned fallback for refused streams.
> - **Why:** YouTube now limits some direct links to about the first minute. They come from the VISIONOS client, while a WebView's BotGuard token vouches for YouTube's web clients, so it would probably not lift the limit.
> - **Instead:** both apps ask for one new link and then play the HLS stream of the reply, which wasn't limited in any reply checked. The weekly canary fails only if HLS is refused as well.
> - An OS WebView is worth reconsidering only if YouTube starts to require a token that it can make.
