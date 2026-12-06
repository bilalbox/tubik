package com.github.libretube.desktop.player

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.ResolvedPlaybackStream
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode

internal data class ResolvedDesktopItem(
    val item: DesktopMediaItem,
    val streamItem: StreamItem,
    val streams: Streams? = null,
    val isOffline: Boolean = false,
)

/** Resolves [PlayRequest] into a playable [DesktopMediaItem] (offline downloads or online). */
internal class DesktopItemResolver(
    private val resolver: PlaybackStreamResolver,
    private val options: DesktopVideoOptions,
    private val maxHeight: () -> Int,
    private val findDownload: suspend (String) -> DownloadWithItems?,
) {
    suspend fun resolve(request: PlayRequest, channelOptOut: Boolean): ResolvedDesktopItem {
        val useOffline = request.preferOffline || PlayingQueue.queueMode == PlayingQueueMode.OFFLINE
        return if (useOffline) {
            resolveOffline(request, channelOptOut)
        } else {
            resolveOnline(request, channelOptOut)
        }
    }

    private suspend fun resolveOffline(
        request: PlayRequest,
        channelOptOut: Boolean,
    ): ResolvedDesktopItem {
        PlayingQueue.queueMode = PlayingQueueMode.OFFLINE
        val entry =
            findDownload(request.videoId)
                ?: error("${DesktopOfflineMedia.NOT_FOUND_MESSAGE} for ${request.videoId}")
        // PreferOffline never falls back to network when files are incomplete/missing.
        val item =
            DesktopOfflineMedia.mediaItem(
                entry,
                channelOptOut = channelOptOut,
                audioOnly = request.audioOnly,
            )
        options.clear()
        val streamItem = entry.download.toStreamItem()
        PlayingQueue.updateCurrent(streamItem)
        return ResolvedDesktopItem(item, streamItem = streamItem, streams = null, isOffline = true)
    }

    private suspend fun resolveOnline(
        request: PlayRequest,
        channelOptOut: Boolean,
    ): ResolvedDesktopItem {
        PlayingQueue.queueMode = PlayingQueueMode.ONLINE
        val resolved = resolver.resolve(request.videoId)
        resolver.onVideoStarted(request.videoId)
        PlayingQueue.updateCurrent(
            StreamItem(
                url = request.videoId,
                title = resolved.streams.title,
                uploaderUrl = request.ownerChannelId,
                duration = resolved.streams.duration,
            ),
        )
        val streamItem = resolved.streams.toStreamItem(request.videoId)
        val item =
            if (request.audioOnly) {
                resolveOnlineAudioOnly(request, resolved, channelOptOut)
            } else {
                resolveOnlineVideo(request, resolved, channelOptOut)
            }
        return ResolvedDesktopItem(
            item,
            streamItem = streamItem,
            streams = resolved.streams,
            isOffline = false,
        )
    }

    private fun resolveOnlineVideo(
        request: PlayRequest,
        resolved: ResolvedPlaybackStream,
        channelOptOut: Boolean,
    ): DesktopMediaItem {
        val adaptive =
            DesktopStreamSelector.choose(resolved, maxHeight())
                ?: error("no progressive streams for ${request.videoId}")
        options.bindResolved(
            DesktopResolvedChoices(
                videoId = request.videoId,
                videos = resolved.streams.videoStreams,
                audios = resolved.streams.audioStreams,
                captions = adaptive.captions,
                selectedVideo = adaptive.video,
                selectedAudio = adaptive.audio,
            ),
        )
        val videoUrl =
            adaptive.video.url?.takeIf { it.isNotBlank() }
                ?: error("video url missing for ${request.videoId}")
        val audioUrl =
            adaptive.audio.url?.takeIf { it.isNotBlank() }
                ?: error("audio url missing for ${request.videoId}")
        return DesktopMediaItem(
            id = request.videoId,
            title = resolved.streams.title,
            video = StreamEndpoint(videoUrl, resolved.transportContext.resolveUserAgent(videoUrl)),
            audio = StreamEndpoint(audioUrl, resolved.transportContext.resolveUserAgent(audioUrl)),
            channelOptOut = channelOptOut,
            durationMs = resolved.streams.duration * 1_000L,
            captions = adaptive.captions,
        )
    }

    private fun resolveOnlineAudioOnly(
        request: PlayRequest,
        resolved: ResolvedPlaybackStream,
        channelOptOut: Boolean,
    ): DesktopMediaItem {
        val audioStream =
            DesktopStreamSelector.chooseAudio(resolved)
                ?: error("no progressive audio for ${request.videoId}")
        options.bindResolved(
            DesktopResolvedChoices(
                videoId = request.videoId,
                videos = emptyList(),
                audios = resolved.streams.audioStreams,
                captions = resolved.streams.subtitles,
                selectedVideo = null,
                selectedAudio = audioStream,
            ),
        )
        val audioUrl =
            audioStream.url?.takeIf { it.isNotBlank() }
                ?: error("audio url missing for ${request.videoId}")
        return DesktopMediaItem(
            id = request.videoId,
            title = resolved.streams.title,
            audio = StreamEndpoint(audioUrl, resolved.transportContext.resolveUserAgent(audioUrl)),
            channelOptOut = channelOptOut,
            durationMs = resolved.streams.duration * 1_000L,
            captions = resolved.streams.subtitles,
        )
    }
}
