package com.github.libretube.shared.ui.player

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** A semitone is a twelfth of an octave, and an octave doubles the pitch. */
object Semitones {
    const val OCTAVE = 12

    fun toPitch(semitones: Float): Float = 2f.pow(semitones / OCTAVE)

    /** Rounded, so that what the player reports back doesn't look changed. */
    fun fromPitch(pitch: Float): Float = round(log2(pitch) * OCTAVE)

    fun coerce(semitones: Float): Float = round(semitones).coerceIn(-Max, Max)

    /** The entered semitones, or null if they aren't in range. */
    fun parse(text: String): Float? =
        text.trim().replace(',', '.').toFloatOrNull()?.takeIf { abs(it) <= Max }?.let(::round)

    private fun round(value: Float): Float = (value * Digits).roundToInt() / Digits

    private const val Max = OCTAVE.toFloat()
    private const val Digits = 100f
}

/** "1.25x" or "2x". */
fun formatSpeed(speed: Float): String = "${trimmed(speed)}x"

internal fun trimmed(value: Float): String {
    val rounded = (value * TwoDigits).roundToInt() / TwoDigits
    return rounded.toString().removeSuffix(".0")
}

private const val TwoDigits = 100f
