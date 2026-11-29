package app.profe.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.pow

/**
 * Learns when you usually do your Spanish and schedules the daily nudge just before that.
 *
 * Evidence: when lessons start, when you tap a reminder, and when you snooze one (= "later").
 * Recent evidence and evidence from the same kind of day (weekday vs weekend) count more.
 * The reminder goes out [LEAD_MINUTES] before the weighted-median time, kept outside quiet hours.
 * If you still haven't practised, one follow-up nudge comes later the same evening.
 */
object ReminderPlanner {
    const val LEAD_MINUTES = 15
    const val FOLLOW_UP_GAP_MINUTES = 150
    private const val LOOKBACK_DAYS = 42
    private const val HALF_LIFE_DAYS = 14.0
    private const val MIN_EVIDENCE = 2.0
    private const val SNOOZE_MINUTES = 60

    data class Sample(val minuteOfDay: Int, val weight: Double)

    enum class Kind { PRIMARY, FOLLOW_UP }
    data class Plan(val at: ZonedDateTime, val kind: Kind)

    private fun isWeekend(d: LocalDate) = d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY

    fun samplesFor(date: LocalDate, signals: List<ReminderSignal>, zone: ZoneId): List<Sample> {
        val start = date.atStartOfDay(zone)
        return signals.mapNotNull { s ->
            val t = Instant.ofEpochMilli(s.at).atZone(zone)
            val ageDays = (start.toEpochSecond() - t.toEpochSecond()) / 86_400.0
            if (ageDays < -1 || ageDays > LOOKBACK_DAYS) return@mapNotNull null
            val recency = 0.5.pow(ageDays.coerceAtLeast(0.0) / HALF_LIFE_DAYS)
            val dayType = if (isWeekend(t.toLocalDate()) == isWeekend(date)) 1.0 else 0.35
            val minute = t.hour * 60 + t.minute
            when (s.type) {
                SignalType.LESSON_STARTED, SignalType.NOTIFICATION_TAPPED -> Sample(minute, recency * dayType)
                SignalType.SNOOZED -> Sample((minute + SNOOZE_MINUTES).coerceAtMost(24 * 60 - 1), 0.6 * recency * dayType)
                SignalType.DISMISSED -> null
            }
        }
    }

    fun weightedMedian(samples: List<Sample>): Int {
        val sorted = samples.sortedBy { it.minuteOfDay }
        val half = sorted.sumOf { it.weight } / 2
        var acc = 0.0
        for (s in sorted) { acc += s.weight; if (acc >= half) return s.minuteOfDay }
        return sorted.last().minuteOfDay
    }

    /** The primary reminder minute-of-day for [date]. */
    fun primaryMinute(date: LocalDate, settings: Settings, signals: List<ReminderSignal>, zone: ZoneId): Int {
        val samples = samplesFor(date, signals, zone)
        val minute = if (!settings.adaptiveReminders || samples.sumOf { it.weight } < MIN_EVIDENCE) {
            settings.defaultReminderMinute
        } else {
            val m = weightedMedian(samples) - LEAD_MINUTES
            (m / 5) * 5 // round down to 5 minutes
        }
        return clampToAwake(minute, settings)
    }

    /** Keep a minute inside the allowed window [quietEnd, quietStart). Assumes quiet hours span midnight. */
    fun clampToAwake(minute: Int, s: Settings): Int {
        val lo = s.quietEndMinute
        val hi = s.quietStartMinute - 1
        return if (lo <= hi) minute.coerceIn(lo, hi) else minute // unusual config: don't clamp
    }

    /** When should the next reminder fire? Null if reminders are off. */
    fun next(now: ZonedDateTime, state: AppState): Plan? {
        val settings = state.settings
        if (!settings.remindersEnabled) return null
        val zone = now.zone
        val today = now.toLocalDate()
        val doneToday = Stats.streak(state.lessons, today, zone).doneToday

        if (!doneToday) {
            val p = today.atStartOfDay(zone).plusMinutes(primaryMinute(today, settings, state.signals, zone).toLong())
            if (p.isAfter(now.plusMinutes(1))) return Plan(p, Kind.PRIMARY)
            val lastOk = today.atStartOfDay(zone).plusMinutes(settings.quietStartMinute.toLong() - 30)
            val f = minOf(p.plusMinutes(FOLLOW_UP_GAP_MINUTES.toLong()), lastOk)
            if (f.isAfter(now.plusMinutes(1)) && f.isAfter(p.plusMinutes(30))) return Plan(f, Kind.FOLLOW_UP)
        }
        val tomorrow = today.plusDays(1)
        val t = tomorrow.atStartOfDay(zone).plusMinutes(primaryMinute(tomorrow, settings, state.signals, zone).toLong())
        return Plan(t, Kind.PRIMARY)
    }

    /** Human-readable explanation for the Settings screen. */
    fun describe(today: LocalDate, state: AppState, zone: ZoneId): String {
        val s = state.settings
        val samples = samplesFor(today, state.signals, zone)
        val m = primaryMinute(today, s, state.signals, zone)
        val time = "%02d:%02d".format(m / 60, m % 60)
        return when {
            !s.remindersEnabled -> "Reminders are off."
            !s.adaptiveReminders -> "Daily reminder at $time."
            samples.sumOf { it.weight } < MIN_EVIDENCE -> "Using $time until I learn when you usually practise."
            else -> "You usually practise around ${"%02d:%02d".format((m + LEAD_MINUTES) / 60, (m + LEAD_MINUTES) % 60)}, so I'll nudge you at $time."
        }
    }

    fun pruneSignals(signals: List<ReminderSignal>, now: Long): List<ReminderSignal> =
        signals.filter { now - it.at < 90L * 86_400_000L }
}
