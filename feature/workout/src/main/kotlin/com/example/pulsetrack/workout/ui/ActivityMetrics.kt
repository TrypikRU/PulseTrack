package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToLong

internal val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))
internal fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

internal enum class PeriodUnit(val label: String, val months: Long) {
    Week("Неделя", 0), Month("Месяц", 1), Quarter("Квартал", 3), Year("Год", 12);

    fun first(day: LocalDate): LocalDate = if (this == Week) day.monday()
        else day.withDayOfMonth(1).minusMonths((day.monthValue - 1) % months)

    fun move(start: LocalDate, offset: Int): LocalDate = if (this == Week) start.plusWeeks(offset.toLong())
        else start.plusMonths(offset * months)
}

internal data class Totals(
    val sessions: Int = 0, val seconds: Long = 0, val sets: Int = 0,
    val reps: Long = 0, val load: Long = 0, val peak: Double = 0.0,
) {
    val kg get() = load / 100.0
    operator fun plus(other: Totals) = Totals(sessions + other.sessions, seconds + other.seconds,
        sets + other.sets, reps + other.reps, load + other.load, maxOf(peak, other.peak))
}

internal fun List<Totals>.total() = fold(Totals(), Totals::plus)

internal fun dailyTotals(history: List<Workout>, zone: ZoneId, exercise: String = ""): Map<LocalDate, Totals> =
    dailyTotals(history, zone, exercise, Long.MIN_VALUE..Long.MAX_VALUE) {}

internal fun dailyTotals(
    history: List<Workout>, zone: ZoneId, exercise: String, starts: LongRange, checkActive: () -> Unit,
): Map<LocalDate, Totals> {
    val days = mutableMapOf<LocalDate, Totals>()
    for ((_, _, lifts, startedAt, finishedAt) in history) {
        checkActive()
        if (startedAt == null || startedAt !in starts || finishedAt == null) continue
        val day = Instant.ofEpochMilli(startedAt).atZone(zone).toLocalDate()
        var count = 0
        var totalReps = 0L
        var load = 0L
        var peak = 0.0
        for ((_, exerciseId, _, sets) in lifts) {
            checkActive()
            if (exercise.isNotEmpty() && exerciseId != exercise) continue
            for ((_, reps, kg, done) in sets) {
                checkActive()
                if (!done) continue
                count++
                totalReps += reps
                load += (kg * 100).roundToLong() * reps
                peak = maxOf(peak, kg)
            }
        }
        if (count > 0) days[day] = days.getOrDefault(day, Totals()) +
            Totals(1, (finishedAt - startedAt).coerceAtLeast(0) / 1000, count, totalReps, load, peak)
    }
    return days
}

internal fun Map<LocalDate, Totals>.series(first: LocalDate, next: LocalDate) =
    List((next.toEpochDay() - first.toEpochDay()).toInt()) { get(first.plusDays(it.toLong())) ?: Totals() }

