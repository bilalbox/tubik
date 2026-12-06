package com.github.libretube.transcript

import java.io.IOException

/** A single parsed subtitle cue with millisecond timings and plain text. */
data class TranscriptCue(val startMs: Long, val endMs: Long, val text: String)

/** Raised when a subtitle payload parses to no usable transcript text. */
class EmptyTranscriptException(message: String = "Transcript is empty") : IOException(message)

/** Normalizes, deduplicates, and formats parsed [TranscriptCue]s into a readable transcript. */
object TranscriptFormatter {
    private const val MS_PER_SECOND = 1_000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val MS_PER_HOUR = SECONDS_PER_HOUR * MS_PER_SECOND
    private val HorizontalWhitespace = Regex("""[ \t\u00A0]+""")

    fun deduplicate(cues: List<TranscriptCue>): List<TranscriptCue> {
        if (cues.isEmpty()) return emptyList()
        var lastCueLines = emptyList<String>()
        val result = mutableListOf<TranscriptCue>()
        for (cue in cues.sortedBy { it.startMs }) {
            val lines = normalizeLines(cue.text)
            if (lines.isNotEmpty()) {
                val overlap = lineOverlap(lastCueLines, lines)
                lastCueLines = lines
                val combined = lines.drop(overlap).joinToString(" ")
                if (combined.isNotEmpty()) {
                    appendOrMergeCue(result, cue, combined)
                }
            }
        }
        return result
    }

    fun format(cues: List<TranscriptCue>, includeTimestamps: Boolean): String {
        val cleaned = deduplicate(cues)
        return when {
            cleaned.isEmpty() -> ""
            !includeTimestamps -> cleaned.joinToString("\n") { it.text }
            else -> {
                val useHours = cleaned.any { it.startMs >= MS_PER_HOUR }
                cleaned.joinToString("\n") {
                    "[${formatTimestamp(it.startMs, useHours)}] ${it.text}"
                }
            }
        }
    }

    private fun normalizeLines(text: String): List<String> =
        text
            .split('\n')
            .map { HorizontalWhitespace.replace(it.trim(), " ") }
            .filter { it.isNotEmpty() }

    private fun appendOrMergeCue(
        result: MutableList<TranscriptCue>,
        cue: TranscriptCue,
        combined: String,
    ) {
        val prev = result.lastOrNull()
        when {
            prev == null -> result += TranscriptCue(cue.startMs, cue.endMs, combined)
            combined == prev.text || prev.text.startsWith(combined) -> Unit
            isWordBoundaryPrefix(prev.text, combined) ->
                result[result.lastIndex] =
                    prev.copy(endMs = maxOf(prev.endMs, cue.endMs), text = combined)
            else -> result += TranscriptCue(cue.startMs, cue.endMs, combined)
        }
    }

    private fun lineOverlap(previous: List<String>, current: List<String>): Int =
        (minOf(previous.size, current.size) downTo 1).firstOrNull { len ->
            previous.subList(previous.size - len, previous.size) == current.subList(0, len)
        } ?: 0

    private fun isWordBoundaryPrefix(prefix: String, full: String): Boolean =
        full.startsWith(prefix) &&
            (full.length == prefix.length || !full[prefix.length].isLetterOrDigit())

    private fun formatTimestamp(ms: Long, useHours: Boolean): String {
        val totalSeconds = maxOf(0L, ms) / MS_PER_SECOND
        val hours = totalSeconds / SECONDS_PER_HOUR
        val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSeconds % SECONDS_PER_MINUTE
        val mm = minutes.toString().padStart(2, '0')
        val ss = seconds.toString().padStart(2, '0')
        return if (useHours || hours > 0L) {
            val hh = hours.toString().padStart(2, '0')
            "$hh:$mm:$ss"
        } else {
            "$mm:$ss"
        }
    }
}
