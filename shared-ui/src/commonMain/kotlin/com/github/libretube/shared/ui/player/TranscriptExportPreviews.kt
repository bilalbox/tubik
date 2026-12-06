@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.player

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

@Composable
private fun TranscriptPreviewSheet(content: @Composable () -> Unit) {
    TubikTheme(isSystemInDarkTheme()) { Surface(Modifier.fillMaxSize()) { content() } }
}

@PreviewScreens
@Composable
private fun CaptionsWithExportPreview() = TranscriptPreviewSheet {
    CaptionsSheetContent(PreviewOptions, onExportTranscript = {}, onDismiss = {})
}

@PreviewScreens
@Composable
private fun TranscriptExportPreview() = TranscriptPreviewSheet {
    TranscriptExportBody(
        tracks = PreviewOptions.transcriptTracks,
        selectedTrackId = "en",
        includeTimestamps = true,
        isLoading = false,
        errorMessage = null,
        onSelectTrack = {},
        onToggleTimestamps = {},
        onCopy = {},
        onShare = {},
    )
}

@PreviewScreens
@Composable
private fun TranscriptExportErrorPreview() = TranscriptPreviewSheet {
    TranscriptExportBody(
        tracks = PreviewOptions.transcriptTracks,
        selectedTrackId = "en",
        includeTimestamps = false,
        isLoading = false,
        errorMessage = "Could not load transcript",
        onSelectTrack = {},
        onToggleTimestamps = {},
        onCopy = {},
        onShare = {},
    )
}
