package com.habitlock.app.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.habitlock.app.data.Snapshot
import com.habitlock.app.reminders.WakeReceiver
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Occurrence
import com.habitlock.core.schedule.Schedule
import kotlinx.coroutines.flow.MutableStateFlow

object Widgets {
    /** The time the widgets show things for. A widget cannot follow the clock by itself. */
    val now = MutableStateFlow(System.currentTimeMillis())

    /** Redraws every widget and sets the time for the next redraw. */
    suspend fun refresh(context: Context, data: Snapshot, schedule: Schedule) {
        val time = System.currentTimeMillis()
        now.value = time
        val manager = GlanceAppWidgetManager(context)
        val placed = manager.getGlanceIds(TodayWidget::class.java) + manager.getGlanceIds(StatsWidget::class.java)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val wake = PendingIntent.getBroadcast(
            context, 1, Intent(context, WakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (placed.isEmpty()) return alarms.cancel(wake)
        // Not a waking alarm: nobody sees a widget while the phone sleeps, and it goes off as soon as it wakes.
        val next = nextRedraw(data, schedule, time)
        try {
            alarms.setExact(AlarmManager.RTC, next, wake)
        } catch (e: SecurityException) {
            // Can be up to an hour late.
            alarms.set(AlarmManager.RTC, next, wake)
        }
        TodayWidget().updateAll(context)
        StatsWidget().updateAll(context)
    }
}

/** When a widget next looks different by itself: a habit becomes due, or a new day starts. */
fun nextRedraw(data: Snapshot, schedule: Schedule, now: Long): Long {
    val today = schedule.dateOf(now)
    val due = schedule.occurrences(data.habits, data.entries, today).filter { it.status == Status.Open }.map { schedule.millis(today, it.habit.time) }
    return (due + schedule.millis(today.plusDays(1), 0)).filter { it > now }.min()
}

/** The next habit, and the rest of the day with open habits first. */
class Day(all: List<Occurrence>) {
    val next = all.firstOrNull { it.status == Status.Open }
    val rest = (all - setOfNotNull(next)).sortedBy { it.status != Status.Open }
    val done = all.count { it.status == Status.Done }
    val total = all.size
}
