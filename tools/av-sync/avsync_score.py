#!/usr/bin/env python3
"""Scores A/V sync in a capture of the plan 048 fixture (needs ffmpeg).

The capture can be a screen recording or a camera recording of the device playing the fixture
(with its audio). Flashes are found from the frame brightness (optionally inside --crop
w:h:x:y), speech onsets from the high-passed audio, and both are matched to the fixture's
schedule by sequence number. The capture may start anywhere in the fixture.

    python3 tools/av-sync/avsync_score.py capture.mp4 build/av-sync/avsync_60s_seed48.json
    python3 tools/av-sync/avsync_score.py capture.mp4 manifest.json --json report.json

Exit status: 0 when the capture passes the plan's thresholds, 1 when it does not.
Offsets are video - audio: positive means the audio leads the video.
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import avsync_core as core  # noqa: E402


def video_flashes(capture: Path, crop: str | None) -> list[float]:
    chain = (f"crop={crop}," if crop else "") + "signalstats,metadata=print:file=-"
    out = subprocess.run(["ffmpeg", "-hide_banner", "-nostats", "-i", str(capture), "-map", "0:v:0",
                          "-vf", chain, "-f", "null", "-"], check=True, capture_output=True, text=True)
    series = core.parse_yavg(out.stdout)
    if not series:
        return []
    levels = sorted(v for _, v in series)
    low, high = core.percentile(levels, 0.05), core.percentile(levels, 0.995)
    return core.rising_edges(series, threshold=(low + high) / 2.0)


def audio_onsets(capture: Path, audio_filter: str) -> tuple[list[float], float]:
    out = subprocess.run(["ffmpeg", "-hide_banner", "-nostats", "-i", str(capture), "-map", "0:a:0",
                          "-af", audio_filter, "-f", "null", "-"], check=True, capture_output=True, text=True)
    return core.parse_silencedetect(out.stderr)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("capture", type=Path)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--crop", help="ffmpeg crop w:h:x:y around the flashing box")
    parser.add_argument("--json", type=Path, help="write the full report here")
    args = parser.parse_args()

    manifest = json.loads(args.manifest.read_text())
    markers = [core.Marker(m["seq"], m["t"], m["section"]) for m in manifest["markers"]]
    video = video_flashes(args.capture, args.crop)
    audio, silent = audio_onsets(args.capture, manifest["audio_filter"])
    # Put the capture on the fixture timeline using the flashes (the capture may start anywhere).
    start = core.estimate_offset([m.t for m in markers], video, max_offset_s=float("inf"))
    video = [t - start for t in video]
    audio = [t - start for t in audio]
    first, last = (video[0], video[-1]) if video else (0.0, 0.0)
    covered = [m for m in markers if first - 1.0 <= m.t <= last + 1.0]
    report = core.score(covered, video, audio, muted_s=silent)
    if args.json:
        args.json.write_text(report.to_json())
    print(f"markers {report.markers}  matched {report.matched}  "
          f"missing audio {len(report.missing_audio)}  missing video {len(report.missing_video)}")
    print(f"median {report.median_ms:+.1f} ms  |p95| {report.abs_p95_ms:.1f} ms  worst {report.worst_ms:+.1f} ms  "
          f"drift {report.drift_ms:+.1f} ms  largest step {report.largest_step_ms:.1f} ms  silent {silent:.1f} s")
    ok = report.passes()
    print("PASS" if ok else "FAIL")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
