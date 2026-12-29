package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.WatchProgress
import com.github.libretube.enums.FileType
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.StreamRecovery
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.writeBytes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before

/** A [DesktopPlaybackCoordinator] whose engine plays nothing and whose data is in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
open class DesktopPlaybackFixture(
    internal val dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(),
) {
    internal val temp = Files.createTempDirectory("desktop-queue-history-test")
    internal val scope = CoroutineScope(SupervisorJob() + dispatcher)
    internal val engine = FakeDesktopPlaybackEngine()
    internal val settings = InMemorySettingsStore()
    internal val previousSettings = DomainRuntime.settingsProvider
    internal var isVisible = true
    internal var related = emptyList<StreamItem>()
    internal val accessControl = AccessControl(InMemoryAccessControlStorage())
    internal val approve = PinPromptAdapter { onVerified, _ -> onVerified() }
    internal val downloads = ConcurrentHashMap<String, DownloadWithItems>()
    internal val positions = ConcurrentHashMap<String, Long>()
    internal val failures = CopyOnWriteArrayList<Throwable>()
    internal val coordinator by lazy(::createCoordinator)

    @Before
    fun setUp() {
        DomainRuntime.settingsProvider = { settings }
        resetQueue()
    }

    @After
    fun tearDown() {
        coordinator.dispose()
        scope.cancel()
        resetQueue()
        DomainRuntime.settingsProvider = previousSettings
        temp.toFile().deleteRecursively()
    }

    internal fun resetQueue() {
        PlaybackQueue.instance.clear()
        PlaybackQueue.instance.isOffline = false
        PlaybackQueue.instance.repeatMode = PlaybackQueue.REPEAT_MODE_OFF
    }

    /** Can hold up the loading of a video. */
    @Volatile internal var beforeLoad: suspend (String) -> Unit = {}

    /** Thrown when a video is loaded. */
    @Volatile internal var offline: Exception? = null

    /** What the window was told about losses and openings. */
    internal val notices = CopyOnWriteArrayList<String>()

    internal val history = CopyOnWriteArrayList<String>()

    internal val recovery = StreamRecovery()

    /** Where the HLS playlist of a video is, if it has one. */
    @Volatile internal var hls: String? = null

    internal fun createCoordinator() =
        DesktopPlaybackCoordinator(
            scope = scope,
            engine = engine,
            session =
                PlaybackSession(
                    isMusicRemovalEnabledForChannel =
                        accessControl::isMusicRemovalEnabledForChannel,
                    musicRemovalRevision = accessControl.musicRemovalRevision,
                    readPreferredSpeed = { 1f },
                    writePreferredSpeed = {},
                ),
            itemResolver =
                DesktopItemResolver(
                    PlaybackStreamResolver(onlineRepo()),
                    findDownload = {
                        beforeLoad(it)
                        downloads[it]
                    },
                    recovery = recovery,
                    readPlaylist = { PLAYLIST },
                ),
            preferences = DesktopPlaybackSettings(settings),
            watchProgress = WatchProgress(scope, { settings }, dispatcher) { userData() },
            io = dispatcher,
            callbacks =
                DesktopCoordinatorCallbacks(
                    onPlayFailed = { failures += it },
                    onOpening = { notices += "opening" },
                    onStreamLost = { notices += "lost" },
                    isVideoVisible = { isVisible },
                ),
        )

    internal fun endItem() {
        val item = engine.currentItem!!
        awaitSettled(item.id)
        engine.isPlaying = false
        engine.positionMs = engine.durationMs
        coordinator.onItemEnded(item)
    }

    /** The coordinator only saves once it has seen the start finish. */
    internal fun awaitSettled(videoId: String) = waitUntil { videoId in history }

    internal fun awaitPlays(count: Int) {
        waitUntil { engine.played.size == count || failures.isNotEmpty() }
        assertEquals("$failures", count, engine.played.size)
        awaitSettled(engine.played.last().first)
    }

    internal fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(5)
    }

    internal fun queueItem(id: String) =
        StreamItem(url = id, title = "Clip $id", uploaderUrl = "/channel/UC_$id")

    internal fun download(id: String): DownloadWithItems {
        val file = temp.resolve("$id.mp4").also { it.writeBytes(ByteArray(8)) }
        return DownloadWithItems(
                Download(
                    videoId = id,
                    title = "Clip $id",
                    uploaderUrl = "/channel/UC_$id",
                    duration = DURATION_SECONDS,
                ),
                listOf(
                    DownloadItem(
                        id = 1,
                        type = FileType.VIDEO,
                        videoId = id,
                        fileName = "$id.mp4",
                        path = file.toString(),
                        downloadSize = 8,
                    ),
                ),
            )
            .also { downloads[id] = it }
    }

    internal fun userData(): UserDataRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(UserDataRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getWatchPosition" -> positions[args!![0]]
                "addToWatchHistory" -> {
                    val metadata = (args!![0] as WatchHistoryEntry).metadata
                    metadata.positionMillis?.let { positions[metadata.videoId] = it }
                    history += metadata.videoId
                }
                "updateWatchHistoryEntry" -> {
                    val metadata = args!![0] as WatchHistoryEntryMetadata
                    metadata.positionMillis?.let { positions[metadata.videoId] = it }
                    Unit
                }
                else -> error(method.name)
            }
        } as UserDataRepository

    internal fun onlineRepo(): MediaServiceRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getStreams" -> {
                    offline?.let { throw it }
                    streams(args!![0] as String)
                }
                "invalidateStreamsCache" -> Unit
                "getStreamTransportContext" -> StreamTransportContext()
                else -> error(method.name)
            }
        } as MediaServiceRepository

    internal fun streams(id: String) =
        Streams(
            title = "Clip $id",
            description = "",
            uploader = "Uploader",
            uploaderUrl = "/channel/UC_$id",
            thumbnailUrl = "",
            category = "Education",
            uploaderVerified = false,
            duration = DURATION_SECONDS,
            hls = hls,
            relatedStreams = related,
            videoStreams =
                listOf(
                    PipedStream(
                        url = "https://example.test/$id.mp4",
                        format = "MPEG_4",
                        quality = "480p",
                        mimeType = "video/mp4",
                        height = 480,
                        videoOnly = true,
                    ),
                ),
            audioStreams =
                listOf(
                    PipedStream(
                        url = "https://example.test/$id.m4a",
                        format = "M4A",
                        mimeType = "audio/mp4",
                        bitrate = 128_000,
                    ),
                ),
        )

    internal companion object {
        const val DURATION_SECONDS = 600L
        const val SETTLE_MS = 100L

        val PLAYLIST =
            """
            #EXTM3U
            #EXT-X-MEDIA:URI="sound",TYPE=AUDIO,GROUP-ID="a",NAME="Default"
            #EXT-X-STREAM-INF:BANDWIDTH=1,CODECS="avc1",RESOLUTION=854x480,AUDIO="a"
            480p
            #EXT-X-STREAM-INF:BANDWIDTH=2,CODECS="avc1",RESOLUTION=1280x720,AUDIO="a"
            720p
            """
                .trimIndent()
    }
}
