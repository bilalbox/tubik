package com.github.libretube.ui.dialogs

import android.content.Context
import android.text.format.Formatter
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.R
import com.github.libretube.api.ChannelNotAllowedException
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.Subtitle
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.getWhileDigit
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.helpers.PlayerTrackUtils
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.DownloadData
import com.github.libretube.shared.ui.dialogs.ChoiceField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What of [videoId] can be downloaded, which the user chooses from. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class VideoDownloadChoices(private val context: Context, private val videoId: String) {
    var title by mutableStateOf("")
        private set

    /** Null while they are loaded. */
    var fields by mutableStateOf<List<ChoiceField>?>(null)
        private set

    var isDownloaded by mutableStateOf(false)
        private set

    private var videos = emptyList<PipedStream>()
    private var audios = emptyList<PipedStream>()
    private var subtitles = emptyList<Subtitle>()

    /** @param onFailed the dialog can't be shown */
    fun load(scope: CoroutineScope, onFailed: () -> Unit) {
        scope.launch {
            isDownloaded = withContext(Dispatchers.IO) { findDownload(videoId) }
        }
        scope.launch {
            val streams = runCatching {
                withContext(Dispatchers.IO) {
                    MediaServiceRepository.instance.getStreams(videoId)
                }
            }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    // the Allowlist refused the channel of the video
                    if (error is ChannelNotAllowedException) {
                        toast(context.getString(R.string.channel_not_allowed))
                    } else {
                        Log.e(TAG(), error.stackTraceToString())
                        toast(error.localizedMessage.orEmpty())
                    }
                    onFailed()
                    return@launch
                }
            show(streams)
        }
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    private fun show(streams: Streams) {
        title = streams.title
        videos =
            streams.videoStreams
                .filter { !it.url.isNullOrEmpty() && !it.format.orEmpty().contains("HLS") }
                .sortedByDescending { it.quality.getWhileDigit() }
        audios =
            streams.audioStreams
                .filter { !it.url.isNullOrEmpty() }
                // main audio tracks before secondary or subbed ones
                .sortedBy { PlayerTrackUtils.getFullAudioRoleFlags(0, it.audioTrackType.orEmpty()) }
                .sortedByDescending { it.quality.getWhileDigit() }
        subtitles =
            streams.subtitles
                .filter { !it.url.isNullOrEmpty() && !it.name.isNullOrEmpty() }
                .sortedBy { it.name }
        fields =
            listOfNotNull(
                ChoiceField(
                    context.getString(R.string.video),
                    listOf(context.getString(R.string.no_video)) + videos.map(::videoLabel),
                    defaultVideoIndex() + 1,
                ),
                ChoiceField(
                    context.getString(R.string.audio),
                    listOf(context.getString(R.string.no_audio)) + audios.map(::audioLabel),
                    defaultAudioIndex() + 1,
                ),
                ChoiceField(
                        context.getString(R.string.captions),
                        listOf(context.getString(R.string.no_subtitle)) +
                            subtitles.map { it.name.orEmpty() },
                        subtitles.indexOfFirst { it.code == savedSubtitle } + 1,
                    )
                    .takeIf { subtitles.isNotEmpty() },
            )
    }

    private fun videoLabel(stream: PipedStream): String {
        val size = Formatter.formatShortFileSize(context, stream.contentLength)
        return "${stream.quality} ${stream.codec} ($size)"
    }

    private fun audioLabel(stream: PipedStream): String {
        val size =
            stream.contentLength
                .takeIf { it > 0 }
                ?.let { Formatter.formatShortFileSize(context, it) }
        val info = listOfNotNull(stream.audioTrackLocale, size).joinToString(", ")
        return "${stream.quality} ${stream.format} ($info)"
    }

    private val savedSubtitle
        get() = PreferenceHelper.getString(SUBTITLE_LANGUAGE, "")

    /**
     * The best video that isn't better than the default, else the worst one, or -1 for none. The
     * videos are sorted by quality, descending.
     */
    private fun defaultVideoIndex(): Int {
        val default =
            PreferenceHelper.getString(PreferenceKeys.DEFAULT_VIDEO_DOWNLOAD_QUALITY, "1080")
        val maxQuality =
            default.toIntOrNull() ?: if (default == "none") return -1 else Int.MAX_VALUE
        val index = videos.indexOfFirst {
            (it.quality.getWhileDigit() ?: Int.MAX_VALUE) <= maxQuality
        }
        return if (index != -1) index else videos.lastIndex
    }

    private fun defaultAudioIndex(): Int =
        when (PreferenceHelper.getString(PreferenceKeys.DEFAULT_AUDIO_DOWNLOAD_QUALITY, "best")) {
            "none" -> -1
            "lowest" ->
                audios.indices.minByOrNull { audios[it].quality.getWhileDigit() ?: Int.MAX_VALUE }
                    ?: -1
            else -> audios.indices.firstOrNull() ?: -1
        }

    /**
     * @param chosen the positions in [fields], of which the first is always "none"
     * @return whether it is downloaded, which isn't the case if nothing was chosen
     */
    fun download(chosen: List<Int>): Boolean {
        val video = videos.getOrNull(chosen[0] - 1)
        val audio = audios.getOrNull(chosen[1] - 1)
        val subtitle = subtitles.getOrNull(chosen.getOrElse(2) { 0 } - 1)
        if (video == null && audio == null && subtitle == null) {
            Toast.makeText(context, R.string.nothing_selected, Toast.LENGTH_SHORT).show()
            return false
        }
        // video and audio choices only apply to this download; the defaults are in the settings
        PreferenceHelper.putString(SUBTITLE_LANGUAGE, subtitle?.code.orEmpty())
        DownloadHelper.startDownloadService(
            context,
            DownloadData(
                videoId = videoId,
                videoFormat = video?.format,
                videoQuality = video?.quality,
                audioFormat = audio?.format,
                audioQuality = audio?.quality,
                audioLanguage = audio?.audioTrackLocale,
                subtitleCode = subtitle?.code,
            ),
        )
        return true
    }

    companion object {
        private const val SUBTITLE_LANGUAGE = "subtitle_download_language"

        /** Whether a video is downloaded already. Tests replace it. */
        internal var findDownload: suspend (videoId: String) -> Boolean = {
            DatabaseHolder.Database.downloadDao().getDownloadById(it) != null
        }
    }
}
