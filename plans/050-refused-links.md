# 050 · Keep playing when YouTube refuses a link

## Status

DONE · P1 · Effort M · Risk MED · bug · Planned at `f820f3818`, 2026-12-29.

| Step | What | Status |
|---|---|---|
| 1 | Shared rule and Desktop: reopen through HLS | DONE |
| 2 | Android: the same rule | DONE |
| 3 | Downloads: up to three fresh links | DONE |
| 4 | Weekly check past the first minute, and the PoToken notes | DONE |
| — | Hand testing | DONE: the user tested on 2026-12-29 and approved the release |
| — | Release | DONE: Android v2.6.1 / Desktop v0.8.1, 2026-12-29 |

One commit per step, each after `./tools/quality/gate.sh fast` and then `full` pass. Commit locally. **Ask the user before every push.**

## Why this matters

YouTube limits some links it gives to the VISIONOS client, the one NewPipeExtractor uses: every direct file in that reply answers HTTP 403 to any range past about the first minute. Measured on 2026-12-29: 16 of 59 fresh replies through the app's own code, and 2 of 8 through a script. Another link usually works, so retrying makes failures rarer but doesn't end them. Upstream: NewPipe #13824, yt-dlp #18323.

## What was measured (2026-12-29)

| Question | Answer |
|---|---|
| Do smaller ranges help? | No. The limit is a time in the video, not a size. |
| Does the HLS playlist of a limited reply work? | Yes, 3 of 3. Two were checked at the start, 3 minutes in and 90 % in, the third in the middle, for audio and video, while direct files of the same reply answered 403. |
| Does HLS offer the same quality? | Yes, up to the same height in every reply checked (7 videos). |
| Is HLS always there? | It was in every reply checked. |
| Does another client avoid the limit? | IOS_PRODUCER answered 206 in both cases. It has at most 1080p H.264 and no captions, and yt-dlp expects it to be limited too. |

A PoToken from an OS WebView (`docs/design/desktop-potoken.md`) was the planned fallback. It is not pursued: BotGuard vouches for YouTube's web clients, and yt-dlp knows no token for VISIONOS.

Don't measure with many requests. About 60 extractions within minutes made YouTube block the address for a while.

## Decisions

- The order stays: one renewal, one reopening, then the user. A reopening that follows a refused renewal uses HLS, if there is any. After a lost connection the direct links stay, as they offer more.
- That holds until another video starts, so changing the quality doesn't go back to refused links.
- `StreamRecovery` and `PlaybackStreamResolver` decide. The apps only open what they are given.
- Downloads don't use HLS, as it would mean joining its parts into a file. They ask for up to three fresh links without progress in between, which leaves well under 1 in 100 files failing at the measured rate.
- YouTube's playlist lists every quality and dub and marks no default. Android's player chooses by its own rules. Desktop must choose before FFmpeg opens anything, by the rules of `DesktopStreamSelector`: the height limit and the original language, or what the user picked.
