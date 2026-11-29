package app.profe.core

import kotlin.math.max
import kotlin.math.roundToLong

enum class Grade { AGAIN, HARD, GOOD, EASY }

/** A small SM-2 style spaced-repetition scheduler for the vocabulary deck. */
object Srs {
    private const val DAY = 86_400_000L
    private const val MIN = 60_000L

    fun newCardDueAt(now: Long): Long = now + 20 * 60 * MIN // first review roughly the next day

    fun review(s: SrsState, grade: Grade, now: Long): SrsState = when (grade) {
        Grade.AGAIN -> s.copy(
            reps = 0, lapses = s.lapses + 1, ease = max(1.3, s.ease - 0.2),
            intervalDays = 0.0, dueAt = now + 10 * MIN,
        )
        Grade.HARD -> {
            val interval = max(1.0, s.intervalDays * 1.2)
            s.copy(reps = s.reps + 1, ease = max(1.3, s.ease - 0.15), intervalDays = interval, dueAt = now + days(interval))
        }
        Grade.GOOD -> {
            val interval = when (s.reps) { 0 -> 1.0; 1 -> 3.0; else -> max(1.0, s.intervalDays) * s.ease }
            s.copy(reps = s.reps + 1, intervalDays = interval, dueAt = now + days(interval))
        }
        Grade.EASY -> {
            val interval = when (s.reps) { 0 -> 3.0; else -> max(1.0, s.intervalDays) * s.ease * 1.3 }
            s.copy(reps = s.reps + 1, ease = s.ease + 0.15, intervalDays = interval, dueAt = now + days(interval))
        }
    }

    /** A word counts as "learned" once it survived a few reviews with a multi-day interval. */
    fun isLearned(s: SrsState) = s.reps >= 3 && s.intervalDays >= 7

    private fun days(d: Double) = (d * DAY).roundToLong()
}
