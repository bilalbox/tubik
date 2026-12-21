package com.github.libretube.shared.ui.theme

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier

/**
 * A slider that shows [value], which its owner keeps: it follows when the value changes from
 * outside, such as the playback position, as Material3's value-based slider did.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ValueSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    state.value = value
    Slider(
        state,
        onValueChange,
        modifier,
        enabled,
        onValueChangeFinished,
        colors,
        interactionSource,
    )
}

/** The state of a text field and the [input] it needs, for text its owner keeps. */
@Stable internal class SyncedText(val state: TextFieldState, val input: InputTransformation)

/**
 * A text field for [text], which its owner keeps: each edit by the user reaches [onTextChange] at
 * once, and when the text changes from outside the user goes on at its end.
 */
@Composable
internal fun rememberSyncedText(text: String, onTextChange: (String) -> Unit): SyncedText {
    val state = rememberTextFieldState(text)
    val currentOnTextChange by rememberUpdatedState(onTextChange)
    SideEffect(text) {
        if (state.text.toString() != text) state.setTextAndPlaceCursorAtEnd(text)
    }
    return remember(state) {
        SyncedText(state, InputTransformation { currentOnTextChange(asCharSequence().toString()) })
    }
}
