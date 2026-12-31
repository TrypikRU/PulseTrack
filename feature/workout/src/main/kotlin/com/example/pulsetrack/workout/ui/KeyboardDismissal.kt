package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

private class FieldTouch {
    var downTime = Long.MIN_VALUE
}

private val LocalFieldTouch = staticCompositionLocalOf { FieldTouch() }

@Composable
fun KeyboardDismissal(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFieldTouch provides remember { FieldTouch() }, content = content)
}

// A field marks its hit during the initial pass, before the window observes it.
@Composable
fun Modifier.textInput(): Modifier {
    val field = LocalFieldTouch.current
    return pointerInput(field) {
        awaitEachGesture {
            field.downTime = awaitFirstDown(false, PointerEventPass.Initial).uptimeMillis
        }
    }
}

// Resolve focus where the modifier is attached. Dialogs have their own focus manager.
fun Modifier.dismissKeyboardOnTap(): Modifier =
    composed {
        val field = LocalFieldTouch.current
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val dismiss: () -> Unit =
            remember(focus, keyboard) {
                {
                    focus.clearFocus()
                    keyboard?.hide()
                }
            }
        pointerInput(field, dismiss) {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Final)
                if (down.uptimeMillis == field.downTime) return@awaitEachGesture
                do {
                    val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                    val change = changes.singleOrNull() ?: return@awaitEachGesture
                    if (change.id != down.id ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) {
                        return@awaitEachGesture
                    }
                    if (!change.pressed) {
                        if (change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                            dismiss()
                        }
                    }
                } while (change.pressed)
            }
        }
    }
