#!/usr/bin/env python3
"""Runs a fixture's audio through the real Music Removal models offline and scores the result.

Answers two questions before any device session: does every marker survive the voice gate
(speech alone, speech over music, after pauses), and how far does the processed speech lag the
picture when nothing compensates the DSP delay (as on Android, which has no latency correction;
desktop subtracts it). Run from the repository root with JDK 21:

    python3 tools/av-sync/avsync_mr_offline.py build/av-sync/avsync_60s_seed48.mp4 build/av-sync/avsync_60s_seed48.json

Uses `./gradlew :core-player:jvmTest --tests '*MusicRemovalFixtureProbe*'`, which is skipped
whenever its input file is absent.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PROBE = ROOT / "build/av-sync/mr-probe"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("fixture", type=Path)
    parser.add_argument("manifest", type=Path)
    args = parser.parse_args()
    fixture, manifest = args.fixture.resolve(), args.manifest.resolve()
    PROBE.mkdir(parents=True, exist_ok=True)
    for stale in ("output.s16le", "latency_samples.txt"):
        (PROBE / stale).unlink(missing_ok=True)
    probe_input = PROBE / "input.s16le"
    try:
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(fixture), "-map", "0:a:0", "-ac", "2",
                        "-ar", "48000", "-f", "s16le", str(probe_input)], check=True)
        subprocess.run(["./gradlew", "--console=plain", "-q", ":core-player:jvmTest", "--tests",
                        "*MusicRemovalFixtureProbe*", "--rerun"], check=True, cwd=ROOT)
    finally:
        # The probe runs whenever this file exists: never leave it for ordinary test runs.
        probe_input.unlink(missing_ok=True)
    if not (PROBE / "output.s16le").is_file():
        print("probe did not run (no output)", file=sys.stderr)
        return 2
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(fixture), "-f", "s16le", "-ar", "16000", "-ac", "1",
                    "-i", str(PROBE / "output.s16le"), "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy",
                    "-c:a", "pcm_s16le", str(PROBE / "processed.mov")], check=True)
    latency = int((PROBE / "latency_samples.txt").read_text())
    print(f"latency_samples {latency} ({latency / 16:.1f} ms at 16 kHz)", flush=True)
    score = Path(__file__).resolve().parent / "avsync_score.py"
    status = 0
    for label, media in (("removal off (fixture)", fixture), ("removal on, uncompensated", PROBE / "processed.mov")):
        print(f"== {label}", flush=True)
        report = PROBE / ("report-off.json" if media == fixture else "report-on.json")
        status |= subprocess.run([sys.executable, str(score), str(media), str(manifest),
                                  "--json", str(report)]).returncode
    return status


if __name__ == "__main__":
    sys.exit(main())
