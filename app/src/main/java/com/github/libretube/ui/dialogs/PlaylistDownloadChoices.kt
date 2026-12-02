package com.github.libretube.ui.dialogs

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.getWhileDigit
import com.github.libretube.helpers.LocaleHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.services.PlaylistDownloadEnqueueService
import com.github.libretube.shared.ui.dialogs.ChoiceField

/** How the videos of a playlist are downloaded. The choices are remembered for the next time. */
internal class PlaylistDownloadChoices(
    private val context: Context,
    private val id: String,
    private val name: String,
    private val type: PlaylistType,
) {
    private val languages = LocaleHelper.getAvailableLocales()

    // the first, automatic quality isn't offered
    private val videoQualities = context.resources.getStringArray(R.array.defres).drop(1)
    private val audioQualities =
        context.resources.getStringArray(R.array.audioQualityBitrates).toList()
    private val languageNames = languages.map { it.name }

    private fun field(label: Int, none: Int, options: List<String>, saved: String) =
        ChoiceField(
            context.getString(label),
            listOf(context.getString(none)) + options,
            options.indexOf(saved) + 1,
        )

    private fun savedLanguage(key: String) =
        languages.firstOrNull { it.code == PreferenceHelper.getString(key, "") }?.name.orEmpty()

    val fields =
        listOf(
            field(
                R.string.video,
                R.string.no_video,
                videoQualities,
                PreferenceHelper.getString(VIDEO, ""),
            ),
            field(
                R.string.audio,
                R.string.no_audio,
                audioQualities,
                PreferenceHelper.getString(AUDIO, ""),
            ),
            field(
                R.string.audio_language,
                R.string.default_language,
                languageNames,
                savedLanguage(AUDIO_LANGUAGE),
            ),
            field(R.string.captions, R.string.no_subtitle, languageNames, savedLanguage(CAPTIONS)),
        )

    /**
     * @return whether it is downloaded, which isn't the case if neither video nor audio was chosen
     */
    fun download(chosen: List<Int>): Boolean {
        val (video, audio) = chosen.map { it - 1 }
        val audioLanguage = chosen[AUDIO_LANGUAGE_FIELD] - 1
        val captions = chosen[CAPTIONS_FIELD] - 1
        PreferenceHelper.putString(AUDIO, audioQualities.getOrNull(audio).orEmpty())
        PreferenceHelper.putString(VIDEO, videoQualities.getOrNull(video).orEmpty())
        PreferenceHelper.putString(
            AUDIO_LANGUAGE,
            languages.getOrNull(audioLanguage)?.code.orEmpty(),
        )
        PreferenceHelper.putString(CAPTIONS, languages.getOrNull(captions)?.code.orEmpty())

        val maxVideo = videoQualities.getOrNull(video).getWhileDigit()
        val maxAudio = audioQualities.getOrNull(audio).getWhileDigit()
        if (maxVideo == null && maxAudio == null) {
            Toast.makeText(context, R.string.nothing_selected, Toast.LENGTH_SHORT).show()
            return false
        }
        val intent =
            Intent(context, PlaylistDownloadEnqueueService::class.java)
                .putExtra(IntentData.playlistId, id)
                .putExtra(IntentData.playlistType, type)
                .putExtra(IntentData.playlistName, name)
                .putExtra(IntentData.audioLanguage, languages.getOrNull(audioLanguage)?.code)
                .putExtra(IntentData.maxVideoQuality, maxVideo)
                .putExtra(IntentData.maxAudioQuality, maxAudio)
                .putExtra(IntentData.captionLanguage, languages.getOrNull(captions)?.code)
        ContextCompat.startForegroundService(context, intent)
        return true
    }

    private companion object {
        const val VIDEO = "playlist_download_video_quality"
        const val AUDIO = "playlist_download_audio_quality"
        const val AUDIO_LANGUAGE = "playlist_download_audio_language"
        const val CAPTIONS = "playlist_download_caption_language"
        const val AUDIO_LANGUAGE_FIELD = 2
        const val CAPTIONS_FIELD = 3
    }
}
