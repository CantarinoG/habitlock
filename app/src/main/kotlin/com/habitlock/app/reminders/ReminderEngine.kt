package com.habitlock.app.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.habitlock.app.block.BlockService
import com.habitlock.app.data.HabitRepository
import com.habitlock.app.data.SettingsRepository
import com.habitlock.app.widgets.Widgets
import com.habitlock.core.model.Entry
import com.habitlock.core.model.Reminder
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Schedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Brings the phone in line with the schedule: records failures, sets off reminders, starts or
 * lifts the block, and sets a single alarm for the next moment anything changes. It holds no
 * state of its own, so calling [refresh] at any time, any number of times, is safe.
 */
class ReminderEngine(private val context: Context, private val habits: HabitRepository, private val settings: SettingsRepository, private val schedule: () -> Schedule) {
    private val lock = Mutex()
    private val alarms = context.getSystemService(AlarmManager::class.java)

    suspend fun refresh() {
        lock.withLock { apply() }
        // Reminders come first, and never fail because of a widget.
        try {
            Widgets.refresh(context, habits.snapshot(), schedule())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Habitlock", "Could not redraw the widgets", e)
        }
    }

    private suspend fun apply() {
        val s = schedule()
        val now = System.currentTimeMillis()
        val overdue = habits.snapshot().let { s.overdue(it.habits, it.entries, now) }
        if (overdue.isNotEmpty()) habits.addOverdue(overdue)

        val data = habits.snapshot()
        var retry = false
        val fired = habits.fired()
        for (o in s.due(data.habits, data.entries, fired, now)) {
            val id = Entry.idFor(o.habit.id, o.date)
            val kinds = o.habit.reminders
            val first = id !in fired
            // A phone that was off all morning should not suddenly ring for the 6 o'clock alarm.
            val late = now - s.millis(o.date, o.habit.remindAt) > LATE_MS
            val alarm = Reminder.Repeat in kinds || Reminder.Alarm in kinds
            val rings = Reminder.Repeat in kinds || (Reminder.Alarm in kinds && !late)
            val rang = rings && AlarmService.ring(context, o)
            if ((first && Reminder.Notify in kinds) || (alarm && !rang)) Notifications.remind(context, data, o)
            habits.markFired(id, now)
        }

        val today = s.dateOf(now)
        for (h in data.habits) {
            if (data.entry(h.id, today)?.status?.let { it != Status.Open } == true) Notifications.cancel(context, h.id)
        }
        AlarmService.stopIfResolved(context, data, today)
        val blocks = settings.settings.first().let { set -> s.blocking(data.habits, data.entries, now).filterNot(set::isClosed) }
        if (blocks.isNotEmpty() && !BlockService.start(context)) retry = true

        val next = if (retry) now + RETRY_MS else s.nextWake(data.habits, data.entries, habits.fired(), now)
        setWake(next)
    }

    private fun setWake(at: Long?) {
        val wake = PendingIntent.getBroadcast(
            context, 0, Intent(context, WakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) return alarms.cancel(wake)
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wake)
        } catch (e: SecurityException) {
            Log.w("Habitlock", "Exact alarms are not allowed, reminders may be late", e)
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wake)
        }
    }

    private companion object {
        const val LATE_MS = 30 * 60_000L
        const val RETRY_MS = 3_000L
    }
}
