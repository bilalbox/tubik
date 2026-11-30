package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow

private const val CollapsedLines = 2
private val WebUrl = Regex("""https?://[^\s<>"]*[^\s<>".,;:!?)]""")

internal fun withLinks(text: String, styles: TextLinkStyles? = null): AnnotatedString =
    buildAnnotatedString {
        append(text)
        WebUrl.findAll(text).forEach {
            addLink(LinkAnnotation.Url(it.value, styles), it.range.first, it.range.last + 1)
        }
    }

/** Two lines of text; a click shows all of it and a long press copies it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExpandableText(
    text: String,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
) {
    var isExpanded by rememberSaveable(text) { mutableStateOf(false) }
    val linkColor = MaterialTheme.colorScheme.primary
    val linked =
        remember(text, linkColor) {
            withLinks(text, TextLinkStyles(SpanStyle(color = linkColor)))
        }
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
