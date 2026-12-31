package com.example.pulsetrack.workout.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class ExerciseDrag(
    private val list: LazyListState,
    private val move: (String, String) -> Unit,
) {
    var origin = 0f
    var source by mutableStateOf<String?>(null)
    var target by mutableStateOf<String?>(null)
    var y by mutableFloatStateOf(0f)

    fun update(delta: Float) {
        val layout = list.layoutInfo
        y = (y + delta).coerceIn(0f, layout.viewportSize.height.toFloat())
        val cursor = y - layout.beforeContentPadding
        // The name and action rows bracket the exercise rows.
        target = layout.visibleItemsInfo
            .firstOrNull {
                it.index in 1 until layout.totalItemsCount - 1 &&
                    cursor >= it.offset &&
                    cursor < it.offset + it.size
            }?.key as? String ?: target
    }

    fun finish(commit: Boolean) {
        val from = source
        val to = target
        source = null
        target = null
        if (!commit || from == null || to == null) return
        if (from != to) move(from, to)
    }
}
