# A/V sync benchmark (plan 048)

Local tools for measuring lip sync: a fixture generator, an independent fixture check, a scorer
for captures, and an offline run through the real Music Removal models. Python 3 stdlib and
ffmpeg only (ffmpeg with libflite gives a spoken syllable; without it a built-in formant syllable
is used). Generated media goes to `build/av-sync/` and stays out of Git.

Sign convention: **offset = video display time − audible speech time. Positive means the audio
leads the video** (the reported symptom: lips behind voices).

## Generate a fixture

```sh
python3 tools/av-sync/avsync_fixture.py --mode smoke               # 60 s, 7 markers
python3 tools/av-sync/avsync_fixture.py --mode long                # 30 min, 221 markers
python3 tools/av-sync/avsync_fixture.py --duration 3600            # 60 min
```

Every 5–8 s (irregular, seeded) a syllable ("ta" by default, `--word`) starts exactly on a video
frame where a white box flashes with the marker's sequence number. Each 60 s cycle has speech
alone (0–20 s), speech over low-passed music (20–40 s, 1 s fades) and a mostly silent pause
stretch with one marker. The `.json` manifest beside the `.mp4` holds the schedule.

## Check the fixture independently

```sh
python3 tools/av-sync/avsync_verify.py build/av-sync/avsync_60s_seed48.mp4 build/av-sync/avsync_60s_seed48.json
```

Decodes raw PCM and gray pixels (not the scorer's ffmpeg filters) and requires every flash on its
frame and every syllable onset within 2 ms of the manifest. Run it after changing the generator
or ffmpeg version.

## Score a capture

Play the fixture on the device (load it as a local file first, then the same content streamed),
and record the screen with its audio, or film the device with a camera that records sound. Then:

```sh
python3 tools/av-sync/avsync_score.py capture.mp4 build/av-sync/avsync_1800s_seed48.json --json report.json
python3 tools/av-sync/avsync_score.py capture.mp4 manifest.json --crop 200:160:220:100   # box region in a camera shot
```

The capture may start anywhere in the fixture (it is located from its flashes). A capture that
spans a seek must be cut at the seek and each part scored separately: one alignment covers one
continuous stretch, and markers after a jump would otherwise be reported as missing.
Markers are matched by sequence number, offsets up
to ±4 s (the 1–3 s symptom included) are measured, and slow drift or a sudden step is followed.
The report lists signed median, |p95|, worst offset, first-to-last-minute drift, the largest
step between minutes, missing audio/video markers and silent seconds. It passes only with
|p95| ≤ 50 ms, |drift| ≤ 20 ms and at most 2 % missing markers, so a muted capture never passes.
Exit status 0 = pass.

**Capture uncertainty.** Video is located to the capture's frame period (±16.7 ms at 60 fps, ±33 ms
at 30 fps); audio onsets to well under 1 ms in the fixture itself. A screen recorder's own A/V
skew, Bluetooth latency or a camera's audio path add a constant you must calibrate: score the
fixture played by a known-good player (or Music Removal off) on the same route and report the
difference. Report raw values and the removal-off baseline separately.

## Through the real Music Removal models (offline)

```sh
python3 tools/av-sync/avsync_mr_offline.py build/av-sync/avsync_1800s_seed48.mp4 build/av-sync/avsync_1800s_seed48.json
```

Runs the fixture's audio through FastEnhancer + Silero VAD on the JVM
(`:core-player:jvmTest --tests '*MusicRemovalFixtureProbe*'`, skipped when its input file is
absent), muxes the 16 kHz output with the fixture's video and scores both. This shows whether
every marker survives the voice gate and the uncompensated DSP delay; see
`plans/048-evidence/step6-fixture-offline.txt`.

## Tests

`test_avsync_core.py` (stdlib, no ffmpeg) runs in the quality gate via
`tools/quality/run-release-python-tests.sh`:

```sh
cd tools/av-sync && python3 -m unittest -v
```
