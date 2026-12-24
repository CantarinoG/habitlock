package com.habitlock.app.reminders

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.habitlock.app.MainActivity
import com.habitlock.app.R
import com.habitlock.app.data.Snapshot
import com.habitlock.app.ui.hm
import com.habitlock.app.ui.tint
import androidx.compose.ui.graphics.toArgb
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Reminder
import com.habitlock.core.schedule.Occurrence

object Notifications {
    const val REMINDERS = "reminders"
    const val ALARMS = "alarms"
    const val BLOCK = "block"
    const val ALARM_ID = 1
    const val BLOCK_ID = 2

    fun createChannels(context: Context) {
        fun channel(id: String, name: String, importance: Int, silent: Boolean = false) =
            NotificationChannel(id, name, importance).apply { if (silent) { setSound(null, null); enableVibration(false) } }
        manager(context).createNotificationChannels(
            listOf(
                channel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH),
                // The service plays the sound itself, on the alarm volume.
                channel(ALARMS, "Alarms", NotificationManager.IMPORTANCE_HIGH, silent = true),
                // Makes a sound but does not pop up, since the block itself is already on screen.
                channel(BLOCK, "Phone block", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun openHabit(context: Context, habitId: String): PendingIntent = PendingIntent.getActivity(
        context, habitId.hashCode(),
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_HABIT, habitId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun fail(context: Context, o: Occurrence): PendingIntent = PendingIntent.getBroadcast(
        context, o.habit.id.hashCode(),
        Intent(context, WakeReceiver::class.java).setAction(WakeReceiver.ACTION_FAIL)
            .putExtra(WakeReceiver.EXTRA_HABIT, o.habit.id).putExtra(WakeReceiver.EXTRA_DATE, o.date.toString()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun deadline(habit: Habit) = habit.failAt?.let { "Complete it by ${hm(it)} or it fails." }

    fun remind(context: Context, data: Snapshot, o: Occurrence) {
        val kind = data.kindOf(o.habit)
        val app = LinkedApp.name(context, o.habit.openApp)
        val notification = NotificationCompat.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(tint(kind?.color).toArgb())
            .setContentTitle(o.habit.title)
            .setContentText(app?.let { "Tap to open $it and complete this." } ?: deadline(o.habit) ?: o.habit.description.ifEmpty { "It is time." })
            .setSubText(kind?.name)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(if (app != null) LinkedApp.pending(context, o) else openHabit(context, o.habit.id))
            .setAutoCancel(true)
            .addAction(0, if (app != null) "Details" else "Open", openHabit(context, o.habit.id))
            // Giving up from here would lift the block.
            .apply { if (Reminder.Block !in o.habit.reminders) addAction(0, "Mark failed", fail(context, o)) }
            .build()
        manager(context).notify(o.habit.id, 0, notification)
    }

    /** The verdict on a photo that had been waiting for a connection. */
    fun photoResult(context: Context, habit: Habit, title: String, note: String) {
        val notification = NotificationCompat.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(note)
            .setContentIntent(openHabit(context, habit.id))
            .setAutoCancel(true)
            .build()
        manager(context).notify("photo:${habit.id}", 0, notification)
    }

    fun cancel(context: Context, habitId: String) = manager(context).cancel(habitId, 0)

    fun alarm(context: Context, title: String, open: PendingIntent): Notification = NotificationCompat.Builder(context, ALARMS)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(title)
        .setContentText("Alarm")
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setOngoing(true)
        .setContentIntent(open)
        .setFullScreenIntent(open, true)
        .build()

    fun block(context: Context, text: String): Notification = NotificationCompat.Builder(context, BLOCK)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Phone blocked")
        .setContentText(text)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .build()
}
