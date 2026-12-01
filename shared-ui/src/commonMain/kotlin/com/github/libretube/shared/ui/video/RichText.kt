package com.github.libretube.shared.ui.video

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

private val Tag = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9]*)([^<>]*)>""")
private val Href = Regex("""href\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
private val Entity = Regex("""&(#\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]+);""")
private val WebUrl = Regex("""https?://[^\s<>"]*[^\s<>".,;:!?)]""")
private val WebScheme = Regex("""^https?://""", RegexOption.IGNORE_CASE)
private val LineBreak = Regex("""[ \t]*\r?\n[ \t]*""")
private val Entities =
    mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
    )
private const val HexRadix = 16
private const val MaxCodePoint = 0x10FFFF
private const val FirstSupplementary = 0x10000
private const val SurrogateBits = 10
private const val LowSurrogateMask = 0x3FF
private val Surrogates = 0xD800..0xDFFF

/**
 * How the links of a text look, and what opens them. Links never open by themselves: one of them
 * may lead to a video, and it is up to [open] whether and where that is played.
 */
internal class Links(val style: TextLinkStyles, val open: (url: String) -> Unit)

/** A description, which is HTML or plain text. */
internal fun descriptionText(text: String, links: Links): AnnotatedString =
    if ('<' in text && '>' in text) htmlText(text, links) else plainText(text, links)

internal fun plainText(text: String, links: Links): AnnotatedString = buildAnnotatedString {
    append(text)
    WebUrl.findAll(text).forEach {
        addLink(link(it.value, links), it.range.first, it.range.last + 1)
    }
}

/** The text of [html] with the tags that YouTube uses; others are left out. */
internal fun htmlText(html: String, links: Links): AnnotatedString = buildAnnotatedString {
    val open = ArrayDeque<String>()
    var end = 0
    for (tag in Tag.findAll(html)) {
        append(decode(html.substring(end, tag.range.first)))
        end = tag.range.last + 1
        val (slash, rawName, attributes) = tag.destructured
        val name = rawName.lowercase()
        when {
            name == "br" -> append('\n')
            name == "p" -> if (slash.isNotEmpty()) append("\n\n")
            slash.isEmpty() -> if (openTag(name, attributes, links)) open.addLast(name)
            // what was opened after it ends with it
            name in open -> do pop() while (open.removeLast() != name)
        }
    }
    append(decode(html.substring(end)))
}

/** @return whether something was opened, which has to be closed */
private fun AnnotatedString.Builder.openTag(
    name: String,
    attributes: String,
    links: Links,
): Boolean {
    val style =
        when (name) {
            "b",
            "strong" -> SpanStyle(fontWeight = FontWeight.Bold)
            "i",
            "em" -> SpanStyle(fontStyle = FontStyle.Italic)
            "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
            "s",
            "strike",
            "del" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            else -> null
        }
    val link = if (name == "a") linkTo(attributes, links) else null
    if (style != null) pushStyle(style)
    if (link != null) pushLink(link)
    return style != null || link != null
}

private fun linkTo(attributes: String, links: Links): LinkAnnotation? {
    val match = Href.find(attributes)
    val url = match?.let { decodeEntities(it.groupValues[1] + it.groupValues[2]) }.orEmpty()
    return if (WebScheme.containsMatchIn(url)) link(url, links) else null
}

private fun link(url: String, links: Links) =
    LinkAnnotation.Clickable(url, links.style) { links.open(url) }

// a line break in HTML is only a space
private fun decode(text: String) = decodeEntities(text.replace(LineBreak, " "))

private fun decodeEntities(text: String): String =
    Entity.replace(text) { match ->
        val name = match.groupValues[1]
        when {
            name.startsWith("#x", ignoreCase = true) ->
                codePoint(name.drop(2).toIntOrNull(HexRadix))
            name.startsWith("#") -> codePoint(name.drop(1).toIntOrNull())
            else -> Entities[name]
        } ?: match.value
    }

private fun codePoint(code: Int?): String? =
    when {
        code == null || code <= 0 || code > MaxCodePoint || code in Surrogates -> null
        code < FirstSupplementary -> code.toChar().toString()
        else -> {
            val offset = code - FirstSupplementary
            val high = Surrogates.first + (offset shr SurrogateBits)
            val low = Char.MIN_LOW_SURROGATE.code + (offset and LowSurrogateMask)
            charArrayOf(high.toChar(), low.toChar()).concatToString()
        }
    }
