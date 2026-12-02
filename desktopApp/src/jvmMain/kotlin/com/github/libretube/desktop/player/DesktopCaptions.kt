package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.Subtitle
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Loads a selected [Subtitle] and exposes the active cue text for the caption overlay. */
class DesktopCaptions(
    private val scope: CoroutineScope,
    private val client: OkHttpClient = RangedHttpInputStream.defaultClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var cueText by mutableStateOf<String?>(null)
        private set

    private var cues: List<WebVttParser.Cue> = emptyList()
    private var loadJob: Job? = null

    fun select(subtitle: Subtitle?) {
        loadJob?.cancel()
        cues = emptyList()
        cueText = null
        val url = subtitle?.url?.takeIf { it.isNotBlank() } ?: return
        loadJob = scope.launch {
            val raw =
                withContext(io) {
                    runCatching { fetch(url) }
                        .getOrElse {
                            return@withContext null
                        }
                } ?: return@launch
            cues = WebVttParser.parse(raw)
        }
    }

    fun clear() {
        loadJob?.cancel()
        loadJob = null
        cues = emptyList()
        cueText = null
    }

    fun sync(positionMs: Long) {
        cueText = WebVttParser.cueAt(cues, positionMs)?.text
    }

    @Throws(IOException::class)
    private fun fetch(url: String): String {
        client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
            if (!response.isSuccessful) error("caption HTTP ${response.code}")
            return response.body.string()
        }
    }
}
