package com.github.libretube.desktop

import com.github.libretube.desktop.player.DesktopDspNatives

/** One-shot lazy initialization of JavaCPP cache and Music Removal DSP native paths. */
internal object DesktopNatives {
    private val ready: Unit by lazy {
        installJavacppCacheFromResources()
        DesktopDspNatives.installBeforeBridge()
    }

    fun ensureReady() {
        ready
    }
}
