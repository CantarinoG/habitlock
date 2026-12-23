package com.habitlock.app.ui

import com.habitlock.core.model.Entry
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Reminder
import com.habitlock.core.schedule.Schedule
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val longDate = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)
private val shortDate = DateTimeFormatter.ofPattern("EEE, MMMM d", Locale.ENGLISH)
private val monthDay = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH)
private val fullDate = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

fun hm(minutes: Int) = "%02d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)
fun LocalDate.long(): String = format(longDate)
fun LocalDate.short(): String = format(shortDate)
fun LocalDate.full(): String = format(fullDate)

/** "in 11 min", "in 2 h 5 min", "now". */
fun untilText(minutes: Int): String = when {
    minutes <= 0 -> "now"
    minutes < 60 -> "in $minutes min"
    minutes % 60 == 0 -> "in ${minutes / 60} h"
    else -> "in ${minutes / 60} h ${minutes % 60} min"
}

fun daysText(days: Int): String = when (days) {
    Habit.ALL_DAYS -> "Every day"
    0b0011111 -> "Weekdays"
    0b1100000 -> "Weekends"
    else -> DAY_NAMES.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
}

/** "Next alarm tomorrow, December 24 at 06:15". */
fun nextText(h: Habit, entries: Map<String, Entry>, schedule: Schedule = Schedule(), now: Long = System.currentTimeMillis()): String {
    val at = schedule.nextReminder(h, entries, now) ?: return "No reminder coming up"
    if (at == now) return if (Reminder.Block in h.reminders) "Blocking now" else "Alarm active now"
    val today = schedule.dateOf(now)
    val date = schedule.dateOf(at)
    val day = when (date) {
        today -> "today, ${date.format(monthDay)}"
        today.plusDays(1) -> "tomorrow, ${date.format(monthDay)}"
        else -> if (date.year == today.year) date.short() else date.full()
    }
    return "Next ${kindsText(h)} $day at ${hm(h.remindAt)}"
}

/** "alarm and phone block" */
private fun kindsText(h: Habit): String {
    val names = h.reminders.sorted().map { when (it) { Reminder.Notify -> "notification"; Reminder.Block -> "phone block"; else -> "alarm" } }
    return if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()
}

fun reminderText(h: Habit): String = kindsText(h).replaceFirstChar(Char::uppercase) + " at ${hm(h.remindAt)}" +
    if (Reminder.Repeat in h.reminders) ", ringing again every ${h.everyMinutes} min" else ""
