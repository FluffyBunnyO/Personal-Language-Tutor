package app.profe.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class Streak(val current: Int, val longest: Int, val doneToday: Boolean)

object Stats {
    fun localDate(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    fun minutesByDay(lessons: List<LessonRecord>, zone: ZoneId): Map<LocalDate, Int> =
        lessons.filter { it.status == LessonStatus.COMPLETED }
            .groupBy { localDate(it.startedAt, zone) }
            .mapValues { (_, l) -> l.sumOf { it.minutes } }

    /** A day counts toward the streak when at least one lesson was completed. */
    fun streak(lessons: List<LessonRecord>, today: LocalDate, zone: ZoneId): Streak {
        val days = minutesByDay(lessons, zone).keys
        val doneToday = today in days
        var cursor = if (doneToday) today else today.minusDays(1)
        var current = 0
        while (cursor in days) { current++; cursor = cursor.minusDays(1) }

        var longest = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in days.sorted()) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            longest = maxOf(longest, run)
            prev = d
        }
        return Streak(current, maxOf(longest, current), doneToday)
    }

    /** Minutes per week (weeks start Monday), oldest first, [weeks] entries ending with the current week. */
    fun weeklyMinutes(lessons: List<LessonRecord>, today: LocalDate, zone: ZoneId, weeks: Int): List<Pair<LocalDate, Int>> {
        val byDay = minutesByDay(lessons, zone)
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (weeks - 1 downTo 0).map { w ->
            val start = thisMonday.minusWeeks(w.toLong())
            start to (0L..6L).sumOf { byDay[start.plusDays(it)] ?: 0 }
        }
    }

    fun costThisMonth(lessons: List<LessonRecord>, today: LocalDate, zone: ZoneId): Double =
        lessons.filter { localDate(it.startedAt, zone).let { d -> d.year == today.year && d.month == today.month } }
            .sumOf { it.costUsd }

    private val levelOrder = listOf("A1", "A1+", "A2", "A2+", "B1", "B1+", "B2", "B2+", "C1", "C2")

    /** Numeric value for charting a CEFR level (A1 = 1 ... C2 = 10). Null if unknown. */
    fun levelValue(level: String): Int? = levelOrder.indexOf(level.trim().uppercase()).takeIf { it >= 0 }?.plus(1)
    val levels: List<String> get() = levelOrder
}
