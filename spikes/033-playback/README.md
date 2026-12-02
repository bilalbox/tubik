# Playback spike 033 (throwaway)

Standalone build: JavaCV/FFmpeg decoding, OkHttp ranged I/O, the fail-closed audio pipeline, and frames drawn in Compose. Findings: `docs/design/desktop-playback.md`.

## Linux (from the repo root)

```bash
./gradlew :app:buildHostTubikDspJni            # the Music Removal native library
./gradlew -p spikes/033-playback test           # fail-closed pipeline tests
./gradlew -p spikes/033-playback player -PplayerArgs="kJQP7kiw5Fk 1080"      # a YouTube id
./gradlew -p spikes/033-playback player -PplayerArgs="kJQP7kiw5Fk 1080 mr"   # start with Music Removal on
```

## Windows (JDK 21 only)

Build the jar on Linux: `./gradlew -p spikes/033-playback fatJar -Pplatform=windows-x86_64`. It lands in `spikes/033-playback/build/libs/`, which Windows can reach as `\\wsl$\<distro>\home\...`. Then, on Windows:

```bat
java -jar tubik-playback-spike-windows-x86_64.jar kJQP7kiw5Fk 1080
java -jar tubik-playback-spike-windows-x86_64.jar sync-test.mp4
```

What to look for:

1. **Music Removal off:** smooth video at the source frame rate, sound in sync, reasonable CPU (Task Manager). With `sync-test.mp4`, the flash and the beep should coincide.
2. **Music Removal on:** there is no Windows DSP library yet, so audio must go **silent** and "Overload Mute" must show. That is the fail-closed check on a real OS.
3. Controls (the switch, the text) draw over the video.

Every 5 s the console prints frames shown and dropped, per-frame upload time and mute state.
