#!/usr/bin/env python3
"""Checks a generated fixture's decoded marker alignment without the scorer's detectors.

Audio: decodes raw 48 kHz PCM, applies a first difference (a crude high-pass that removes the
low-passed music) and takes the first sample above a fraction of the syllable's peak near each
marker. Video: decodes a small gray patch inside the flash box and takes the first bright frame.
Both are compared with the manifest, so an encoder delay, a dropped flash or a misplaced
syllable is caught independently of avsync_core's silencedetect/signalstats parsing.

    python3 tools/av-sync/avsync_verify.py build/av-sync/avsync_60s_seed48.mp4 build/av-sync/avsync_60s_seed48.json
"""

from __future__ import annotations

import argparse
import array
import json
import subprocess
import sys
from pathlib import Path

RATE = 48_000
PATCH = (10, 10, 225, 105)  # w, h, x, y: inside the box, clear of the digit
ONSET_FRACTION = 0.2


def decode(cmd: list[str]) -> bytes:
    return subprocess.run(cmd, check=True, capture_output=True).stdout


def audio_onsets(mp4: Path, times: list[float]) -> list[float | None]:
    pcm = array.array("h", decode(["ffmpeg", "-v", "error", "-i", str(mp4), "-map", "0:a:0", "-ac", "1",
                                   "-ar", str(RATE), "-f", "s16le", "-"]))
    out: list[float | None] = []
    for t in times:
        lo, hi = max(1, int((t - 0.5) * RATE)), min(len(pcm), int((t + 0.5) * RATE))
        diff = [abs(pcm[i] - pcm[i - 1]) for i in range(lo, hi)]
        peak = max(diff, default=0)
        if peak < 500:
            out.append(None)
            continue
        first = next(i for i, d in enumerate(diff) if d >= ONSET_FRACTION * peak)
        out.append((lo + first) / RATE)
    return out


def video_flashes(mp4: Path, fps: int) -> list[float]:
    w, h, x, y = PATCH
    raw = decode(["ffmpeg", "-v", "error", "-i", str(mp4), "-map", "0:v:0", "-vf",
                  f"crop={w}:{h}:{x}:{y},format=gray", "-f", "rawvideo", "-"])
    size = w * h
    flashes = []
    lit = False
    for n in range(len(raw) // size):
        bright = sum(raw[n * size:(n + 1) * size]) / size > 128
        if bright and not lit:
            flashes.append(n / fps)
        lit = bright
    return flashes


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("fixture", type=Path)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--max-error-ms", type=float, default=2.0, help="allowed audio onset error")
    args = parser.parse_args()
    manifest = json.loads(args.manifest.read_text())
    fps = manifest["fps"]
    times = [m["t"] for m in manifest["markers"]]
    onsets = audio_onsets(args.fixture, times)
    flashes = video_flashes(args.fixture, fps)
    ok = len(flashes) == len(times)
    print(f"markers {len(times)}  flashes {len(flashes)}  syllable {manifest['syllable']}")
    print("seq  section  manifest_s  flash_s  onset_s  flash_err_ms  onset_err_ms")
    for m, onset in zip(manifest["markers"], onsets):
        flash = min(flashes, key=lambda f: abs(f - m["t"]), default=None)
        flash_err = None if flash is None else (flash - m["t"]) * 1000
        onset_err = None if onset is None else (onset - m["t"]) * 1000
        good = (flash_err is not None and abs(flash_err) < 1000 / fps / 2
                and onset_err is not None and abs(onset_err) <= args.max_error_ms)
        ok &= good
        fmt = lambda v, f: "missing" if v is None else format(v, f)  # noqa: E731
        print(f"{m['seq']:>3}  {m['section']:<7}  {m['t']:>10.3f}  {fmt(flash, '7.3f')}  {fmt(onset, '7.4f')}  "
              f"{fmt(flash_err, '+12.1f')}  {fmt(onset_err, '+12.2f')}{'' if good else '  <-- FAIL'}")
    print("ALIGNED" if ok else "MISALIGNED")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
