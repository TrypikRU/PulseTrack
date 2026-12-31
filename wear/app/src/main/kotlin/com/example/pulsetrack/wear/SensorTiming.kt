package com.example.pulsetrack.wear

import com.example.pulsetrack.workout.MAX_BPM
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

internal fun measuredBpm(
    start: Long,
    timestamp: Long,
    value: Double,
): Int? = if (timestamp >= start && value in 1.0..MAX_BPM.toDouble()) value.roundToInt() else null

internal suspend fun waitForRest(
    deadline: Long,
    now: () -> Long = System::currentTimeMillis,
    isCurrent: () -> Boolean,
): Boolean {
    // A replay of an already expired deadline must not vibrate again.
    var remaining = deadline - now()
    if (remaining <= 0) return false
    do {
        delay(remaining.milliseconds)
        remaining = deadline - now()
    } while (remaining > 0)
    return isCurrent()
}
