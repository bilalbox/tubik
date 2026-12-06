package com.github.libretube.shared.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.captions
import com.github.libretube.shared.ui.resources.copy_tooltip
import com.github.libretube.shared.ui.resources.export_transcript
import com.github.libretube.shared.ui.resources.ic_copy
import com.github.libretube.shared.ui.resources.ic_share
import com.github.libretube.shared.ui.resources.include_timestamps
import com.github.libretube.shared.ui.resources.loading_transcript
import com.github.libretube.shared.ui.resources.share
import com.github.libretube.shared.ui.resources.transcript_empty
import com.github.libretube.shared.ui.resources.transcript_error
import com.github.libretube.transcript.EmptyTranscriptException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Captions picker sheet with an optional Export Transcript action in the header. */
@Composable
internal fun CaptionsSheetContent(
    video: VideoOptions,
    onExportTranscript: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SheetTitle(Res.string.captions, Modifier.weight(1f))
            if (video.transcriptTracks.isNotEmpty()) {
                IconButton(onClick = onExportTranscript) {
                    Icon(
                        painterResource(Res.drawable.ic_share),
                        contentDescription = stringResource(Res.string.export_transcript),
                    )
                }
            }
        }
        ChoicesList(captionChoices(video), onDismiss)
    }
}

/** Sheet for selecting a subtitle track, toggling timestamps, and copying or sharing transcript. */
@Composable
internal fun TranscriptExportContent(
    video: VideoOptions,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tracks = video.transcriptTracks
    var selectedTrackId by
        remember(tracks) {
            mutableStateOf(tracks.firstOrNull { it.isActive }?.id ?: tracks.firstOrNull()?.id)
        }
    var includeTimestamps by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val emptyError = stringResource(Res.string.transcript_empty)
    val genericError = stringResource(Res.string.transcript_error)

    fun export(action: (String) -> Unit) {
        val trackId = selectedTrackId
        if (isLoading || trackId == null) return
        errorMessage = null
        isLoading = true
        scope.launch {
            try {
                val text = video.loadTranscript(trackId, includeTimestamps)
                isLoading = false
                action(text)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: EmptyTranscriptException) {
                isLoading = false
                errorMessage = emptyError
            } catch (
                @Suppress("TooGenericExceptionCaught") // Network/parser failures show sheet error.
                e: Exception,) {
                isLoading = false
                errorMessage = e.message?.takeIf { it.isNotBlank() } ?: genericError
            }
        }
    }

    TranscriptExportBody(
        tracks = tracks,
        selectedTrackId = selectedTrackId,
        includeTimestamps = includeTimestamps,
        isLoading = isLoading,
        errorMessage = errorMessage,
        onSelectTrack = {
            selectedTrackId = it
            errorMessage = null
        },
        onToggleTimestamps = {
            includeTimestamps = it
            errorMessage = null
        },
        onCopy = { export(video::copy) },
        onShare = { export { text -> video.shareTranscript(video.videoTitle, text) } },
        modifier = modifier,
    )
}

@Suppress("LongParameterList") // Stateless UI body driven by TranscriptExportContent.
@Composable
internal fun TranscriptExportBody(
    tracks: List<TranscriptTrack>,
    selectedTrackId: String?,
    includeTimestamps: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    onSelectTrack: (String) -> Unit,
    onToggleTimestamps: (Boolean) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        SheetTitle(Res.string.export_transcript)
        TranscriptTrackList(tracks, selectedTrackId, isLoading, onSelectTrack)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        TimestampToggleRow(includeTimestamps, isLoading, onToggleTimestamps)
        if (isLoading) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(stringResource(Res.string.loading_transcript))
            }
        }
        errorMessage?.let { message ->
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        TranscriptExportActions(
            enabled = !isLoading && selectedTrackId != null,
            onCopy = onCopy,
            onShare = onShare,
        )
    }
}

@Composable
private fun TranscriptTrackList(
    tracks: List<TranscriptTrack>,
    selectedTrackId: String?,
    isLoading: Boolean,
    onSelectTrack: (String) -> Unit,
) {
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp).selectableGroup()) {
        items(tracks, key = { it.id }, contentType = { "transcript_track" }) { track ->
            val selected = track.id == selectedTrackId
            Row(
                Modifier.fillMaxWidth()
                    .selectable(
                        selected = selected,
                        enabled = !isLoading,
                        role = Role.RadioButton,
                    ) {
                        onSelectTrack(track.id)
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null, enabled = !isLoading)
                Text(track.label)
            }
        }
    }
}

@Composable
private fun TimestampToggleRow(
    includeTimestamps: Boolean,
    isLoading: Boolean,
    onToggleTimestamps: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(
                value = includeTimestamps,
                enabled = !isLoading,
                role = Role.Switch,
                onValueChange = onToggleTimestamps,
            )
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.include_timestamps), Modifier.weight(1f))
        Switch(checked = includeTimestamps, onCheckedChange = null, enabled = !isLoading)
    }
}

@Composable
private fun TranscriptExportActions(
    enabled: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
    ) {
        OutlinedButton(onClick = onCopy, enabled = enabled) {
            Icon(
                painterResource(Res.drawable.ic_copy),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.copy_tooltip))
        }
        Button(onClick = onShare, enabled = enabled) {
            Icon(
                painterResource(Res.drawable.ic_share),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.share))
        }
    }
}
