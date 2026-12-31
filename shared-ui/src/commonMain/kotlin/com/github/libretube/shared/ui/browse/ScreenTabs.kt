package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val WideTabsWidth = 600.dp
private const val LargeFontScale = 1.3f

/** The parts of a screen, right below the top bar and in its color. */
@Composable
internal fun <T> ScreenTabs(
    all: List<T>,
    selected: T,
    title: (T) -> StringResource,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    val tabs =
        @Composable {
            all.forEach { tab ->
                Tab(
                    tab == selected,
                    { onSelect(tab) },
                    text = {
                        Text(
                            stringResource(title(tab)),
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1,
                        )
                    },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    val index = all.indexOf(selected)
    Surface(modifier.fillMaxWidth(), color = color) {
        BoxWithConstraints {
            // equal parts would be too narrow for large text, and too far apart in a wide window
            val isLargeText = LocalDensity.current.fontScale > LargeFontScale
            if (isLargeText || maxWidth >= WideTabsWidth) {
                PrimaryScrollableTabRow(index, containerColor = color, edgePadding = 0.dp) {
                    tabs()
                }
            } else {
                PrimaryTabRow(index, containerColor = color) { tabs() }
            }
        }
    }
}
