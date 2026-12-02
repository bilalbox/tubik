package com.github.libretube.desktop.player

/** Decoded audio of one item. [optOut] is the item's Channel Opt-Out, fixed when it was decoded. */
class PcmChunk(val pcm: FloatArray, val frames: Int, val optOut: Boolean)
