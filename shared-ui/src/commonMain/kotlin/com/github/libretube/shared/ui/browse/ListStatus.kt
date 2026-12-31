package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.retry
import com.github.libretube.shared.ui.resources.unknown_error
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val MaxTextWidth = 320.dp
private val EmptyListPadding = 64.dp

/** What an empty list says: that there is nothing, and [hint] how something gets there. */
internal data class EmptyText(val title: StringResource, val hint: StringResource? = null)

/** What is below the rows of a list while it is loading, or once that failed. */
internal data class ListStatus(
    val isLoading: Boolean,
    val hasFailed: Boolean,
    val isEmpty: Boolean,
)

/**
 * The end of a list: that it is loading, that this failed, or why there is nothing. Shows nothing
 * below rows that are complete.
 */
@Composable
internal fun ListEnd(
    status: ListStatus,
    onRetry: () -> Unit,
    empty: EmptyText,
    modifier: Modifier = Modifier,
) {
    if (!status.isLoading && !status.hasFailed && !status.isEmpty) return
    Column(
        modifier
            .fillMaxWidth()
            .padding(
                horizontal = TubikSpacing.Xl,
                vertical = if (status.isEmpty) EmptyListPadding else TubikSpacing.Lg,
            ),
        Arrangement.spacedBy(TubikSpacing.Md),
        Alignment.CenterHorizontally,
    ) {
        when {
            status.isLoading -> CircularProgressIndicator()
            status.hasFailed -> {
                Text(stringResource(Res.string.unknown_error), textAlign = TextAlign.Center)
                FilledTonalButton(onRetry) { Text(stringResource(Res.string.retry)) }
            }
            else -> Empty(empty)
        }
    }
}

@Composable
private fun Empty(text: EmptyText) {
    Column(
        Modifier.widthIn(max = MaxTextWidth),
        Arrangement.spacedBy(TubikSpacing.Xs),
        Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(text.title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        text.hint?.let {
            Text(
                stringResource(it),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
