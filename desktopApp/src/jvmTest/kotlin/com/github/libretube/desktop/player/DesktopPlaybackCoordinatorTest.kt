package com.github.libretube.desktop.player

import androidx.compose.ui.graphics.ImageBitmap
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.writeBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPlaybackCoordinatorTest {
    private val temp = Files.createTempDirectory("desktop-coordinator-test")

    @After
    fun tearDown() {
        temp.toFile().deleteRecursively()
    }

    @Test
    fun `rapid double play cancels first in-flight resolve`() =
        runTest(UnconfinedTestDispatcher()) {
            val firstCancelled = AtomicBoolean(false)
            val firstGate = CompletableDeferred<DownloadWithItems?>()
            val fake = FakeDesktopPlaybackEngine()
            val coordinator =
                coordinator(
                    scope = backgroundScope,
                    engine = fake,
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = { id ->
                        if (id == "first") {
                            try {
                                firstGate.await()
                            } catch (e: CancellationException) {
                                firstCancelled.set(true)
                                throw e
                            }
                        } else {
                            offlineDownload(id)
                        }
                    },
                )
            try {
                coordinator.play(PlayRequest("first", preferOffline = true))
                coordinator.play(PlayRequest("second", preferOffline = true))
                assertTrue("first play job must be cancelled", firstCancelled.get())
                waitUntil { fake.currentItem?.id == "second" }
                assertEquals("second", fake.currentItem?.id)
            } finally {
                firstGate.cancel()
                coordinator.dispose()
            }
        }

    @Test
    fun `seek while next video loads is dropped`() =
        runTest(UnconfinedTestDispatcher()) {
            val secondGate = CompletableDeferred<DownloadWithItems?>()
            val fake = FakeDesktopPlaybackEngine()
            val coordinator =
                coordinator(
                    scope = backgroundScope,
                    engine = fake,
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = { id ->
                        if (id == "second") secondGate.await() else offlineDownload(id)
                    },
                )
            try {
                coordinator.play(PlayRequest("first", preferOffline = true))
                waitUntil { fake.currentItem?.id == "first" }
                coordinator.play(PlayRequest("second", preferOffline = true))

                coordinator.seekAsync(2_500L)
                assertTrue("seek leaked while loading", fake.seeks.isEmpty())
            } finally {
                secondGate.cancel()
                coordinator.dispose()
            }
        }

    @Test
    fun `resumeOrReplay invalidates resolver and replays after stream loss`() =
        runTest(UnconfinedTestDispatcher()) {
            val invalidated = mutableListOf<String>()
            val repo =
                Proxy.newProxyInstance(
                    javaClass.classLoader,
                    arrayOf(MediaServiceRepository::class.java),
                ) { _, method, args ->
                    if (method.name == "invalidateStreamsCache") {
                        invalidated += args?.get(0) as String
                        Unit
                    } else {
                        error(method.name)
                    }
                } as MediaServiceRepository
            val fake = FakeDesktopPlaybackEngine()
            val resolver = PlaybackStreamResolver(repo)
            val itemResolver =
                DesktopItemResolver(resolver = resolver, findDownload = { offlineDownload(it) })
            val coordinator =
                coordinator(
                    scope = backgroundScope,
                    engine = fake,
                    itemResolver = itemResolver,
                    io = UnconfinedTestDispatcher(testScheduler),
                )
            try {
                coordinator.play(PlayRequest("vid-1", preferOffline = true))
                waitUntil { fake.currentItem?.id == "vid-1" }
                fake.positionMs = 4_000L
                fake.streamFailed = true

                coordinator.resumeOrReplay()
                waitUntil { fake.played.size == 2 }
                assertEquals(listOf("vid-1"), invalidated)
                assertEquals(listOf("vid-1" to 0L, "vid-1" to 4_000L), fake.played)
            } finally {
                coordinator.dispose()
            }
        }

    @Test
    fun `session sync caps Preferred Speed at 1_5x while Music Removal is on`() =
        runTest(UnconfinedTestDispatcher()) {
            val approve = PinPromptAdapter { onVerified, _ -> onVerified() }
            val accessControl = AccessControl(InMemoryAccessControlStorage())
            var storedSpeed = 1f
            val session =
                PlaybackSession(
                    isMusicRemovalEnabledForChannel =
                        accessControl::isMusicRemovalEnabledForChannel,
                    musicRemovalRevision = accessControl.musicRemovalRevision,
                    readPreferredSpeed = { storedSpeed },
                    writePreferredSpeed = { storedSpeed = it },
                )
            val fake = FakeDesktopPlaybackEngine()
            val coordinator =
                coordinator(
                    scope = backgroundScope,
                    engine = fake,
                    session = session,
                    io = UnconfinedTestDispatcher(testScheduler),
                )
            try {
                accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)
                coordinator.choosePreferredSpeed(3f)
                assertEquals(1.5f, fake.effectiveSpeed, 1e-4f)
                assertEquals(1.5f, coordinator.speed.effective, 1e-4f)
                assertTrue(fake.musicRemoval)
                assertEquals(3f, storedSpeed)
            } finally {
                coordinator.dispose()
            }
        }

    @Test
    fun `stopAndSave stops engine and cancels in-flight play`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<DownloadWithItems?>()
            val cancelled = AtomicBoolean(false)
            val fake = FakeDesktopPlaybackEngine()
            val coordinator =
                coordinator(
                    scope = backgroundScope,
                    engine = fake,
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = {
                        try {
                            gate.await()
                        } catch (e: CancellationException) {
                            cancelled.set(true)
                            throw e
                        }
                    },
                )
            try {
                coordinator.play(PlayRequest("vid-x", preferOffline = true))
                coordinator.stopAndSave()
                assertTrue(cancelled.get())
                waitUntil { fake.stopped }
                assertNull(fake.currentItem)
            } finally {
                gate.cancel()
                coordinator.dispose()
            }
        }

    private fun coordinator(
        scope: CoroutineScope,
        engine: FakeDesktopPlaybackEngine,
        session: PlaybackSession = defaultSession(),
        io: kotlinx.coroutines.CoroutineDispatcher,
        findDownload: suspend (String) -> DownloadWithItems? = { offlineDownload(it) },
        itemResolver: DesktopItemResolver =
            DesktopItemResolver(PlaybackStreamResolver(unusedRepo()), findDownload),
    ): DesktopPlaybackCoordinator =
        DesktopPlaybackCoordinator(
            scope = scope,
            engine = engine,
            session = session,
            itemResolver = itemResolver,
            watchHistory =
                DesktopWatchHistory(scope, InMemorySettingsStore(), io) { error("unused") },
            io = io,
        )

    private fun defaultSession(): PlaybackSession {
        val ac = AccessControl(InMemoryAccessControlStorage())
        return PlaybackSession(
            isMusicRemovalEnabledForChannel = ac::isMusicRemovalEnabledForChannel,
            musicRemovalRevision = ac.musicRemovalRevision,
            readPreferredSpeed = { 1f },
            writePreferredSpeed = {},
        )
    }

    private fun offlineDownload(id: String): DownloadWithItems {
        val file = temp.resolve("$id.mp4").also { it.writeBytes(ByteArray(8)) }
        return DownloadWithItems(
            download = Download(videoId = id, title = "Clip $id", duration = 10L),
            downloadItems =
                listOf(
                    DownloadItem(
                        id = 1,
                        videoId = id,
                        type = FileType.AUDIO,
                        fileName = file.fileName.toString(),
                        path = file.toString(),
                        downloadSize = 8,
                    ),
                ),
        )
    }

    private fun unusedRepo(): MediaServiceRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, _ ->
            error(method.name)
        } as MediaServiceRepository

    private fun waitUntil(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
    }
}

private class FakeDesktopPlaybackEngine : DesktopPlaybackEngine {
    override var currentItem: DesktopMediaItem? = null
    override var positionMs: Long = 0L
    override var durationMs: Long = 0L
    override var isPlaying: Boolean = false
    override var streamFailed: Boolean = false
    override var overloadMuted: Boolean = false
    override var musicRemovalUnavailable: Boolean = false
    override var volume: Float = 1f
        private set

    override var userMuted: Boolean = false
    override val frame: ImageBitmap? = null

    var musicRemoval: Boolean = false
    var effectiveSpeed: Float = 1f
    var stopped: Boolean = false
    val played = mutableListOf<Pair<String, Long>>()
    val seeks = mutableListOf<Long>()

    override fun play(item: DesktopMediaItem, startMs: Long) {
        currentItem = item
        positionMs = startMs
        durationMs = item.durationMs
        isPlaying = true
        streamFailed = false
        stopped = false
        played += item.id to startMs
    }

    override fun seekTo(positionMs: Long) {
        this.positionMs = positionMs
        seeks += positionMs
    }

    override fun pause() {
        isPlaying = false
    }

    override fun resume() {
        isPlaying = true
    }

    override fun stop() {
        stopped = true
        isPlaying = false
        currentItem = null
    }

    override fun enableMusicRemoval(on: Boolean) {
        musicRemoval = on
    }

    override fun chooseSpeed(speed: Float) {
        effectiveSpeed = speed
    }

    override fun setVolume(level: Float) {
        volume = level.coerceIn(0f, 1f)
        userMuted = false
    }

    override fun toggleUserMute() {
        userMuted = !userMuted
    }

    override fun close() = stop()
}
