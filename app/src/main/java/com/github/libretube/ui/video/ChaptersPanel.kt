package com.github.libretube.ui.video

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.github.libretube.helpers.ChapterHighlightDrawables
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.player.ChapterList
import com.github.libretube.shared.ui.player.ChaptersContent
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.util.DataSaverMode

internal fun mediaImages(context: Context) =
    MediaImages(ImageHelper.imageLoader) { !DataSaverMode.isEnabled(context) }

/** Follows the value for as long as it is shown. */
@Composable
internal fun <T> LiveData<T>.observed(): State<T?> {
    val state = remember(this) { mutableStateOf(value) }
    DisposableEffect(this) {
        val observer = Observer<T> { state.value = it }
        observeForever(observer)
        onDispose { removeObserver(observer) }
    }
    return state
}

/** The chapters of what is played, in the video and the audio player alike. */
@Composable
internal fun Chapters(
    model: ChaptersViewModel,
    images: MediaImages,
    videoSeconds: Long,
    onSeek: (positionMillis: Long) -> Unit,
) {
    val chapters = model.chaptersLiveData.observed().value.orEmpty()
    val current = model.currentChapterIndex.observed().value ?: -1
    ChaptersContent(
        ChapterList(chapters, current, videoSeconds),
        images,
        onSeek,
        Modifier.navigationBarsPadding(),
    ) { chapter, modifier ->
        ChapterHighlightDrawables[chapter]?.let {
            Image(
                it.toBitmap().asImageBitmap(),
                contentDescription = null,
                modifier,
                contentScale = ContentScale.Crop,
            )
        }
    }
}
