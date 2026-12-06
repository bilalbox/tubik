package com.github.libretube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

private const val BytesPerMib = 1024.0 * 1024.0

@Composable
internal fun DesktopUpdateDialog(controller: DesktopUpdateController) {
    when (val ui = controller.state) {
        DesktopUpdateUiState.Hidden -> Unit
        is DesktopUpdateUiState.Prompt ->
            PromptDialog(
                version = ui.manifest.version,
                sizeBytes = ui.selected.artifact.size,
                onDownload = controller::downloadAndInstall,
                onWebsite = controller::openWebsiteAndDismiss,
                onDismiss = controller::dismiss,
            )
        is DesktopUpdateUiState.Downloading ->
            DownloadingDialog(
                version = ui.manifest.version,
                bytesRead = ui.bytesRead,
                totalBytes = ui.totalBytes,
                onCancel = controller::dismiss,
            )
        is DesktopUpdateUiState.Error ->
            ErrorDialog(
                version = ui.manifest.version,
                message = ui.message,
                onRetry = controller::downloadAndInstall,
                onWebsite = controller::openWebsiteAndDismiss,
                onDismiss = controller::dismiss,
            )
    }
}

@Composable
private fun PromptDialog(
    version: String,
    sizeBytes: Long,
    onDownload: () -> Unit,
    onWebsite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sizeText =
        if (sizeBytes > 0L) " (${"%.1f".format(Locale.US, sizeBytes / BytesPerMib)} MB)" else ""
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tubik Desktop $version available") },
        text = {
            Text(
                "A new desktop release is ready to download and verify with SHA-256$sizeText.",
            )
        },
        confirmButton = { TextButton(onClick = onDownload) { Text("Download & Install") } },
        dismissButton = {
            TextButton(onClick = onWebsite) { Text("Website") }
            TextButton(onClick = onDismiss) { Text("Later") }
        },
    )
}

@Composable
private fun DownloadingDialog(
    version: String,
    bytesRead: Long,
    totalBytes: Long,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Downloading Tubik Desktop $version") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (totalBytes > 0L) {
                    val fraction = (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "${"%.1f".format(Locale.US, bytesRead / BytesPerMib)} / " +
                            "${"%.1f".format(Locale.US, totalBytes / BytesPerMib)} MB",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun ErrorDialog(
    version: String,
    message: String,
    onRetry: () -> Unit,
    onWebsite: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update to $version failed") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onRetry) { Text("Retry") } },
        dismissButton = {
            TextButton(onClick = onWebsite) { Text("Website") }
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
