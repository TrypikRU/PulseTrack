package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.Workout
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToLong

private const val WEIGHT_SCALE = 100
private const val MILLIS_PER_SECOND = 1000

internal val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))

internal fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

internal enum class PeriodUnit(
    val label: String,
    val months: Long,
) {
    Week("Неделя", 0),
    Month("Месяц", 1),
    Quarter("Квартал", 3),
    Year("Год", 12),
    ;

    fun first(day: LocalDate): LocalDate =
        if (this == Week) {
            day.monday()
        } else {
            day.withDayOfMonth(1).minusMonths((day.monthValue - 1) % months)
        }

    fun move(
        start: LocalDate,
        offset: Int,
    ): LocalDate =
        if (this == Week) {
            start.plusWeeks(offset.toLong())
        } else {
            start.plusMonths(offset * months)
        }
}

internal data class Totals(
    val sessions: Int = 0,
    val seconds: Long = 0,
    val sets: Int = 0,
    val reps: Long = 0,
    val load: Long = 0,
    val peak: Double = 0.0,
) {
    val kg get() = load / 100.0

    operator fun plus(other: Totals) =
        Totals(
            sessions + other.sessions,
            seconds + other.seconds,
            sets + other.sets,
            reps + other.reps,
            load + other.load,
            maxOf(peak, other.peak),
        )
}

internal fun List<Totals>.total() = fold(Totals(), Totals::plus)

internal fun dailyTotals(
    history: List<Workout>,
    zone: ZoneId,
    exercise: String = "",
): Map<LocalDate, Totals> = dailyTotals(history, zone, exercise, Long.MIN_VALUE..Long.MAX_VALUE) {}

internal fun dailyTotals(
    history: List<Workout>,
    zone: ZoneId,
    exercise: String,
    starts: LongRange,
    checkActive: () -> Unit,
): Map<LocalDate, Totals> {
    val days = mutableMapOf<LocalDate, Totals>()
    for (session in history) {
        val startedAt = session.startedAt
        val finishedAt = session.finishedAt
        checkActive()
        if (startedAt == null || startedAt !in starts || finishedAt == null) continue
        val totals = session.totalsFor(exercise, finishedAt - startedAt, checkActive)
        if (totals != null) {
            val day = Instant.ofEpochMilli(startedAt).atZone(zone).toLocalDate()
            days[day] = days.getOrDefault(day, Totals()) + totals
        }
    }
    return days
}

private fun Workout.totalsFor(
    exercise: String,
    duration: Long,
    checkActive: () -> Unit,
): Totals? {
    var count = 0
    var totalReps = 0L
    var load = 0L
    var peak = 0.0
    for (lift in lifts) {
        checkActive()
        if (exercise.isNotEmpty() && lift.exerciseId != exercise) continue
        for (entry in lift.sets) {
            checkActive()
            if (!entry.done) continue
            count++
            totalReps += entry.reps
            load += (entry.kg * WEIGHT_SCALE).roundToLong() * entry.reps
            peak = maxOf(peak, entry.kg)
        }
    }

    return if (count ==
        0
    ) {
        null
    } else {
        Totals(1, duration.coerceAtLeast(0) / MILLIS_PER_SECOND, count, totalReps, load, peak)
    }
}

internal fun Map<LocalDate, Totals>.series(
    first: LocalDate,
    next: LocalDate,
) = List((next.toEpochDay() - first.toEpochDay()).toInt()) { get(first.plusDays(it.toLong())) ?: Totals() }
