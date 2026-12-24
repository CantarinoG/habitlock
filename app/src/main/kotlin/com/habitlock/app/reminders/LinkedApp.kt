package com.habitlock.app.reminders

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.habitlock.app.MainActivity
import com.habitlock.app.container
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Occurrence
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Habits that are completed by opening another app, such as a meditation timer. */
object LinkedApp {
    /** Null if the app is not on this phone, which can happen when the habit was made on another one. */
    fun name(context: Context, packageName: String?): String? {
        if (packageName == null || context.packageManager.getLaunchIntentForPackage(packageName) == null) return null
        return runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(packageName, 0)).toString() } }.getOrNull()
    }

    /** Opens the app and completes the habit, unless that day already has a result. False if the app is gone. */
    fun open(context: Context, habitId: String, date: LocalDate, packageName: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val container = context.container
        container.scope.launch {
            if ((container.habits.snapshot().entry(habitId, date)?.status ?: Status.Open) == Status.Open) {
                container.habits.setStatus(habitId, date, Status.Done)
            }
        }
        return true
    }

    fun intent(context: Context, habitId: String, date: LocalDate, packageName: String?): Intent =
        Intent(context, OpenAppActivity::class.java).putExtra("habit", habitId).putExtra("date", date.toString()).putExtra("app", packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun pending(context: Context, o: Occurrence): PendingIntent = PendingIntent.getActivity(
        context, o.habit.id.hashCode(),
        intent(context, o.habit.id, o.date, o.habit.openApp),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Shows nothing itself. Android only lets a notification open another app by going through an activity. */
class OpenAppActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val habit = intent.getStringExtra("habit")
        val app = intent.getStringExtra("app")
        if (habit != null && app != null && !LinkedApp.open(this, habit, LocalDate.parse(intent.getStringExtra("date")), app)) {
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_HABIT, habit))
        }
        finish()
    }
}
