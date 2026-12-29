package com.github.libretube.desktop.player

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.player.HttpFailure
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.ResolvedPlaybackStream
import com.github.libretube.player.StreamRecovery
import com.github.libretube.player.isSameFileAs
import kotlinx.coroutines.runBlocking

/**
 * Replaces expired links of the playing item with links to the very same files. Its audio and video
 * expire together, so they share what one renewal brings.
 */
internal class LinkRenewal(
    private val resolver: PlaybackStreamResolver,
    private val recovery: StreamRecovery,
) {
    private var renewed: ResolvedPlaybackStream? = null

    /** Another item is about to be opened, with links of its own. */
    @Synchronized
    fun reset() {
        renewed = null
    }

    fun of(item: DesktopMediaItem, isVideo: Boolean): StreamUrlRecovery? {
        val endpoint = if (isVideo) item.video else item.audio
        val file = endpoint?.file ?: return null
        return object : StreamUrlRecovery {
            private var url = endpoint.url

            override fun recover(failure: HttpFailure, position: Long): StreamEndpoint? =
                renew(item.id, file, url)?.also { url = it.url }

            override fun onReadAgain() = recovery.onRecovered()
        }
    }

    @Synchronized
    private fun renew(videoId: String, file: PipedStream, expiredUrl: String): StreamEndpoint? {
        val shared = renewed?.takeIf { it.videoId == videoId }?.linkTo(file)
        return when {
            shared != null && shared.url != expiredUrl -> shared
            recovery.beginRenewal() -> {
                renewed = runCatching { runBlocking { resolver.resolveFresh(videoId) } }.getOrNull()
                renewed?.linkTo(file)
            }
            else -> null
        }
    }

    private fun ResolvedPlaybackStream.linkTo(file: PipedStream): StreamEndpoint? =
        (streams.videoStreams + streams.audioStreams)
            .firstOrNull { it.isSameFileAs(file) && !it.url.isNullOrBlank() }
            ?.let(::endpointOf)
}

/** @throws IllegalArgumentException if [stream] has no link */
internal fun ResolvedPlaybackStream.endpointOf(stream: PipedStream): StreamEndpoint {
    val url = requireNotNull(stream.url?.takeIf { it.isNotBlank() }) { "no link for $videoId" }
    return StreamEndpoint(url, transportContext.resolveUserAgent(url), stream)
}
