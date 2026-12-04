package com.github.libretube.desktop.player

/**
 * Minimal WebVTT parser for desktop caption overlays. Supports cue timings with optional hours and
 * cue text (multi-line); ignores NOTE/STYLE/REGION blocks and HTML tags in cue bodies.
 */
object WebVttParser {
    data class Cue(val startMs: Long, val endMs: Long, val text: String)

    fun parse(raw: String): List<Cue> {
        val body = raw.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n')
        return body.split("\n\n").mapNotNull(::parseBlock).sortedBy { it.startMs }
    }

    fun cueAt(cues: List<Cue>, positionMs: Long): Cue? = cues.lastOrNull {
        positionMs in it.startMs until it.endMs
    }

    private fun parseBlock(block: String): Cue? {
        val lines = block.lines().filter { it.isNotBlank() }
        val timingIndex = lines.indexOfFirst { Arrow in it }
        val timing =
            if (lines.isEmpty() || timingIndex < 0) null else parseTiming(lines[timingIndex])
        val text = timing?.let {
            lines.drop(timingIndex + 1).joinToString("\n") { line -> stripTags(line) }.trim()
        }
        return if (timing != null && !text.isNullOrEmpty()) {
            Cue(timing.first, timing.second, text)
        } else {
            null
        }
    }

    private fun parseTiming(line: String): Pair<Long, Long>? {
        val parts = line.split(Arrow, limit = 2)
        if (parts.size != 2) return null
        val start = parseTimestamp(parts[0].trim())
        val end = parseTimestamp(parts[1].trim().substringBefore(' ').trim())
        return if (start != null && end != null && end > start) start to end else null
    }

    private fun parseTimestamp(value: String): Long? {
        val groups = Timestamp.matchEntire(value)?.groupValues ?: return null
        val hours = groups[1].toLongOrNull() ?: 0L
        val minutes = groups[2].toLongOrNull()
        val seconds = groups[3].toLongOrNull()
        val millis = groups[4].padEnd(MillisDigits, '0').take(MillisDigits).toLongOrNull()
        return minutes?.let { m ->
            seconds?.let { s ->
                millis?.let { ms ->
                    (((hours * SecondsPerMinute) + m) * SecondsPerMinute + s) * MsPerSecond + ms
                }
            }
        }
    }

    private fun stripTags(line: String): String = TagRegex.replace(line, "")

    private const val Arrow = "-->"
    private const val SecondsPerMinute = 60L
    private const val MsPerSecond = 1_000L
    private const val MillisDigits = 3
    private val Timestamp = Regex("""^(?:(\d{2,}):)?(\d{2}):(\d{2})[.](\d{1,3})$""")
    private val TagRegex = Regex("""</?[^>]+>""")
}
