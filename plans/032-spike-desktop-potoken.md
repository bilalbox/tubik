# Plan 032: Spike: PoToken on desktop

> **Executor instructions**: This is a spike. Produce findings in `docs/design/desktop-potoken.md` and a
> recommendation, plus throwaway code under `spikes/032-potoken/` (not wired into the build).
> Do not modify production modules.

## Status

- **Priority**: P1
- **Effort**: S–M
- **Risk**: LOW (read-only on production)
- **Depends on**: 030
- **Category**: spike
- **Planned at**: commit `9eeb34476`, 2026-12-02

## Question

Which stream clients does desktop playback need, do they need a PoToken, and what is the cheapest reliable way to mint one on Windows, Linux and macOS?

## Context

- `core-youtube` exposes `WebPoTokenSession { generatePoToken(id); isExpired(); close() }`, configured via `YouTubeRuntime.poTokenSessionFactory`.
- Android implements it with a hidden `WebView` (`app/.../api/poToken/PoTokenWebView.kt`) that runs BotGuard JavaScript.
- Compose Desktop has no WebView. ADR-0005 assumed OS WebViews: WebView2, WKWebView and WebKitGTK.

## Tasks

1. Trace which code paths call `poTokenSessionFactory` (`NewPipeMediaServiceRepository`, SABR). Record which clients still play with no token, e.g. android/ios-style clients through NewPipeExtractor, and their limits: format set, throttling, and how often they're blocked. Test with 10 representative video IDs from the JVM test harness. Network is available here.
2. Compare candidate providers:
   - **KCEF / JCEF** (Chromium embedded via Maven, about 100–150 MB downloaded on first run or bundled): one implementation for all OSes. Check license, update cadence, and CVE exposure under osv-scanner.
   - **OS WebViews** via a small native shim or an existing JVM wrapper (e.g. `webview/webview` bindings): small, but three code paths. WebKitGTK is often missing on minimal Linux installs.
   - **JS engine only** (GraalJS or Rhino, which NewPipe already ships): can BotGuard run outside a DOM? Check what other JVM and desktop clients currently do (NewPipe, FreeTube, yt-dlp's PO token providers). Cite primary sources.
3. Prototype the winner far enough to mint one token on Linux in `spikes/032-potoken/`.

## Deliverable

`docs/design/desktop-potoken.md` with:
- the client matrix
- the provider comparison: size, licensing, per-OS risk, and maintenance
- the recommendation
- whether ADR-0005's "hidden OS WebView" clause needs amending

Update `plans/README.md`.

## STOP conditions

- Every viable path requires a component with an unresolved osv finding or a GPL-incompatible license. Report before prototyping.
