package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.domain.WatchProgress
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.FileType
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import com.github.libretube.util.PolicyChange
import java.io.IOException
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.writeBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Queue mode, repeat, Channel Opt-Out and watch positions across [DesktopPlaybackCoordinator]. */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPlaybackQueueAndHistoryTest {
    private val temp = Files.createTempDirectory("desktop-queue-history-test")
    private val dispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val engine = FakeDesktopPlaybackEngine()
    private val settings = InMemorySettingsStore()
    private val accessControl = AccessControl(InMemoryAccessControlStorage())
    private val approve = PinPromptAdapter { onVerified, _ -> onVerified() }
    private val downloads = ConcurrentHashMap<String, DownloadWithItems>()
    private val positions = ConcurrentHashMap<String, Long>()
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val coordinator by lazy(::createCoordinator)

    @Before
    fun setUp() {
        resetQueue()
    }

    @After
    fun tearDown() {
        coordinator.dispose()
        scope.cancel()
        resetQueue()
        temp.toFile().deleteRecursively()
    }

    private fun resetQueue() {
        PlayingQueue.clear()
        PlayingQueue.queueMode = PlayingQueueMode.ONLINE
        PlayingQueue.repeatMode = PlayingQueue.REPEAT_MODE_OFF
    }

    @Test
    fun `a video that is not downloaded plays after a download did`() {
        download("offline")
        coordinator.play(PlayRequest("offline", preferOffline = true))
        awaitPlays(1)
        assertEquals(PlayingQueueMode.OFFLINE, PlayingQueue.queueMode)

        coordinator.play(PlayRequest("online"))
        awaitPlays(2)

        assertEquals("online", engine.currentItem?.id)
        assertEquals(PlayingQueueMode.ONLINE, PlayingQueue.queueMode)
        assertTrue("$failures", failures.isEmpty())
    }

    @Test
    fun `videos wait for play when they shouldn't start by themselves, audio doesn't`() {
        AppSettings.PlayAutomatically.write(settings, false)
        download("clip")

        coordinator.play(PlayRequest("online"))
        awaitPlays(1)
        assertFalse(engine.isPlaying)

        coordinator.play(PlayRequest("clip", audioOnly = true, preferOffline = true))
        awaitPlays(2)
        assertTrue(engine.isPlaying)

        // Asking for the picture is pressing play.
        coordinator.play(PlayRequest("online"))
        awaitPlays(3)
        coordinator.replay(positionMs = 0L)
        waitUntil { engine.isPlaying }
        assertTrue(engine.isPlaying)
    }

    @Test
    fun `audio-only mode and a channel's audio default start audio, and video can come back`() {
        settings.putString(PreferenceKeys.AUDIO_ONLY_CHANNELS, "UC_abcdefghijklmnopqrstuv")
        coordinator.play(PlayRequest("one", ownerChannelId = "UC_abcdefghijklmnopqrstuv"))
        awaitPlays(1)
        assertTrue(engine.currentItem!!.isAudioOnly)

        coordinator.play(PlayRequest("two", ownerChannelId = "UC_other"))
        awaitPlays(2)
        assertFalse(engine.currentItem!!.isAudioOnly)

        AppSettings.AudioOnlyMode.write(settings, true)
        coordinator.play(PlayRequest("three", ownerChannelId = "UC_other"))
        awaitPlays(3)
        assertTrue(engine.currentItem!!.isAudioOnly)

        coordinator.replay(positionMs = 0L, audioOnly = false)
        awaitPlays(4)
        assertFalse(engine.currentItem!!.isAudioOnly)
    }

    @Test
    fun `an offline queue advances without the network`() {
        val queued = listOf("one", "two").map { download(it).download.toStreamItem() }
        PlayingQueue.setStreams(queued)
        coordinator.play(PlayRequest("one", keepQueue = true, preferOffline = true))
        awaitPlays(1)

        endItem()
        awaitPlays(2)

        assertEquals("two", engine.currentItem?.id)
        assertEquals(PlayingQueueMode.OFFLINE, PlayingQueue.queueMode)
    }

    @Test
    fun `a video that ended counts as fully watched`() {
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
        val item = engine.currentItem!!

        // The last frames can end a little before the stated length.
        engine.positionMs = item.durationMs / 2
        coordinator.onItemEnded(item)

        waitUntil { positions["one"] == item.durationMs }
        assertEquals(item.durationMs, positions["one"])
    }

    @Test
    fun `Repeat One replays the video from the start and keeps its picture`() {
        PlayingQueue.repeatMode = PlayingQueue.REPEAT_MODE_ONE
        PlayingQueue.setStreams(listOf(queueItem("one"), queueItem("two")))
        coordinator.play(PlayRequest("one", keepQueue = true))
        awaitPlays(1)

        endItem()
        awaitPlays(2)

        assertEquals("one" to 0L, engine.played.last())
        assertFalse(engine.currentItem!!.isAudioOnly)
    }

    @Test
    fun `Repeat All replays a queue of one video and the last item stops without it`() {
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
        endItem()
        Thread.sleep(SETTLE_MS)
        assertEquals(1, engine.played.size)

        PlayingQueue.repeatMode = PlayingQueue.REPEAT_MODE_ALL
        endItem()
        awaitPlays(2)
        assertEquals("one" to 0L, engine.played.last())
    }

    @Test
    fun `Channel Opt-Out follows the resolved channel on next and on a bare link`() {
        accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)
        accessControl.apply(
            PolicyChange.SetChannelMusicRemoval("UC_optout", enabled = false),
            approve,
        )
        PlayingQueue.setStreams(listOf(queueItem("one"), queueItem("optout")))
        coordinator.play(PlayRequest("one", keepQueue = true))
        awaitPlays(1)
        assertTrue(engine.musicRemoval)

        coordinator.playNext()
        awaitPlays(2)
        assertFalse(engine.musicRemoval)

        coordinator.play(PlayRequest("one"))
        awaitPlays(3)
        assertTrue(engine.musicRemoval)

        // A pasted link names no channel.
        coordinator.play(PlayRequest("optout"))
        awaitPlays(4)
        assertFalse(engine.musicRemoval)
    }

    @Test
    fun `a video continues at its saved position unless it was watched or a time is given`() {
        positions["half"] = 300_000L
        positions["done"] = 595_000L
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        coordinator.play(PlayRequest("done"))
        awaitPlays(2)
        coordinator.play(PlayRequest("half", timestampSeconds = 7L))
        awaitPlays(3)

        assertEquals(listOf("half" to 300_000L, "done" to 0L, "half" to 7_000L), engine.played)
    }

    @Test
    fun `reopening a video keeps its saved position in the history`() {
        positions["half"] = 300_000L
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        waitUntil { "half" in history }
        assertEquals(300_000L, positions["half"])
    }

    @Test
    fun `positions are neither used nor written when remembering them is off`() {
        settings.putString(PreferenceKeys.WATCH_POSITIONS, "never")
        positions["half"] = 300_000L
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        waitUntil { "half" in history }
        engine.positionMs = 60_000L
        coordinator.saveWatchPosition()

        assertEquals("half" to 0L, engine.played.single())
        assertEquals(300_000L, positions["half"])
    }

    @Test
    fun `closing the window saves the position even though its scope is gone`() {
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        awaitSettled("half")
        engine.positionMs = 120_000L

        scope.cancel()
        coordinator.dispose()

        assertEquals(120_000L, positions["half"])
    }

    @Test
    fun `a failed seek is reported instead of thrown`() {
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
        awaitSettled("one")
        engine.seekFailure = IOException("network down")

        // Seeks are dropped until the start has fully finished.
        waitUntil {
            coordinator.seekAsync(5_000L)
            failures.isNotEmpty()
        }

        assertEquals("network down", failures.first().message)
        failures.clear()
        // Playback commands still work.
        engine.seekFailure = null
        coordinator.play(PlayRequest("half"))
        awaitPlays(2)
    }

    private val history = CopyOnWriteArrayList<String>()

    private fun createCoordinator() =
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
                    findDownload = { downloads[it] },
                ),
            preferences = DesktopPlaybackSettings(settings),
            watchProgress = WatchProgress(scope, { settings }, dispatcher) { userData() },
            io = dispatcher,
            callbacks = DesktopCoordinatorCallbacks(onPlayFailed = { failures += it }),
        )

    private fun endItem() {
        val item = engine.currentItem!!
        awaitSettled(item.id)
        engine.isPlaying = false
        engine.positionMs = engine.durationMs
        coordinator.onItemEnded(item)
    }

    /** The coordinator only saves once it has seen the start finish. */
    private fun awaitSettled(videoId: String) = waitUntil { videoId in history }

    private fun awaitPlays(count: Int) {
        waitUntil { engine.played.size == count || failures.isNotEmpty() }
        assertEquals("$failures", count, engine.played.size)
        awaitSettled(engine.played.last().first)
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(5)
    }

    private fun queueItem(id: String) =
        StreamItem(url = id, title = "Clip $id", uploaderUrl = "/channel/UC_$id")

    private fun download(id: String): DownloadWithItems {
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

    private fun userData(): UserDataRepository =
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

    private fun onlineRepo(): MediaServiceRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getStreams" -> streams(args!![0] as String)
                "getStreamTransportContext" -> StreamTransportContext()
                else -> error(method.name)
            }
        } as MediaServiceRepository

    private fun streams(id: String) =
        Streams(
            title = "Clip $id",
            description = "",
            uploader = "Uploader",
            uploaderUrl = "/channel/UC_$id",
            thumbnailUrl = "",
            category = "Education",
            uploaderVerified = false,
            duration = DURATION_SECONDS,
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

    private companion object {
        const val DURATION_SECONDS = 600L
        const val SETTLE_MS = 100L
    }
}
