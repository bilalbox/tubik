package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

private val WideModalBreakpoint = 840.dp
private val DialogMinWidth = 320.dp
private val DialogMaxWidth = 460.dp
private val DialogMaxHeight = 620.dp

/**
 * Shows a centered [Dialog] on wide desktop/tablet viewports and a [ModalBottomSheet] on narrow
 * screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdaptiveSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberExpandedSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val windowWidthPx = LocalWindowInfo.current.containerSize.width
    val windowWidthDp = with(LocalDensity.current) { windowWidthPx.toDp() }
    if (windowWidthPx > 0 && windowWidthDp >= WideModalBreakpoint) {
        Dialog(onDismissRequest = onDismiss) {
            Surface(
                modifier
                    .widthIn(min = DialogMinWidth, max = DialogMaxWidth)
                    .heightIn(max = DialogMaxHeight),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 6.dp,
            ) {
                androidx.compose.foundation.layout.Column(
                    Modifier.padding(top = 12.dp, bottom = 8.dp),
                    content = content,
                )
            }
        }
    } else {
        ModalBottomSheet(onDismiss, modifier, sheetState, content = content)
    }
}

/** A sheet that is hidden or fully expanded, never partially. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberExpandedSheetState(): SheetState =
    rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
