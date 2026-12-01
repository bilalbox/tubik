package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.github.libretube.shared.ui.video.plainText
import com.github.libretube.shared.ui.video.rememberLinks

private const val CollapsedLines = 2

/** Two lines of text; a click shows all of it and a long press copies it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExpandableText(
    text: String,
    onCopy: (String) -> Unit,
    onOpenLink: (url: String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
) {
    var isExpanded by rememberSaveable(text) { mutableStateOf(false) }
    val links = rememberLinks(onOpenLink)
    val linked = remember(text, links) { plainText(text, links) }
    Text(
        linked,
        modifier.combinedClickable(
            onClick = { isExpanded = !isExpanded },
            onLongClick = { onCopy(text) },
        ),
        maxLines = if (isExpanded) Int.MAX_VALUE else CollapsedLines,
        overflow = TextOverflow.Ellipsis,
        style = style,
    )
}
