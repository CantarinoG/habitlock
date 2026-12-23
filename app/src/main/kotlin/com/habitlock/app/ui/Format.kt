package com.habitlock.app.ui

import com.habitlock.core.model.Habit
import com.habitlock.core.model.Reminder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val longDate = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)
private val shortDate = DateTimeFormatter.ofPattern("EEE, MMMM d", Locale.ENGLISH)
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

fun reminderText(h: Habit): String = when (h.reminder) {
    Reminder.Notify -> "Notification at ${hm(h.remindAt)}"
    Reminder.Alarm -> "Alarm at ${hm(h.remindAt)}"
    Reminder.Repeat -> "Alarm at ${hm(h.remindAt)}, again every ${h.everyMinutes} min"
    Reminder.Block -> "Phone blocks at ${hm(h.remindAt)}"
}
