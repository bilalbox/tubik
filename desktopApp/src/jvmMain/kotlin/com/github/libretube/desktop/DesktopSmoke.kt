package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.desktop.player.DesktopDspNatives
import com.github.libretube.desktop.player.createDesktopMusicRemovalEngine
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import org.bytedeco.javacv.FFmpegFrameGrabber

private object SmokeCodes {
    const val ExitDb = 2
    const val ExitDsp = 3
    const val ExitClipMissing = 4
    const val ExitClipDecode = 5
    const val ExitSearch = 6
    const val DspLatencySamples = 1024
    const val FrameCount = 3
}

/**
 * Headless packaged-app checks for plan 036 (CI smoke). No Compose window.
 *
 * Args (any order): `--smoke`, optional `--expect-dsp-missing`, optional `--clip <path>`, optional
 * `--search <query>` (live YouTube search; prints the stack trace on failure).
 */
internal fun runDesktopSmoke(args: Array<String>): Int {
    installJavacppCacheFromResources()
    DesktopDspNatives.installBeforeBridge()
    val dataRoot = Files.createTempDirectory("tubik-desktop-smoke-data")
    return try {
        smokeBody(args, dataRoot)
    } finally {
        dataRoot.toFile().deleteRecursively()
    }
}

private fun smokeBody(args: Array<String>, dataRoot: Path): Int {
    val bootstrap = DesktopBootstrap(DesktopPaths(dataRoot))
    bootstrap.install()
    // Room creates tubik.db on first connection, not on DatabaseBuilder.build().
    runBlocking { bootstrap.subscriptions() }
    val db = dataRoot.resolve("tubik.db").toFile()
    val status =
        when {
            !db.isFile -> {
                System.err.println("smoke: expected tubik.db under $dataRoot")
                SmokeCodes.ExitDb
            }
            else -> {
                println("smoke: db ok ${db.absolutePath}")
                println("smoke: version ${DesktopVersion.NAME}")
                listOf(
                        { checkDsp(args.contains("--expect-dsp-missing")) },
                        { checkClip(args) },
                        { checkSearch(args) },
                    )
                    .firstNotNullOfOrNull { check -> check().takeIf { it != 0 } } ?: 0
            }
        }
    if (status == 0) {
        bootstrap.disposeBackground()
        bootstrap.disposeDownloads()
        println("smoke: ok")
    }
    return status
}

private fun checkDsp(expectMissing: Boolean): Int {
    val dspOk = runCatching {
        createDesktopMusicRemovalEngine().use { engine ->
            engine.configure(16_000, 1, 16_000, 1, initialEnabled = true)
            check(engine.latencySamples == SmokeCodes.DspLatencySamples) {
                "unexpected DSP latencySamples=${engine.latencySamples}"
            }
        }
    }
        .isSuccess
    return when {
        expectMissing && dspOk -> {
            System.err.println("smoke: expected fail-closed Music Removal but DSP loaded")
            SmokeCodes.ExitDsp
        }
        expectMissing -> {
            println("smoke: dsp fail-closed ok")
            0
        }
        !dspOk -> {
            println("smoke: dsp absent (fail-closed Music Removal)")
            0
        }
        else -> {
            println("smoke: dsp ok (64 ms latency)")
            0
        }
    }
}

private fun checkClip(args: Array<String>): Int {
    val clipIdx = args.indexOf("--clip")
    if (clipIdx < 0 || clipIdx + 1 >= args.size) return 0
    val clip = File(args[clipIdx + 1])
    return when {
        !clip.isFile -> {
            System.err.println("smoke: clip not found ${clip.path}")
            SmokeCodes.ExitClipMissing
        }
        decodeSmokeFrames(clip) == 0 -> {
            System.err.println("smoke: decoded 0 video frames from ${clip.path}")
            SmokeCodes.ExitClipDecode
        }
        else -> {
            println("smoke: decoded video frames from ${clip.name}")
            0
        }
    }
}

private fun checkSearch(args: Array<String>): Int {
    val idx = args.indexOf("--search")
    if (idx < 0 || idx + 1 >= args.size) return 0
    val query = args[idx + 1]
    val result = runCatching {
        runBlocking { MediaServiceRepository.instance.getSearchResults(query, "videos") }
    }
    val page = result.getOrNull()
    return if (page != null) {
        println("smoke: search \"$query\" returned ${page.items.size} items")
        0
    } else {
        System.err.println("smoke: search \"$query\" failed")
        result.exceptionOrNull()?.printStackTrace()
        SmokeCodes.ExitSearch
    }
}

private fun decodeSmokeFrames(clip: File): Int {
    val grabber = FFmpegFrameGrabber(clip)
    return try {
        grabber.start()
        var frames = 0
        while (frames < SmokeCodes.FrameCount) {
            grabber.grabImage() ?: break
            frames++
        }
        grabber.stop()
        frames
    } finally {
        grabber.release()
    }
}

/**
 * Point JavaCPP at pre-extracted FFmpeg natives without requiring a writable install tree.
 *
 * MSI installs under Program Files are read-only for normal users; JavaCPP still needs a `.lock` in
 * `org.bytedeco.javacpp.cachedir`. Prefer the packaged cache when writable (portable / local
 * unpack), otherwise seed `%APPDATA%/Tubik/javacpp-cache` (or the OS equivalent) from the image and
 * use that.
 */
internal fun installJavacppCacheFromResources(
    packagedCache: File? = packagedJavacppCacheDir(),
    userCache: File = DesktopPaths.forCurrentUser().dataDir.resolve("javacpp-cache").toFile(),
) {
    if (!System.getProperty("org.bytedeco.javacpp.cachedir").isNullOrBlank()) return
    val packaged = packagedCache?.takeIf { it.isDirectory } ?: return
    val cache =
        if (isDirectoryWritable(packaged)) {
            packaged
        } else {
            seedJavacppCache(from = packaged, to = userCache)
            userCache
        }
    System.setProperty("org.bytedeco.javacpp.cachedir", cache.absolutePath)
}

internal fun packagedJavacppCacheDir(): File? {
    val resources =
        System.getProperty("compose.application.resources.dir")?.takeIf { it.isNotBlank() }
            ?: return null
    return File(resources, "javacpp-cache").takeIf { it.isDirectory }
}

internal fun isDirectoryWritable(dir: File): Boolean {
    if (!dir.isDirectory) return false
    return try {
        val probe = File(dir, ".tubik-write-probe")
        probe.outputStream().use { it.write(0) }
        probe.delete()
        true
    } catch (_: Exception) {
        false
    }
}

internal fun seedJavacppCache(from: File, to: File) {
    check(to.exists() || to.mkdirs()) { "Cannot create JavaCPP cache at ${to.absolutePath}" }
    from.walkTopDown().forEach { src ->
        val rel = src.relativeTo(from)
        val dest = to.resolve(rel.path)
        when {
            src.isDirectory -> dest.mkdirs()
            !dest.exists() || dest.length() != src.length() -> {
                dest.parentFile?.mkdirs()
                src.copyTo(dest, overwrite = true)
            }
        }
    }
}

internal fun maybeRunSmokeAndExit(args: Array<String>) {
    if (!args.contains("--smoke")) return
    exitProcess(runDesktopSmoke(args))
}
