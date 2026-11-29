package com.github.libretube.domain

import com.github.libretube.util.normalizeChannelId

/** Platform-neutral Tubik playback policies (speed cap, Channel Opt-Out, audio-only default). */
object PlaybackPolicy {
    const val MAX_SPEED_WITH_MUSIC_REMOVAL = 1.5f

    /**
     * Clamps playback speed to [MAX_SPEED_WITH_MUSIC_REMOVAL] (1.5x) while Music Removal DSP is
     * active.
     */
    fun clampPlaybackSpeed(speed: Float, musicRemovalEnabled: Boolean): Float =
        if (musicRemovalEnabled) speed.coerceAtMost(MAX_SPEED_WITH_MUSIC_REMOVAL) else speed

    /**
     * Whether Music Removal is active for [channelIdOrUrl] given the global toggle and the set of
     * opted-out normalized channel IDs.
     */
    fun isMusicRemovalEnabledForChannel(
        globalEnabled: Boolean,
        channelIdOrUrl: String?,
        optedOutChannelIds: Set<String>,
    ): Boolean {
        val normalized = normalizeChannelId(channelIdOrUrl)
        return globalEnabled && (normalized == null || normalized !in optedOutChannelIds)
    }

    /**
     * Whether a video should start in the audio player: when audio was asked for, or when either
     * the global audio-only mode or the owner channel's audio-only default is on and video wasn't
     * forced. An unknown owner falls back to the global preference.
     */
    fun shouldStartAudioOnly(
        audioOnlyRequested: Boolean,
        forceVideo: Boolean,
        globalAudioOnly: Boolean,
        ownerAudioOnlyDefault: Boolean,
    ): Boolean = audioOnlyRequested || (!forceVideo && (globalAudioOnly || ownerAudioOnlyDefault))
}
