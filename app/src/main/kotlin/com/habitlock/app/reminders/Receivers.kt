package com.habitlock.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.habitlock.app.container
import com.habitlock.core.model.Status
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun BroadcastReceiver.work(context: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    context.container.scope.launch {
        try { block() } finally { pending.finish() }
    }
}

/** The next scheduled moment has come. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = work(context) {
        if (intent.action == ACTION_FAIL) {
            val habit = intent.getStringExtra(EXTRA_HABIT) ?: return@work
            val date = intent.getStringExtra(EXTRA_DATE) ?: return@work
            context.container.habits.setStatus(habit, LocalDate.parse(date), Status.Failed)
            Notifications.cancel(context, habit)
        }
        context.container.reminders.refresh()
    }

    companion object {
        const val ACTION_FAIL = "com.habitlock.app.FAIL"
        const val EXTRA_HABIT = "habit"
        const val EXTRA_DATE = "date"
    }
}

/** Alarms do not survive a reboot, and mean something else once the clock changes. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED ->
                work(context) { context.container.reminders.refresh() }
        }
    }
}
