"""Pure A/V sync scoring logic for plan 048 (stdlib only, no I/O).

Conventions
-----------
* Times are seconds on the capture (or fixture) timeline.
* offset = video display time - audible speech time. Positive means the audio leads the video
  (lips behind voices, the reported symptom); negative means the audio lags.
* Markers are matched by sequence number through the known schedule, never by nearest event
  alone, so a missing marker is reported instead of silently pairing with its neighbour.
"""

from __future__ import annotations

import bisect
import json
import math
import random
from dataclasses import asdict, dataclass, field

CYCLE_S = 60.0
# Section of each 60 s cycle: speech alone, speech over music, then mostly pauses.
SECTIONS = (("speech", 0.0, 20.0), ("music", 20.0, 40.0), ("pause", 40.0, 60.0))
MIN_INTERVAL_S = 5.0
MAX_INTERVAL_S = 8.0


@dataclass(frozen=True)
class Marker:
    seq: int
    t: float
    section: str


def section_at(t: float) -> str:
    phase = t % CYCLE_S
    for name, start, end in SECTIONS:
        if start <= phase < end:
            return name
    return SECTIONS[-1][0]


def schedule(duration_s: float, seed: int = 48, lead_in_s: float = 2.0) -> list[Marker]:
    """Irregular marker times (5-8 s apart; one in each pause stretch) from a seeded RNG.

    Irregular spacing makes the pattern self-locating: a global offset of up to about half the
    minimum interval, or a whole missing marker, cannot be mistaken for a shift by one marker.
    """
    rng = random.Random(seed)
    markers: list[Marker] = []
    t = lead_in_s
    seq = 0
    while t < duration_s - 1.0:
        section = section_at(t)
        markers.append(Marker(seq, round(t, 3), section))
        seq += 1
        step = rng.uniform(MIN_INTERVAL_S, MAX_INTERVAL_S)
        if section == "pause" or section_at(t + step) == "pause":
            # Leave the pause stretch mostly silent: one marker near its middle at most.
            cycle_start = math.floor(t / CYCLE_S) * CYCLE_S
            mid = cycle_start + 50.0
            nxt = mid if t < mid - MIN_INTERVAL_S else cycle_start + CYCLE_S + rng.uniform(0.5, 2.0)
            step = max(step, nxt - t)
        t += step
    return markers


def _nearest(sorted_values: list[float], x: float) -> float:
    i = bisect.bisect_left(sorted_values, x)
    near = [sorted_values[j] for j in (i - 1, i) if 0 <= j < len(sorted_values)]
    return min(near, key=lambda v: abs(v - x))


# The reported symptom is a 1-3 s lead; search a little wider so it is measured, not missed.
MAX_OFFSET_S = 4.0
MATCH_TOLERANCE_S = 0.25
LOCAL_WINDOW = 6
UNBOUNDED_ANCHORS = 10


def estimate_offset(expected: list[float], detected: list[float],
                    max_offset_s: float = MAX_OFFSET_S,
                    tolerance_s: float = MATCH_TOLERANCE_S) -> float:
    """Global shift of [detected] against [expected] that matches the most events.

    Offsets larger than the marker spacing are unambiguous because the spacing is irregular: a
    wrong shift lines up with one or two markers, the right one with all of them.
    """
    return _supported_shift(expected, sorted(detected), max_offset_s, tolerance_s)[0]


def _supported_shift(expected: list[float], ordered: list[float], max_offset_s: float,
                     tolerance_s: float) -> tuple[float, int]:
    """The best shift and how many of [expected] it matches (0 when nothing matches)."""
    if not expected or not ordered:
        return 0.0, 0
    candidates = set()
    if math.isinf(max_offset_s):
        # Unbounded (a capture that may start anywhere): the first detected events must match
        # some marker, so pair them with every marker.
        candidates.update(round(d - e, 3) for d in ordered[:UNBOUNDED_ANCHORS] for e in expected)
    else:
        for e in expected[:40]:
            lo = bisect.bisect_left(ordered, e - max_offset_s)
            hi = bisect.bisect_right(ordered, e + max_offset_s)
            candidates.update(round(d - e, 3) for d in ordered[lo:hi])
    best_key = None
    best_shift = 0.0
    for shift in candidates:
        errors = [abs(_nearest(ordered, e + shift) - e - shift) for e in expected]
        hits = [x for x in errors if x <= tolerance_s]
        key = (len(hits), -sum(hits), -abs(shift))
        if best_key is None or key > best_key:
            best_key, best_shift = key, shift
    return best_shift, (best_key[0] if best_key else 0)


def assign(markers: list[Marker], detected: list[float],
           max_offset_s: float = MAX_OFFSET_S,
           tolerance_s: float = MATCH_TOLERANCE_S) -> dict[int, float]:
    """Pairs detected events with schedule markers by sequence; unmatched markers are absent.

    Each marker is tried at the shift that best explains the markers just before it and at the
    shift that best explains the markers just after it, so slow drift and sudden steps (a
    resync, or a lead that appears mid-run) are both followed. A detected event is used once.
    """
    expected = [m.t for m in markers]
    ordered = sorted(detected)
    used: set[float] = set()
    out: dict[int, float] = {}
    for i, m in enumerate(markers):
        before = expected[max(0, i - LOCAL_WINDOW + 1): i + 1]
        after = expected[i: i + LOCAL_WINDOW]
        best = None  # (-support, error, event): the best-supported shift wins, then the closest
        for shift, support in (_supported_shift(before, ordered, max_offset_s, tolerance_s),
                               _supported_shift(after, ordered, max_offset_s, tolerance_s)):
            lo = bisect.bisect_left(ordered, m.t + shift - tolerance_s)
            hi = bisect.bisect_right(ordered, m.t + shift + tolerance_s)
            for d in ordered[lo:hi]:
                key = (-support, abs(d - m.t - shift), d)
                if d not in used and (best is None or key < best):
                    best = key
        if best is not None:
            used.add(best[2])
            out[m.seq] = best[2]
    return out


def percentile(values: list[float], q: float) -> float:
    if not values:
        return math.nan
    ordered = sorted(values)
    k = (len(ordered) - 1) * q
    lo = math.floor(k)
    hi = math.ceil(k)
    return ordered[lo] + (ordered[hi] - ordered[lo]) * (k - lo)


@dataclass
class Report:
    markers: int
    matched: int
    missing_audio: list[int]
    missing_video: list[int]
    median_ms: float
    abs_p95_ms: float
    worst_ms: float
    drift_ms: float
    largest_step_ms: float
    muted_s: float
    offsets_ms: dict[int, float] = field(default_factory=dict)

    def passes(self, abs_p95_limit_ms: float = 50.0, drift_limit_ms: float = 20.0,
               max_missing_fraction: float = 0.02) -> bool:
        """Never passes on silence: too many missing markers fail regardless of offsets."""
        if self.markers == 0 or self.matched == 0:
            return False
        missing = len(set(self.missing_audio) | set(self.missing_video))
        return (missing <= max_missing_fraction * self.markers
                and self.abs_p95_ms <= abs_p95_limit_ms
                and abs(self.drift_ms) <= drift_limit_ms)

    def to_json(self) -> str:
        return json.dumps(asdict(self), indent=2, sort_keys=True)


def _window_medians(points: list[tuple[float, float]], window_s: float) -> list[float]:
    if not points:
        return []
    start = points[0][0]
    buckets: dict[int, list[float]] = {}
    for t, v in points:
        buckets.setdefault(int((t - start) // window_s), []).append(v)
    return [percentile(buckets[k], 0.5) for k in sorted(buckets)]


def score(markers: list[Marker], video_times: list[float], audio_times: list[float],
          muted_s: float = 0.0, window_s: float = 60.0) -> Report:
    """Scores paired markers. [muted_s] is the silent time measured in the capture."""
    video = assign(markers, video_times)
    audio = assign(markers, audio_times)
    offsets = {s: (video[s] - audio[s]) * 1000.0 for s in sorted(set(video) & set(audio))}
    values = list(offsets.values())
    by_time = [(audio[s], offsets[s]) for s in offsets]
    medians = _window_medians(by_time, window_s)
    steps = [abs(b - a) for a, b in zip(medians, medians[1:])]
    seqs = [m.seq for m in markers]
    return Report(
        markers=len(markers),
        matched=len(offsets),
        missing_audio=[s for s in seqs if s not in audio],
        missing_video=[s for s in seqs if s not in video],
        median_ms=percentile(values, 0.5),
        abs_p95_ms=percentile([abs(v) for v in values], 0.95),
        worst_ms=max(values, key=abs) if values else math.nan,
        drift_ms=(medians[-1] - medians[0]) if len(medians) >= 2 else 0.0,
        largest_step_ms=max(steps) if steps else 0.0,
        muted_s=muted_s,
        offsets_ms=offsets,
    )


def rising_edges(samples: list[tuple[float, float]], threshold: float,
                 min_gap_s: float = 1.0) -> list[float]:
    """Times where a (time, level) series rises through [threshold], debounced."""
    out: list[float] = []
    above = False
    for t, v in samples:
        if v >= threshold and not above and (not out or t - out[-1] >= min_gap_s):
            out.append(t)
        above = v >= threshold
    return out


def parse_silencedetect(stderr: str, min_gap_s: float = 1.0) -> tuple[list[float], float]:
    """Sound onsets (silence ends) and total silent seconds from ffmpeg silencedetect output."""
    onsets: list[float] = []
    silent = 0.0
    for line in stderr.splitlines():
        if "silence_end:" in line:
            parts = line.split("silence_end:")[1].split("|")
            t = float(parts[0].strip())
            if not onsets or t - onsets[-1] >= min_gap_s:
                onsets.append(t)
            if len(parts) > 1 and "silence_duration:" in parts[1]:
                silent += float(parts[1].split("silence_duration:")[1].strip())
    return onsets, silent


def parse_yavg(metadata: str) -> list[tuple[float, float]]:
    """(pts_time, YAVG) pairs from `metadata=print` output of the signalstats filter."""
    out: list[tuple[float, float]] = []
    t = None
    for line in metadata.splitlines():
        if line.startswith("frame:") and "pts_time:" in line:
            t = float(line.split("pts_time:")[1].split()[0])
        elif line.startswith("lavfi.signalstats.YAVG=") and t is not None:
            out.append((t, float(line.split("=", 1)[1])))
            t = None
    return out
