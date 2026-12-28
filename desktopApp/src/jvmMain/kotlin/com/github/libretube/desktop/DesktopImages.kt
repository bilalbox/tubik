package com.github.libretube.desktop

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Path.Companion.toOkioPath

private const val ImageDiskCacheBytes = 150L * 1024 * 1024
private const val HttpOk = 200

/** Loads thumbnails and avatars through [callFactory], cached on disk under [cacheDir]. */
internal fun desktopImageLoader(cacheDir: Path, callFactory: () -> Call.Factory): ImageLoader =
    ImageLoader.Builder(PlatformContext.INSTANCE)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = callFactory)) }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images").toOkioPath())
                .maxSizeBytes(ImageDiskCacheBytes)
                .build()
        }
        .build()

/**
 * Loads the app icon through [desktopImageLoader] as if it were a thumbnail, without the network.
 * Returns the failure, or null when it was fetched and decoded.
 *
 * The UI shows an empty box for any image error, so a class that ProGuard removed from Coil is only
 * noticed here.
 */
internal fun desktopImageLoadFailure(cacheDir: Path): Throwable? {
    val png =
        checkNotNull(ImageLoader::class.java.classLoader.getResource("tubik-icon.png")).readBytes()
    val offline =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(HttpOk)
                    .message("OK")
                    .body(png.toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()
    val request =
        ImageRequest.Builder(PlatformContext.INSTANCE)
            .data("https://smoke.invalid/thumbnail.png")
            .build()
    val result = runBlocking { desktopImageLoader(cacheDir) { offline }.execute(request) }
    return (result as? ErrorResult)?.throwable
}

/** The `--smoke` check of [desktopImageLoadFailure]; returns the exit code. */
internal fun checkImage(cacheDir: Path): Int {
    val failure = desktopImageLoadFailure(cacheDir)
    return if (failure == null) {
        println("smoke: image ok")
        0
    } else {
        System.err.println("smoke: loading an image failed")
        failure.printStackTrace()
        SmokeCodes.ExitImage
    }
}
