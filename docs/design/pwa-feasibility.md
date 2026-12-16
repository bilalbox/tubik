# Tubik as a static PWA

Research on 2026-12-17 against `bb6f6180d`. Assume a static HTTPS site that talks directly
to third-party services. No Tubik backend, third-party extraction service, local helper or
browser extension. Offline playback and slower devices are acceptable compromises.

**Keep the native releases for now.** A PWA can deliver a subscription-first viewer on
iPhone, iPad, Android and desktop. It cannot reliably deliver ad-free YouTube playback,
speech-only audio or the full Allowlist. Those losses apply even on a fast, always-online
desktop. The main constraint is control of playback.

## What Tubik needs from the network

1. [NewPipeMediaServiceRepository](../../core-youtube/src/commonMain/kotlin/com/github/libretube/api/NewPipeMediaServiceRepository.kt)
   extracts metadata and streams. [NewPipeDownloaderImpl](../../core-youtube/src/commonMain/kotlin/com/github/libretube/util/NewPipeDownloaderImpl.kt)
   retries with different clients and records the user agent that worked.
2. [PlaybackStreamResolver](../../core-player/src/commonMain/kotlin/com/github/libretube/player/PlaybackStreamResolver.kt)
   pairs the result with the matching transport and chooses DASH, SABR, HLS or progressive
   playback. [SabrClient](../../core-youtube/src/commonMain/kotlin/com/github/libretube/player/parser/SabrClient.kt)
   explicitly sets YouTube's Origin and Referer. [Downloads](../../core-downloads/src/commonMain/kotlin/com/github/libretube/downloads)
   consume byte ranges or SABR segments. The earlier [desktop extraction test](desktop-potoken.md)
   succeeded on ten videos without a token using JVM networking.
3. [Android Media3 and desktop FFmpeg](../adr/0005-kotlin-multiplatform-and-compose-multiplatform.md)
   play selected media directly. This is how Tubik avoids the ad-serving player. There is
   no standalone YouTube ad filter to move into a service worker. Decoded samples pass
   through Tubik's own audio pipeline before reaching the speakers.

### Live HTTP checks

I used curl with `Origin: https://tubik.23p.dev`, no credentials and no cookies. The
OPTIONS checks requested POST with `content-type`, `x-youtube-client-name` and
`x-youtube-client-version`. Results reflect one network and date.

| Request | Status | Access-Control-Allow-Origin |
| --- | --- | --- |
| GET www.youtube.com/watch?v=M7lc1UVf-VE | 200 | Absent |
| GET www.youtube.com/results?search_query=YouTube+Developers | 200 | Absent |
| GET www.youtube.com/feeds/videos.xml?channel_id=UC_x5XG1OV2P6uZZ5FSM9Ttw | 200 | Absent |
| OPTIONS www.youtube.com/youtubei/v1/player and /youtubei/v1/search | 403 each | Absent |
| GET www.googleapis.com/youtube/v3/videos?part=snippet&id=M7lc1UVf-VE | 403 without credentials | Tubik origin |
| GET sponsor.ajay.app/api/skipSegments/6401?category=sponsor | 200 | * |

The first three responses load outside a browser, but [CORS](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CORS)
prevents Tubik's JavaScript from reading them. The failed preflights would stop those POSTs.
The browser also [controls request headers](https://developer.mozilla.org/en-US/docs/Glossary/Forbidden_request_header)
such as Origin, and Chrome drops a custom User-Agent on fetch. WebAssembly and service
workers have the same restrictions. Even [YouTube.js's browser example](https://github.com/LuanRT/YouTube.js/blob/main/examples/browser/proxy/deno.ts)
uses a proxy. These checks do not cover every YouTube endpoint or signed CDN URL. A working
media URL alone would still leave discovery, renewal, seeking and readable audio to solve.

## What the official web APIs can deliver

### Browse and playback

- **Local subscriptions and Series.** A browser can use a [YouTube Data API key](https://developers.google.com/youtube/data/quickstart/js)
  to read public [channel uploads](https://developers.google.com/youtube/data/reference/rest/v3/channels)
  and [playlist items](https://developers.google.com/youtube/data/reference/rest/v3/playlistItems/list).
  Keep follows local. A browser key is visible, so [restrict it to the site and API](https://docs.cloud.google.com/docs/authentication/api-keys).
  All installations share [project quotas](https://developers.google.com/youtube/data/determine_quota_cost).
  The default allows 100 search calls daily and 10,000 units for ordinary reads. Each additional
  page costs another request. Prefer direct channel and playlist links for adding follows.
- **Selective search and no Trending.** [AllowlistMediaServiceRepository](../../core-domain/src/commonMain/kotlin/com/github/libretube/api/AllowlistMediaServiceRepository.kt)
  combines local hits with filtered upstream pages and checks the uploader again at playback.
  Index recent uploads locally for the PWA, label the search scope clearly and omit Trending.
  This will miss older uploads outside the index. For a mixed playlist, verify each video's
  channel ID, including on pasted links and queue changes. Reject unknown owners when the
  Allowlist is active. Avoid silently changing [YouTube search results](https://developers.google.com/youtube/terms/developer-policies-guide).
- **Foreground playback.** The [IFrame API](https://developers.google.com/youtube/iframe_api_reference)
  supports play, pause, seeking, position and available speeds. Handle blocked autoplay with a
  play button, embedding refusals (101/150) and missing client identification (153). Preserve
  the HTTP referrer. Use [`playsinline=1`](https://developers.google.com/youtube/player_parameters#playsinline)
  on iOS and expect [audible playback to need a tap](https://webkit.org/blog/6784/new-video-policies-for-ios/).
- **Allowlist.** Tubik can filter its own feed. [`rel=0`](https://developers.google.com/youtube/player_parameters#rel)
  limits related videos to the current channel. YouTube still controls player links, cards and
  ads. Its [minimum functionality rules](https://developers.google.com/youtube/terms/required-minimum-functionality)
  prohibit covering the player, and [developer policies III.I](https://developers.google.com/youtube/terms/developer-policies)
  prohibit disabling links or blocking ads. Tubik cannot guarantee the Allowlist across every surface.
- **SponsorBlock.** The [segment API](https://wiki.sponsor.ajay.app/w/API_Docs) accepts a four-character
  SHA-256 prefix. The [server middleware](https://github.com/ajayyy/SponsorBlockServer/blob/master/src/middleware/cors.ts)
  allows cross-origin reads. Tubik's [existing behavior](../../core-domain/src/commonMain/kotlin/com/github/libretube/domain/SponsorBlock.kt)
  is a manual Skip button. A timestamp beside the player could use `getCurrentTime()` and
  `seekTo()` for creator-recorded segments. This cannot skip YouTube-served ads. Confirm the
  intended controls comply with player rules and review third-party requests for child privacy.

### Music Removal and offline playback

The [IFrame API](https://developers.google.com/youtube/iframe_api_reference) exposes no decoded audio.
The [same-origin check](https://developer.mozilla.org/en-US/docs/Web/API/HTMLIFrameElement/contentDocument)
prevents access to the iframe's media element. Even for a separate media element on Tubik's page,
[Web Audio](https://webaudio.github.io/web-audio-api/#MediaElementAudioSourceOptions-security)
must output silence for a CORS-cross-origin resource. [`no-cors` fetches](https://developer.mozilla.org/en-US/docs/Web/API/Fetch_API/Using_Fetch)
return opaque responses with no readable body. If Music Removal is required, refuse playback.
The [speech-only contract](../adr/0002-mute-not-music-speech-only-removal.md) requires
silence on failure, and [Music Removal starts on](../../README.md#music-removal).

Independently, [YouTube API policies III.D, III.E and III.I](https://developers.google.com/youtube/terms/developer-policies)
restrict undocumented endpoints, scraping, audio modification, hidden playback and media caching,
and prohibit offline playback. [YouTube's general terms](https://www.youtube.com/static?template=terms)
also restrict automated access and copying. A proxy could address some network restrictions but
would confer no permission to retrieve, process or store the streams.

### Browser model check

All three [bundled ONNX files](../../app/src/main/assets) ran under
[ONNX Runtime Web](https://onnxruntime.ai/docs/get-started/with-javascript/web.html) 1.31.1
with single-threaded WebAssembly. Each session received zero-valued waveforms at 16 kHz
and reused recurrent state. I ran 10 warmup calls then timed 100 calls, checking the main
output for finite values. Times are totals in milliseconds on this development host.

| Headless browser via Playwright 1.66 | FastEnhancer Small | FastEnhancer Tiny | Silero VAD |
| --- | ---: | ---: | ---: |
| Chromium 160.0.8195.19 | 117 | 32 | 25 |
| WebKit 27.2 on Linux | 103 | 30 | 21 |

Each enhancer call returned 256 samples (16 ms). This shows the model files work in
these browsers. It excludes decoding, resampling, the [native post-filter and gate](../../native/tubik-dsp/src),
audio scheduling, speech quality and A/V sync. No YouTube playback, physical iOS testing
or sustained thermal measurement was performed.

### Children, devices and storage

- **Child-directed use.** [YouTube policies III.E and III.J](https://developers.google.com/youtube/terms/developer-policies)
  require notifying Google for a child-directed client, prohibit personalized advertising and
  YouTube writes in that client, and require checking each embedded video's
  [Made for Kids status](https://developers.google.com/youtube/data/reference/rest/v3/videos#status.madeForKids)
  and disabling tracking for those videos. Review watch history and resume tracking before rollout.
  Refresh or delete cached public API metadata within 30 days.
- **Parent PIN and Screen Pin.** A PIN can gate settings within the site. [Browser fullscreen](https://developer.mozilla.org/en-US/docs/Web/API/Fullscreen_API/Guide)
  is escapable. [Android screen pinning](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode)
  relies on a native Activity. A parent can separately start [Guided Access on iOS](https://support.apple.com/en-us/111795).
  Installing a PWA grants no equivalent device control.
- **Local state.** [Install](https://developer.mozilla.org/en-US/docs/Web/Progressive_web_apps/Guides/Installing)
  from a supporting browser and [cache the shell](https://developer.mozilla.org/en-US/docs/Web/API/Service_Worker_API/Using_Service_Workers).
  Keep settings in IndexedDB. [WebKit](https://webkit.org/blog/14403/updates-to-storage-policy/)
  can evict data and grants persistence at its discretion. Require setup again if settings disappear.
- **Feed refresh.** Refresh on open. [Periodic background sync](https://developer.mozilla.org/en-US/docs/Web/API/Web_Periodic_Background_Synchronization_API)
  has limited support. [iOS Web Push](https://webkit.org/blog/13878/web-push-for-web-apps-on-ios-and-ipados/)
  requires Home Screen installation and permission after a user gesture. [Push delivery](https://developer.mozilla.org/en-US/docs/Web/API/Push_API)
  requires a sender, so static hosting alone cannot announce new uploads while closed.

## Migration options

[Compose Multiplatform](https://kotlinlang.org/docs/multiplatform/faq.html) supports iOS and
offers a Wasm web target in beta. Tubik targets Android and JVM. Of the 208 Kotlin files in
[shared-ui commonMain](../../shared-ui/src/commonMain), only LibraryScreen directly imports
a Java class. That makes the UI worth preserving. Its [dependency graph](../../shared-ui/build.gradle.kts)
still brings in [Room](../../core-data/build.gradle.kts) and [NewPipeExtractor, Retrofit,
OkHttp and Java protobuf](../../core-youtube/build.gradle.kts). A browser build needs
separate storage, transport and playback implementations. Extract portable interfaces
before attempting a full UI port. The models, Allowlist rules and SponsorBlock timeline
tests are useful starting points even if the player changes.

| Priority | Recommended first experiment | Decision criterion |
| --- | --- | --- |
| One installable site for YouTube | Build a small viewer with local channel follows, upload search, a visible embed and manual sponsor timestamps. Use a separate web origin because the [download site's headers](../../website/_headers) disallow those connections and frames and suppress the referrer. | Proceed only if ads, unprocessed audio and links outside the curated feed are acceptable. Check embed refusals, end screens, quota use, storage resets and standalone playback on a real iPhone and iPad. |
| One installable site with Music Removal | Try a creator-authorized, browser-readable video or a local file. Feed processed samples from a worker to an [AudioWorklet](https://developer.mozilla.org/en-US/docs/Web/API/AudioWorklet). Keep the source audio disconnected from the speakers. | Verify speech-only output, seek and A/V sync at 1× and 1.5×. Force model failure, worker stalls and app resume. Require silence on failure. This path needs a different media source or authorization and access from YouTube. |
| Preserve Tubik's core behavior on iOS | Keep existing builds. Prototype authorized media access and a native iOS audio sink using the [DSP C API](../../native/tubik-dsp/include/tubik_dsp.h) before porting screens. | Verify a sustainable source of media first. The JVM extractor cannot run directly on Kotlin/Native. This path retains platform binaries. |

A household server could centralize media processing for sources that permit it and serve
a speech-only rendition to a PWA. It adds uptime, bandwidth, user privacy and access-control
responsibilities and changes [Tubik's on-device privacy model](../../PRIVACY_POLICY.md).
A [browser extension](https://developer.chrome.com/docs/extensions/develop/concepts/network-requests)
can have extra network permissions but needs a separate install and
[Safari distribution](https://developer.apple.com/documentation/safariservices/packaging-and-distributing-safari-web-extensions-with-app-store-connect).
Neither meets the static-only goal or resolves YouTube permissions.

## Can a WebAssembly player run without a backend?

**Yes for media Tubik can read.** The unresolved step for YouTube is obtaining those
bytes. [Browser Wasm](https://webassembly.org/docs/security/) inherits the page's
same-origin restrictions. Compiling an HTTP client alongside the player cannot make
the blocked responses above readable. [Emscripten](https://emscripten.org/docs/porting/networking.html)
uses browser HTTP APIs such as Fetch and XMLHttpRequest. Its TCP emulation uses
WebSockets and needs a compatible server or proxy. [WASI](https://github.com/WebAssembly/WASI/blob/main/docs/Capabilities.md)
can only use capabilities the host provides. Chrome reserves [Direct Sockets](https://developer.chrome.com/docs/iwa/direct-sockets)
for Isolated Web Apps. Installing an ordinary PWA grants no raw TCP or UDP access.

For an authorized local file or CORS-enabled stream, Tubik could control playback entirely
on device. Start with a [demuxer](https://w3c.github.io/webcodecs/samples/video-decode-display/)
to split the container into timestamped audio and video chunks. Check codec support and
decode those chunks with [WebCodecs](https://www.w3.org/TR/webcodecs/). Run the speech
models and Wasm DSP in a worker. During Music Removal, send only processed samples to
an [AudioWorklet](https://developer.chrome.com/blog/audio-worklet-design-pattern/) and
output silence if its buffer runs dry. Schedule video frames against the audio clock.
On seek, discard queued frames and samples and reset model state before resuming.
This design still needs a working source for every segment, including after a seek
or URL expiry.

### Where the current player splits

[`core-player`](../../core-player/build.gradle.kts) shares policy and coordination.
[PlaybackSession](../../core-player/src/commonMain/kotlin/com/github/libretube/player/PlaybackSession.kt)
tracks speed, Channel Opt-Out and overload state. It uses JVM synchronization and
[NativeMusicRemovalBridge](../../core-player/src/commonMain/kotlin/com/github/libretube/player/NativeMusicRemovalBridge.kt)
loads a JNI library. Desktop opens and decodes the actual media in
[DesktopGrabbers](../../desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/DesktopGrabbers.kt)
and schedules sound through [AudioPipeline](../../desktopApp/src/jvmMain/kotlin/com/github/libretube/desktop/player/AudioPipeline.kt).
A Wasm build would need browser implementations of those functions. Compiling FFmpeg
would address decoding only after the browser has provided the bytes.

### Browser networking experiment

A temporary Wasm module called an imported Fetch adapter from a synthetic HTTPS page
at `https://tubik-local.test`. The adapter omitted credentials, copied the returned bytes
into Wasm memory and let the module read the first word. Both browsers used their normal
cross-origin checks. The YouTube and SponsorBlock URLs were the same as in the HTTP checks.

| Resource | Chromium 160 | Linux WebKit 27.2 |
| --- | --- | --- |
| YouTube watch page and channel RSS | Both blocked by CORS | Both blocked by CORS |
| Watch page with `mode: "no-cors"` | Opaque, 0 readable bytes | Opaque, 0 readable bytes |
| SponsorBlock segment data | 200, 12,390 bytes | 200, 12,391 bytes |
| [MDN MP4](https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4), bytes 0–4095 | 206, 4,096 bytes | 206, 4,096 bytes |

This tests the browser network boundary, without porting the player or testing a signed
YouTube media URL. The first requirement for reconsidering a migration is a supported
way for an ordinary web origin to resolve a video ID, read its media, seek and renew
access without a helper. A successful test with a supplied URL covers only part of that.
