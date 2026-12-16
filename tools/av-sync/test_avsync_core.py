"""Reference scoring tests for plan 048's A/V sync scorer (stdlib unittest, hermetic)."""

import math
import random
import unittest

import avsync_core as core


def markers(duration_s=600.0):
    return core.schedule(duration_s, seed=7)


class ScheduleTest(unittest.TestCase):
    def test_is_seeded_irregular_and_covers_every_section(self):
        a = markers()
        self.assertEqual(a, markers())
        gaps = [y.t - x.t for x, y in zip(a, a[1:])]
        self.assertGreaterEqual(min(gaps), core.MIN_INTERVAL_S - 1e-9)
        self.assertGreater(len({round(g, 2) for g in gaps}), len(gaps) // 2)
        self.assertEqual({"speech", "music", "pause"}, {m.section for m in a})
        self.assertEqual(list(range(len(a))), [m.seq for m in a])

    def test_pause_stretches_stay_mostly_silent(self):
        per_cycle = {}
        for m in markers(3600.0):
            if m.section == "pause":
                per_cycle.setdefault(int(m.t // core.CYCLE_S), []).append(m)
        self.assertTrue(per_cycle)
        self.assertTrue(all(len(v) <= 1 for v in per_cycle.values()))


class ScoreTest(unittest.TestCase):
    def setUp(self):
        self.m = markers()
        self.rng = random.Random(1)

    def jitter(self, s=0.004):
        return self.rng.uniform(-s, s)

    def test_audio_leading_video_is_positive(self):
        video = [m.t + 0.040 + self.jitter() for m in self.m]
        audio = [m.t + self.jitter() for m in self.m]
        report = core.score(self.m, video, audio)
        self.assertEqual(len(self.m), report.matched)
        self.assertAlmostEqual(40.0, report.median_ms, delta=3.0)
        self.assertLess(report.abs_p95_ms, 50.0)
        self.assertTrue(report.passes())

    def test_a_two_second_lead_is_measured_not_mismatched(self):
        video = [m.t + 2.0 for m in self.m]
        audio = [m.t for m in self.m]
        report = core.score(self.m, video, audio)
        self.assertEqual(len(self.m), report.matched)
        self.assertAlmostEqual(2000.0, report.median_ms, delta=1.0)
        self.assertFalse(report.passes())

    def test_audio_lagging_video_is_negative(self):
        video = [m.t for m in self.m]
        audio = [m.t + 0.120 for m in self.m]
        report = core.score(self.m, video, audio)
        self.assertAlmostEqual(-120.0, report.median_ms, delta=1.0)
        self.assertAlmostEqual(-120.0, report.worst_ms, delta=1.0)

    def test_missing_markers_are_reported_by_sequence(self):
        drop = {3, 4, 17}
        video = [m.t for m in self.m]
        audio = [m.t for m in self.m if m.seq not in drop]
        report = core.score(self.m, video, audio)
        self.assertEqual(sorted(drop), report.missing_audio)
        self.assertEqual([], report.missing_video)
        self.assertEqual(len(self.m) - len(drop), report.matched)
        self.assertAlmostEqual(0.0, report.median_ms, delta=1e-6)

    def test_a_step_in_drift_is_found(self):
        step_at = 300.0
        video = [m.t for m in self.m]
        audio = [m.t - (0.5 if m.t >= step_at else 0.0) for m in self.m]  # audio jumps ahead
        report = core.score(self.m, video, audio)
        self.assertEqual(len(self.m), report.matched)
        self.assertAlmostEqual(500.0, report.drift_ms, delta=1.0)
        self.assertAlmostEqual(500.0, report.largest_step_ms, delta=1.0)
        self.assertFalse(report.passes())

    def test_the_reported_three_second_lead_is_measured(self):
        for lead in (3.0, -3.0):
            video = [m.t + lead for m in self.m]
            audio = [m.t + self.jitter() for m in self.m]
            report = core.score(self.m, video, audio)
            self.assertEqual(len(self.m), report.matched, lead)
            self.assertAlmostEqual(lead * 1000.0, report.median_ms, delta=5.0)

    def test_a_sudden_one_and_a_half_second_step_keeps_every_marker(self):
        step_at = 300.0
        video = [m.t for m in self.m]
        audio = [m.t - (1.5 if m.t >= step_at else 0.0) for m in self.m]
        report = core.score(self.m, video, audio)
        self.assertEqual([], report.missing_audio)
        self.assertAlmostEqual(1500.0, report.largest_step_ms, delta=1.0)
        after = [v for s, v in report.offsets_ms.items() if self.m[s].t >= step_at]
        self.assertTrue(all(abs(v - 1500.0) < 1.0 for v in after))

    def test_slow_drift_to_two_seconds_is_followed(self):
        video = [m.t for m in self.m]
        audio = [m.t - 2.0 * m.t / 600.0 for m in self.m]
        report = core.score(self.m, video, audio)
        self.assertEqual(len(self.m), report.matched)
        self.assertGreater(report.drift_ms, 1700.0)

    def test_silence_never_passes(self):
        video = [m.t for m in self.m]
        report = core.score(self.m, video, [], muted_s=600.0)
        self.assertEqual(0, report.matched)
        self.assertEqual(len(self.m), len(report.missing_audio))
        self.assertTrue(math.isnan(report.median_ms))
        self.assertFalse(report.passes())

    def test_mostly_muted_capture_fails_even_with_perfect_offsets(self):
        keep = {m.seq for m in self.m[:5]}
        video = [m.t for m in self.m]
        audio = [m.t for m in self.m if m.seq in keep]
        self.assertFalse(core.score(self.m, video, audio).passes())

    def test_spurious_events_do_not_shift_pairing(self):
        video = [m.t for m in self.m]
        audio = sorted([m.t + 0.03 for m in self.m] + [m.t + 2.7 for m in self.m[::5]])
        report = core.score(self.m, video, audio)
        self.assertEqual(len(self.m), report.matched)
        self.assertAlmostEqual(-30.0, report.median_ms, delta=1.0)


class CaptureAlignmentTest(unittest.TestCase):
    def test_a_capture_starting_ten_minutes_in_is_located(self):
        m = core.schedule(1800.0, seed=48)
        start = 600.0
        video = [x.t - start for x in m if x.t >= start]
        shift = core.estimate_offset([x.t for x in m], video, max_offset_s=float("inf"))
        self.assertAlmostEqual(-start, shift, delta=0.01)

    def test_a_late_capture_with_a_spurious_first_event_is_located(self):
        m = core.schedule(1800.0, seed=48)
        start = 1234.5
        video = [x.t - start for x in m if x.t >= start]
        video.insert(0, 0.3)  # e.g. a bright frame while the recording starts
        shift = core.estimate_offset([x.t for x in m], video, max_offset_s=float("inf"))
        self.assertAlmostEqual(-start, shift, delta=0.01)


class ParserTest(unittest.TestCase):
    def test_silencedetect_onsets_and_muted_time(self):
        stderr = "\n".join([
            "[silencedetect @ 0x1] silence_start: 0",
            "[silencedetect @ 0x1] silence_end: 2.0005 | silence_duration: 2.0005",
            "[silencedetect @ 0x1] silence_start: 2.4",
            "[silencedetect @ 0x1] silence_end: 2.45 | silence_duration: 0.05",
            "[silencedetect @ 0x1] silence_start: 2.9",
            "[silencedetect @ 0x1] silence_end: 8.6 | silence_duration: 5.7",
        ])
        onsets, silent = core.parse_silencedetect(stderr)
        self.assertEqual([2.0005, 8.6], onsets)  # 2.45 is the same syllable
        self.assertAlmostEqual(7.7505, silent)

    def test_yavg_and_rising_edges(self):
        text = "\n".join([
            "frame:0    pts:0       pts_time:0",
            "lavfi.signalstats.YAVG=16.0",
            "frame:1    pts:1       pts_time:0.033333",
            "lavfi.signalstats.YAVG=120.5",
            "frame:2    pts:2       pts_time:0.066667",
            "lavfi.signalstats.YAVG=121.0",
            "frame:3    pts:3       pts_time:0.1",
            "lavfi.signalstats.YAVG=16.0",
        ])
        series = core.parse_yavg(text)
        self.assertEqual(4, len(series))
        self.assertEqual([0.033333], core.rising_edges(series, threshold=60.0))


if __name__ == "__main__":
    unittest.main()
