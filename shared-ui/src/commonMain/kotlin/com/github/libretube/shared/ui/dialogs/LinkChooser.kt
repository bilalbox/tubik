package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Lets the user choose which app opens a link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkChooser(apps: List<LinkApp>, onOpen: (LinkApp) -> Unit, onDismiss: () -> Unit) =
    ModalBottomSheet(onDismiss) { LinkApps(apps, onOpen) }

@Composable
internal fun LinkApps(
    apps: List<LinkApp>,
    onOpen: (LinkApp) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(GridCells.Fixed(COLUMNS), modifier.fillMaxWidth()) {
        items(apps, key = { it.id }, contentType = { "link_app" }) { app ->
            Column(
                Modifier.clickable { onOpen(app) }.padding(10.dp),
                Arrangement.spacedBy(4.dp),
                Alignment.CenterHorizontally,
            ) {
                app.icon?.let { Image(it, contentDescription = null, Modifier.size(56.dp)) }
                Text(
                    app.name,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

private const val COLUMNS = 3
