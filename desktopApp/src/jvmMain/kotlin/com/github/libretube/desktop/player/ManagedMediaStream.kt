package com.github.libretube.desktop.player

import java.io.Closeable
import java.io.IOException

/** Stream backing an FFmpeg grabber that can report a fatal transport [failure]. */
internal interface ManagedMediaStream : Closeable {
    val failure: IOException?
}
