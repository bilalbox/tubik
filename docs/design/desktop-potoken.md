# Desktop PoToken (spike 032)

Date: 2026-12-02. Code: `spikes/032-potoken/DesktopStreamProbe.kt` (throwaway; runs as a `:core-youtube` jvmTest when copied back and `TUBIK_SPIKE=1`).

## Update 2026-12-29: links limited to the first minute

About a quarter of the replies to the VISIONOS client, which NewPipeExtractor v0.27.2 uses, now hold direct links that answer `403` past about the first minute (16 of 59 through the app). This is not the PoToken requirement this document prepared for, and the OS WebView fallback below would probably not cure it: BotGuard vouches for YouTube's web clients, and yt-dlp knows no token for VISIONOS.

HLS from the same reply isn't limited: it answered `200` in the middle in 3 of 3 limited replies. So both apps ask for one new link and then go on through HLS ([plan 050](../../plans/050-refused-links.md)). The canary asks for the middle of each file, and fails only if HLS is refused as well.

The "64 KB from the middle" row below was right on 2026-12-02 and no longer is for every reply.

## Question

Which stream clients does desktop playback need, do they need a PoToken, and what is the cheapest way to mint one on Windows, Linux and macOS?

## How PoTokens are used today

- `PoTokenGenerator` (core-youtube) is NewPipeExtractor's `PoTokenProvider`. `SabrClient` also asks it for a streaming-data token.
- On Android, `YouTubeRuntime.poTokenSessionFactory` builds a hidden `WebView` that runs BotGuard (`app/.../api/poToken/PoTokenWebView.kt`).
- When `YouTubeRuntime.supportsWebViewProvider()` is false, `getWebClientPoToken` returns `null`. NewPipe then uses clients that need no token. `:desktopApp` sets it to false (plan 030).

## Measured: desktop configuration, no PoToken

NewPipeExtractor v0.27.1 on the JVM from this machine. Ten public videos covered short/long, 240p–2160p, AVC/VP9, music videos, talks and a 4-hour course. All requests used the transport context's user agent.

| Check | Result |
|---|---|
| Extraction | 10/10 succeeded |
| SABR-only formats | 0/10. Every audio and video stream has a plain `https` URL |
| DASH / HLS manifests | present for 10/10 |
| First 64 KB of best audio and video | `206` for 10/10 |
| 64 KB from the middle of the best video | `206` for 10/10 |
| Sustained 8 MB of the best video, in 1 MB ranges | 3.8–10.7 MB/s, no `403`/throttling (one 19 s 240p video is smaller than 1 MB, hence `416`) |
| Highest quality offered | 2160p VP9 where the upload has it |

Conclusion: **today, desktop needs no PoToken to play**. NewPipe's own documentation agrees: for its iOS/Android-style clients, regular adaptive (non-SABR) URLs "shouldn't" need one, and HLS manifests work without one. yt-dlp reports enforcement concentrated on the `web`/`mweb`/`web_music` clients, which NewPipe doesn't fall back to here.

Caveats:
- One IP, one day. YouTube changes enforcement often. Its "confirm you're not a bot" blocks are IP-based, and a token doesn't cure them.
- Android plays SABR through the web client with a token. Desktop on this path gets plain adaptive streams, so plan 033 doesn't need to start with SABR.

## If tokens become required: providers compared

| Option | Size | Per-OS work | Risks |
|---|---|---|---|
| **OS WebView** (WebView2 / WKWebView / WebKitGTK) behind the existing `WebPoTokenSession` | ~0 MB, since the OS ships it (WebView2 on Windows 10/11, WKWebView on macOS) | Three small native shims, or a JVM binding of `webview/webview` | WebKitGTK is missing on some minimal Linux installs (the `.deb` can depend on it); the macOS path can't be hand-tested (CI only) |
| **KCEF / JCEF** (bundled Chromium) | 100+ MB (anecdotal), downloaded or bundled | One implementation | KCEF's last push was Nov 2024; needs JetBrains Runtime; large osv surface (Chromium CVEs) |
| **JS engine only** (GraalJS / Rhino, as bgutil runs BotGuard in Node with jsdom) | small | none | BotGuard expects a DOM; a JVM shim is fragile and breaks when YouTube changes the script |

## Recommendation

1. **Ship desktop with no PoToken provider** (`supportsWebViewProvider = { false }`, as plan 030 already does). Playback uses NewPipe's token-free clients.
2. **Add a canary.** `tools/release/youtube_canary.py install --report-issue` runs the probe weekly on a maintainer's machine and opens an issue when range requests return `403` or plain streams disappear. It needs a home connection: the original scheduled CI job was removed because YouTube's bot check blocks GitHub's addresses (#29). It stays out of `gate.sh`.
3. **Fallback, only when the canary trips: OS WebView** behind `WebPoTokenSession`. Windows (WebView2) first, since it's preinstalled and the user can test it; then Linux WebKitGTK; then macOS WKWebView with CI-only verification. Don't adopt KCEF unless the OS WebView path fails.

## ADR impact

ADR-0005 lists a "hidden OS WebView (`WebView2`/`WKWebView`/`WebKitGTK`) for `WebPoTokenSession`" as part of the desktop shell. Proposed amendment: *deferred; desktop ships without a PoToken provider while token-free clients play, guarded by a canary; OS WebView remains the planned fallback.* This needs the user's acceptance before the ADR is edited.

## Sources

- NewPipeExtractor `PoTokenProvider` javadoc: https://teamnewpipe.github.io/NewPipeExtractor/javadoc/org/schabi/newpipe/extractor/services/youtube/PoTokenProvider.html
- yt-dlp PO Token Guide: https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide
- HomeTube PR on yt-dlp 2026.10.26 GVS token policy: https://github.com/jimsimon/hometube/pull/99
- KCEF repository: https://github.com/DATL4G/KCEF ; activity per https://awesome.ecosyste.ms/projects/github.com%2Fdatl4g%2Fkcef
