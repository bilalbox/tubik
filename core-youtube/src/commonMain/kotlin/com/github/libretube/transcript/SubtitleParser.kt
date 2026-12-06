package com.github.libretube.transcript

/**
 * Pure-Kotlin subtitle parser supporting TTML, YouTube XML timedtext (`srv1`/`srv3`), WebVTT, and
 * SRT. Strips inline styling markup and decodes HTML/XML entities cleanly.
 */
@Suppress("MagicNumber", "TooManyFunctions") // Time-unit conversions and format-specific helpers.
object SubtitleParser {
    private val BlankLineSplit = Regex("""\n{2,}""")
    private val CueTimestamp = Regex("""^(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})$""")
    private val BrTag = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val InlineTag = Regex("""<[^>]+>""")
    private val TickRateAttr = Regex("""\b(?:ttp:)?tickRate\s*=\s*["'](\d+)["']""")
    private val TtmlParagraph =
        Regex("""<(?:\w+:)?p\b([^>]*)>(.*?)</(?:\w+:)?p>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val TimedTextTag =
        Regex("""<text\b([^>]*)>(.*?)</text>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val XmlAttribute = Regex("""([\w:-]+)\s*=\s*["']([^"']*)["']""")
    private val ClockTime = Regex("""^(\d+):(\d{1,2}):(\d{1,2})(?:[.:](\d+))?$""")
    private val ShortClockTime = Regex("""^(\d{1,2}):(\d{1,2})(?:\.(\d+))?$""")
    private val OffsetTime = Regex("""^(\d+(?:\.\d+)?)(h|m|ms|s|t)$""")
    private val EntityPattern = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp);""")
    private val WhitespaceRun = Regex("""[ \t\u00A0]+""")
    private val VttMetadataPrefixes = listOf("WEBVTT", "NOTE", "STYLE", "REGION")

    private const val DEFAULT_TICK_RATE = 10_000_000L
    private const val ARROW = "-->"

    fun parse(raw: String, mimeType: String? = null): List<TranscriptCue> {
        val normalized = raw.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.isBlank()) return emptyList()
        val isXml =
            mimeType?.contains("ttml", ignoreCase = true) == true ||
                mimeType?.contains("xml", ignoreCase = true) == true ||
                looksLikeXmlTimedText(normalized)
        return if (isXml) parseXml(normalized) else parseVttOrSrt(normalized)
    }

    private fun looksLikeXmlTimedText(text: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.startsWith('<') &&
            (trimmed.contains("<p", ignoreCase = true) ||
                trimmed.contains("<tt:p", ignoreCase = true) ||
                trimmed.contains("<text", ignoreCase = true))
    }

    private fun parseVttOrSrt(body: String): List<TranscriptCue> =
        BlankLineSplit.split(body).mapNotNull(::parseCueBlock)

    private fun parseCueBlock(block: String): TranscriptCue? {
        val lines = block.lines().filter { it.isNotBlank() }
        val header = lines.firstOrNull()?.trim().orEmpty()
        val isMetadata = VttMetadataPrefixes.any { header.startsWith(it) }
        val timingIndex =
            if (lines.isEmpty() || isMetadata) -1 else lines.indexOfFirst { ARROW in it }
        val timing = if (timingIndex >= 0) parseCueTiming(lines[timingIndex]) else null
        val cleaned = timing?.let {
            cleanCueBody(lines.drop(timingIndex + 1).joinToString("\n"), decodeAfterStrip = true)
        }
        return if (timing != null && !cleaned.isNullOrEmpty()) {
            TranscriptCue(timing.first, timing.second, cleaned)
        } else {
            null
        }
    }

    private fun parseCueTiming(line: String): Pair<Long, Long>? {
        val parts = line.split(ARROW, limit = 2)
        val start = if (parts.size == 2) parseCueTimestamp(parts[0].trim()) else null
        val endToken =
            if (parts.size == 2) parts[1].trim().substringBefore(' ').substringBefore('\t').trim()
            else ""
        val end = if (start != null) parseCueTimestamp(endToken) else null
        return if (start != null && end != null && end >= start) start to end else null
    }

    private fun parseCueTimestamp(value: String): Long? {
        val groups = CueTimestamp.matchEntire(value)?.groupValues ?: return null
        val parts =
            listOf(
                    groups[1].ifEmpty { "0" },
                    groups[2],
                    groups[3],
                    groups[4].padEnd(3, '0').take(3),
                )
                .mapNotNull { it.toLongOrNull() }
                .takeIf { it.size == 4 }
        return parts?.let { (h, m, s, ms) -> (((h * 60L) + m) * 60L + s) * 1_000L + ms }
    }

    private fun parseXml(body: String): List<TranscriptCue> {
        val tickRate =
            TickRateAttr.find(body)?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0L }
                ?: DEFAULT_TICK_RATE
        val ttmlCues =
            TtmlParagraph.findAll(body)
                .mapNotNull { match ->
                    val attrs = parseAttributes(match.groupValues[1])
                    val timing = parseXmlTiming(attrs, tickRate) ?: return@mapNotNull null
                    val text = cleanCueBody(match.groupValues[2], decodeAfterStrip = true)
                    if (text.isNotEmpty()) TranscriptCue(timing.first, timing.second, text)
                    else null
                }
                .toList()
        if (ttmlCues.isNotEmpty()) return ttmlCues

        return TimedTextTag.findAll(body)
            .mapNotNull { match ->
                val attrs = parseAttributes(match.groupValues[1])
                val startSec = attrs["start"]?.toDoubleOrNull() ?: return@mapNotNull null
                val durSec = attrs["dur"]?.toDoubleOrNull() ?: 0.0
                val startMs = (startSec * 1_000.0).toLong()
                val endMs = startMs + maxOf(0L, (durSec * 1_000.0).toLong())
                val text = cleanCueBody(match.groupValues[2], decodeAfterStrip = true)
                if (text.isNotEmpty()) TranscriptCue(startMs, endMs, text) else null
            }
            .toList()
    }

    private fun parseAttributes(raw: String): Map<String, String> =
        XmlAttribute.findAll(raw).associate { it.groupValues[1] to it.groupValues[2] }

    private fun parseXmlTiming(attrs: Map<String, String>, tickRate: Long): Pair<Long, Long>? {
        val srv3Start = attrs["t"]?.toLongOrNull()
        if (srv3Start != null) {
            val dur = attrs["d"]?.toLongOrNull() ?: 0L
            return srv3Start to (srv3Start + maxOf(0L, dur))
        }
        val begin = attrs["begin"]?.let { parseTtmlTime(it, tickRate) }
        val end = begin?.let { b ->
            attrs["end"]?.let { parseTtmlTime(it, tickRate) }
                ?: attrs["dur"]?.let { d -> parseTtmlTime(d, tickRate)?.let { b + it } }
                ?: b
        }
        return if (begin != null && end != null && end >= begin) begin to end else null
    }

    private fun parseTtmlTime(raw: String, tickRate: Long): Long? {
        val value = raw.trim()
        return parseOffsetTime(value, tickRate)
            ?: parseClockTime(value)
            ?: parseShortClockTime(value)
    }

    private fun parseOffsetTime(value: String, tickRate: Long): Long? {
        val match = OffsetTime.matchEntire(value)
        val amount = match?.groupValues?.get(1)?.toDoubleOrNull()
        return if (match != null && amount != null) {
            when (match.groupValues[2]) {
                "h" -> (amount * 3_600_000.0).toLong()
                "m" -> (amount * 60_000.0).toLong()
                "s" -> (amount * 1_000.0).toLong()
                "ms" -> amount.toLong()
                "t" -> ((amount * 1_000.0) / tickRate.toDouble()).toLong()
                else -> null
            }
        } else {
            null
        }
    }

    private fun parseClockTime(value: String): Long? {
        val match = ClockTime.matchEntire(value) ?: return null
        val h = match.groupValues[1].toLongOrNull()
        val min = match.groupValues[2].toLongOrNull()
        val sec = match.groupValues[3].toLongOrNull()
        val frac = match.groupValues[4]
        val ms = if (frac.isEmpty()) 0L else frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return if (h != null && min != null && sec != null) {
            (((h * 60L) + min) * 60L + sec) * 1_000L + ms
        } else {
            null
        }
    }

    private fun parseShortClockTime(value: String): Long? {
        val match = ShortClockTime.matchEntire(value) ?: return null
        val min = match.groupValues[1].toLongOrNull()
        val sec = match.groupValues[2].toLongOrNull()
        val frac = match.groupValues[3]
        val ms = if (frac.isEmpty()) 0L else frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return if (min != null && sec != null) {
            (min * 60L + sec) * 1_000L + ms
        } else {
            null
        }
    }

    private fun cleanCueBody(raw: String, decodeAfterStrip: Boolean): String {
        val withLineBreaks = BrTag.replace(raw, "\n")
        val withoutTags = InlineTag.replace(withLineBreaks, "")
        val decoded = if (decodeAfterStrip) decodeEntities(withoutTags) else withoutTags
        return decoded
            .lines()
            .map { WhitespaceRun.replace(it.trim(), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun decodeEntities(input: String): String =
        EntityPattern.replace(input) { match ->
            when (val token = match.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> decodeNumericEntity(token) ?: match.value
            }
        }

    private fun decodeNumericEntity(token: String): String? {
        val parsed =
            if (token.startsWith("#x", ignoreCase = true)) {
                token.substring(2).toIntOrNull(16)
            } else if (token.startsWith("#")) {
                token.substring(1).toIntOrNull(10)
            } else {
                null
            }
        val codePoint = parsed ?: return null
        return if (Character.isValidCodePoint(codePoint)) {
            String(Character.toChars(codePoint))
        } else {
            null
        }
    }
}
