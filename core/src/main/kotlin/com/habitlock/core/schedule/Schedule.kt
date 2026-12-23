package com.habitlock.core.schedule

import com.habitlock.core.model.Entry
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Reminder
import com.habitlock.core.model.Status
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One habit on one day. */
data class Occurrence(val habit: Habit, val date: LocalDate, val status: Status)

/** Last time a reminder went off, by [Entry.idFor]. Kept per device and never synced. */
typealias Fired = Map<String, Long>

/** All the rules about what is due when. Pure: the caller supplies the clock. */
class Schedule(private val zone: ZoneId = ZoneId.systemDefault()) {
    fun millis(date: LocalDate, minutes: Int): Long =
        date.atTime(minutes / 60, minutes % 60).atZone(zone).toInstant().toEpochMilli()

    fun dateOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    fun isScheduled(habit: Habit, date: LocalDate) =
        !habit.deleted && habit.repeatsOn(date) && date >= LocalDate.parse(habit.startDate) && date >= dateOf(habit.activeFrom)

    /**
     * What to show for [date]: a stored result always shows, even if the schedule changed since.
     * Days with no result only show while the habit is scheduled on them.
     */
    fun occurrences(habits: List<Habit>, entries: Map<String, Entry>, date: LocalDate): List<Occurrence> =
        habits.filter { !it.deleted }.mapNotNull { h ->
            val entry = entries[Entry.idFor(h.id, date)]
            when {
                entry != null && entry.status != Status.Open -> Occurrence(h, date, entry.status)
                isScheduled(h, date) -> Occurrence(h, date, Status.Open)
                else -> null
            }
        }.sortedWith(compareBy({ it.habit.time }, { it.habit.title }))

    /** Results to record for every fail time that has passed with the habit still open. */
    fun overdue(habits: List<Habit>, entries: Map<String, Entry>, now: Long): List<Entry> = habits.flatMap { h ->
        val failAt = h.failAt ?: return@flatMap emptyList()
        val today = dateOf(now)
        val first = maxOf(dateOf(h.activeFrom), today.minusDays(MAX_LOOKBACK_DAYS))
        generateSequence(first) { it.plusDays(1) }.takeWhile { it <= today }.mapNotNull { date ->
            val at = millis(date, failAt)
            val entry = entries[Entry.idFor(h.id, date)]
            // Reopening after the fail time is a deliberate second chance, so it is left open.
            val open = entry == null || (entry.status == Status.Open && entry.updatedAt < at)
            if (open && isScheduled(h, date) && at > h.activeFrom && at <= now) {
                Entry.of(h.id, date, Status.Failed, at, auto = true)
            } else null
        }.toList()
    }

    /** Open occurrences whose reminder should go off now. Blocks are not here, see [blocking]. */
    fun due(habits: List<Habit>, entries: Map<String, Entry>, fired: Fired, now: Long): List<Occurrence> =
        occurrences(habits, entries, dateOf(now)).filter { o ->
            val h = o.habit
            if (h.reminders == setOf(Reminder.Block) || !canRemind(o, now)) return@filter false
            val last = fired[Entry.idFor(h.id, o.date)]
            last == null || (Reminder.Repeat in h.reminders && now >= last + h.everyMinutes.coerceAtLeast(1) * MINUTE)
        }

    /** Habits that should be blocking the phone right now, the earliest first. */
    fun blocking(habits: List<Habit>, entries: Map<String, Entry>, now: Long): List<Occurrence> =
        occurrences(habits, entries, dateOf(now))
            .filter { Reminder.Block in it.habit.reminders && canRemind(it, now) }
            .sortedBy { it.habit.remindAt }

    private fun canRemind(o: Occurrence, now: Long): Boolean {
        val at = millis(o.date, o.habit.remindAt)
        return o.status == Status.Open && at <= now && at > o.habit.activeFrom && !failTimePassed(o.habit, o.date, now)
    }

    fun failTimePassed(habit: Habit, date: LocalDate, now: Long) = habit.failAt?.let { millis(date, it) <= now } ?: false

    /** When this habit next calls for attention: [now] while it is already ringing or blocking, null if never. */
    fun nextReminder(habit: Habit, entries: Map<String, Entry>, now: Long): Long? {
        val today = dateOf(now)
        val first = maxOf(today, LocalDate.parse(habit.startDate), dateOf(habit.activeFrom))
        for (offset in 0L..14L) {
            val o = occurrences(listOf(habit), entries, first.plusDays(offset)).firstOrNull()?.takeIf { it.status == Status.Open } ?: continue
            val insists = Reminder.Repeat in habit.reminders || Reminder.Block in habit.reminders
            if (o.date == today && insists && canRemind(o, now)) return now
            millis(o.date, habit.remindAt).takeIf { it > now && it > habit.activeFrom }?.let { return it }
        }
        return null
    }

    /** The next instant at which anything happens (a reminder, a repeat, a fail time, midnight during a block). */
    fun nextWake(habits: List<Habit>, entries: Map<String, Entry>, fired: Fired, now: Long): Long? {
        val today = dateOf(now)
        val times = mutableListOf<Long>()
        for (offset in 0L..7L) {
            for (o in occurrences(habits, entries, today.plusDays(offset))) {
                if (o.status != Status.Open) continue
                val h = o.habit
                val remind = millis(o.date, h.remindAt)
                if (remind > h.activeFrom) times += remind
                h.failAt?.let { times += millis(o.date, it) }
                val last = fired[Entry.idFor(h.id, o.date)]
                if (Reminder.Repeat in h.reminders && last != null && !failTimePassed(h, o.date, now)) {
                    val next = last + h.everyMinutes.coerceAtLeast(1) * MINUTE
                    if (dateOf(next) == o.date) times += next
                }
            }
            if (offset == 0L && blocking(habits, entries, now).isNotEmpty()) times += millis(today.plusDays(1), 0)
            times.filter { it > now }.minOrNull()?.let { return it }
        }
        return null
    }

    companion object {
        const val MINUTE = 60_000L
        private const val MAX_LOOKBACK_DAYS = 90L
    }
}
