#!/usr/bin/env python3
"""Generates a local A/V sync fixture for plan 048 (needs ffmpeg; libflite is optional).

The fixture is an MP4 (H.264 + AAC) with a marker every 5-8 s: a spoken syllable whose onset is
exactly on a video frame where a white box flashes and the marker's sequence number is shown.
Each 60 s cycle has speech alone, speech over music (low-passed so the scorer still finds the
syllable) and a mostly silent pause stretch. A JSON manifest records the schedule.

Generated files go to --out (default build/av-sync); keep them out of Git.

    python3 tools/av-sync/avsync_fixture.py --mode smoke          # 60 s
    python3 tools/av-sync/avsync_fixture.py --mode long --duration 3600
"""

from __future__ import annotations

import argparse
import json
import math
import random
import shutil
import struct
import subprocess
import sys
import tempfile
import wave
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import avsync_core as core  # noqa: E402

STEM_RATE = 16_000
FLASH_FRAMES = 3
ONSET_FRACTION = 0.25
RAMP_SAMPLES = STEM_RATE // 2000
DEFAULT_WORD = "ta"
MUSIC_RAMP_S = 1.0
MODES = {"smoke": 60.0, "long": 1800.0}


def run(cmd: list[str]) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, check=True, capture_output=True, text=True)


def has_flite() -> bool:
    out = subprocess.run(["ffmpeg", "-hide_banner", "-filters"], capture_output=True, text=True)
    return " flite " in out.stdout


def synthetic_syllable(rate: int, seed: int = 48) -> list[int]:
    """A fricative burst then a voiced vowel (pulse train through two formant resonators)."""
    rng = random.Random(seed)
    out: list[int] = []
    for i in range(int(0.06 * rate)):  # /s/: high-passed noise
        out.append(int(9000 * (rng.uniform(-1, 1) - rng.uniform(-1, 1)) * min(1.0, i / (0.01 * rate))))
    state = [[0.0, 0.0], [0.0, 0.0]]
    formants = [(730.0, 90.0), (1090.0, 110.0)]
    n = int(0.22 * rate)
    for i in range(n):
        f0 = 140.0 * (1.0 - 0.1 * i / n)
        x = 1.0 if (i % max(1, int(rate / f0))) == 0 else 0.0
        y = 0.0
        for k, (freq, bw) in enumerate(formants):
            r = math.exp(-math.pi * bw / rate)
            c = 2 * r * math.cos(2 * math.pi * freq / rate)
            v = x + c * state[k][0] - r * r * state[k][1]
            state[k][1], state[k][0] = state[k][0], v
            y += v
        env = math.sin(math.pi * i / n)
        out.append(max(-32767, min(32767, int(2500 * y * env))))
    return out


def read_wav_mono(path: Path) -> tuple[list[int], int]:
    with wave.open(str(path), "rb") as w:
        frames = w.readframes(w.getnframes())
        return list(struct.unpack(f"<{len(frames) // 2}h", frames)), w.getframerate()


def write_wav_mono(path: Path, samples: list[int], rate: int) -> None:
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(struct.pack(f"<{len(samples)}h", *samples))


def score_audio_filter() -> str:
    return "highpass=f=2000,highpass=f=2000,silencedetect=noise=-38dB:d=0.12"


def make_syllable(work: Path, prefer_flite: bool = True, word: str = DEFAULT_WORD) -> tuple[list[int], str]:
    raw = work / "syllable_raw.wav"
    if prefer_flite and has_flite():
        run(["ffmpeg", "-hide_banner", "-y", "-f", "lavfi", "-i", f"flite=text='{word}':voice=kal16",
             "-ar", str(STEM_RATE), "-ac", "1", str(raw)])
        source = f"flite:kal16:{word}"
    else:
        write_wav_mono(raw, synthetic_syllable(STEM_RATE), STEM_RATE)
        source = "synthetic-formant"
    samples, _ = read_wav_mono(raw)
    return steep_onset(samples), source


def steep_onset(samples: list[int]) -> list[int]:
    """Starts the syllable where its high-frequency part reaches a quarter of its peak.

    A syllable that fades in has no single onset: detectors with different thresholds disagree
    by ~10 ms. A steep start puts every reasonable threshold within a fraction of a millisecond.
    """
    # Measured on the first difference: detectors high-pass to ignore the (low-passed) music.
    diff = [0] + [abs(b - a) for a, b in zip(samples, samples[1:])]
    peak = max(diff)
    start = next(i for i, d in enumerate(diff) if d >= ONSET_FRACTION * peak)
    out = samples[start:]
    for i in range(min(RAMP_SAMPLES, len(out))):
        out[i] = int(out[i] * (i + 1) / RAMP_SAMPLES)
    return out


def write_speech_stem(path: Path, markers: list[core.Marker], syllable: list[int], duration: float) -> None:
    total = int(round(duration * STEM_RATE))
    blob = struct.pack(f"<{len(syllable)}h", *syllable)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(STEM_RATE)
        pos = 0
        for m in markers:
            start = int(round(m.t * STEM_RATE))
            if start < pos:
                continue
            w.writeframes(b"\0\0" * (start - pos))
            n = min(len(syllable), total - start)
            w.writeframes(blob[: 2 * n])
            pos = start + n
        w.writeframes(b"\0\0" * max(0, total - pos))


def video_script(markers: list[core.Marker], fps: int, duration: float) -> str:
    flash = FLASH_FRAMES / fps
    # Half a frame of slack each side: marker times are rounded, frame times are exact.
    half = 0.5 / fps
    on = "+".join(f"between(t,{m.t - half:.6f},{m.t + flash - half:.6f})" for m in markers) or "0"
    seq = "+".join(f"gte(t,{m.t - half:.6f})" for m in markers) or "0"
    # Music fades in and out over MUSIC_RAMP_S, per sample: a hard switch is a broadband click
    # that both detectors would take for a syllable.
    _, music_start, music_end = next(sec for sec in core.SECTIONS if sec[0] == "music")
    phase = f"mod(t,{core.CYCLE_S})"
    envelope = f"clip(min({phase}-{music_start},{music_end}-{phase})/{MUSIC_RAMP_S},0,1)"
    return (
        f"color=c=0x101010:s=640x360:r={fps}:d={duration},"
        f"drawbox=x=220:y=100:w=200:h=160:color=white:t=fill:enable='{on}',"
        f"drawtext=fontcolor=black:fontsize=96:x=(w-text_w)/2:y=(h-text_h)/2:"
        f"text='%{{eif\\:{seq}-1\\:d}}':enable='{on}'[v];"
        f"aevalsrc='{envelope}*(0.08*sin(2*PI*196*t)+0.06*sin(2*PI*247*t)+0.05*sin(2*PI*294*t)"
        f"+0.04*sin(2*PI*98*t)*sin(2*PI*2*t))':s=48000:d={duration},"
        f"lowpass=f=900,lowpass=f=900[music];"
        f"[1:a]aresample=48000[speech];"
        f"[speech][music]amix=inputs=2:normalize=0,pan=stereo|c0=c0|c1=c0[a]"
    )


def generate(out_dir: Path, duration: float, seed: int, fps: int, prefer_flite: bool = True,
             word: str = DEFAULT_WORD) -> Path:
    if shutil.which("ffmpeg") is None:
        raise SystemExit("ffmpeg is required")
    out_dir.mkdir(parents=True, exist_ok=True)
    markers = [core.Marker(m.seq, round(round(m.t * fps) / fps, 6), m.section)
               for m in core.schedule(duration, seed)]
    with tempfile.TemporaryDirectory(dir=out_dir) as tmp:
        work = Path(tmp)
        syllable, source = make_syllable(work, prefer_flite, word)
        stem = work / "speech.wav"
        write_speech_stem(stem, markers, syllable, duration)
        graph = work / "graph.txt"
        graph.write_text(video_script(markers, fps, duration))
        name = f"avsync_{int(duration)}s_seed{seed}"
        mp4 = out_dir / f"{name}.mp4"
        run(["ffmpeg", "-hide_banner", "-y", "-f", "lavfi", "-i", "anullsrc=r=48000:cl=mono",
             "-i", str(stem), "-filter_complex_script", str(graph), "-map", "[v]", "-map", "[a]",
             "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-g", str(fps),
             "-c:a", "aac", "-b:a", "128k", "-t", str(duration), "-movflags", "+faststart", str(mp4)])
    manifest = out_dir / f"{name}.json"
    manifest.write_text(json.dumps({
        "duration_s": duration, "seed": seed, "fps": fps, "syllable": source,
        "flash_frames": FLASH_FRAMES, "audio_filter": score_audio_filter(),
        "markers": [{"seq": m.seq, "t": m.t, "section": m.section} for m in markers],
    }, indent=1))
    return mp4


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--mode", choices=sorted(MODES), default="smoke")
    parser.add_argument("--duration", type=float, help="seconds; overrides --mode")
    parser.add_argument("--seed", type=int, default=48)
    parser.add_argument("--fps", type=int, default=30)
    parser.add_argument("--out", type=Path, default=Path("build/av-sync"))
    parser.add_argument("--synthetic", action="store_true",
                        help="use the built-in formant syllable even if ffmpeg has libflite")
    parser.add_argument("--word", default=DEFAULT_WORD, help="flite text for the marker syllable (letters only)")
    args = parser.parse_args()
    if not args.word.isalpha():
        parser.error("--word must be letters only")
    mp4 = generate(args.out, args.duration or MODES[args.mode], args.seed, args.fps,
                   prefer_flite=not args.synthetic, word=args.word)
    print(mp4)


if __name__ == "__main__":
    main()
