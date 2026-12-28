package com.github.libretube.updater

import com.github.libretube.data.settings.InMemorySettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTimeoutTest {
    @Test
    fun `only the manifest request has a total time limit, so slow APK downloads can finish`() {
        val payload = "slow apk".toByteArray()
        val manifest = sampleManifest(sizeBytes = payload.size.toLong())
        val limits = mutableMapOf<String, Long>()
        val client =
            AppUpdater.buildHttpClient()
                .newBuilder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    limits[request.url.encodedPath.substringAfterLast('.')] =
                        chain.call().timeout().timeoutNanos()
                    if (request.url.encodedPath.endsWith(".apk")) bytesResponse(request, payload)
                    else jsonResponse(request, UpdateManifest.encode(manifest))
                }
                .build()
        val updater =
            AppUpdater(
                platform = FakeUpdatePlatform(tempUpdatesDir()),
                settings = InMemorySettingsStore(),
                httpClient = client,
                currentVersionCode = 86,
                currentSdkInt = 33,
            )

        updater.checkForUpdate().getOrThrow()
        updater.downloadAndInstall(manifest)

        assertTrue(limits.getValue("json") > 0L)
        assertEquals(0L, limits.getValue("apk"))
    }
}
