package com.github.libretube.desktop

/** Exit codes and expectations of the packaged `--smoke` run. */
internal object SmokeCodes {
    const val ExitDb = 2
    const val ExitDsp = 3
    const val ExitClipMissing = 4
    const val ExitClipDecode = 5
    const val ExitSearch = 6
    const val ExitImage = 7
    const val DspLatencySamples = 1024
    const val FrameCount = 3
}
