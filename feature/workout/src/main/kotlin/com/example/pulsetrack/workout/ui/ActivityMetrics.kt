package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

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

internal fun dailyTotals(history: List<Workout>, zone: ZoneId, exercise: String = ""): Map<LocalDate, Totals> {
    val days = mutableMapOf<LocalDate, Totals>()
    for (workout in history) {
        val start = workout.startedAt ?: continue
        val end = workout.finishedAt ?: continue
        val day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        var count = 0
        var reps = 0L
        var load = 0L
        var peak = 0.0
        for (lift in workout.lifts) {
            if (exercise.isNotEmpty() && lift.exerciseId != exercise) continue
            for (set in lift.sets) if (set.done) {
                count++
                reps += set.reps
                load += Math.round(set.kg * 100) * set.reps
                peak = maxOf(peak, set.kg)
            }
        }
        if (count > 0) days[day] = days.getOrDefault(day, Totals()) +
            Totals(1, (end - start).coerceAtLeast(0) / 1000, count, reps, load, peak)
    }
    return days
}

internal fun Map<LocalDate, Totals>.series(first: LocalDate, next: LocalDate) =
    List((next.toEpochDay() - first.toEpochDay()).toInt()) { get(first.plusDays(it.toLong())) ?: Totals() }

