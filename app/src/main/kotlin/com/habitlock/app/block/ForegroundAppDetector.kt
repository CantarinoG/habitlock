package com.habitlock.app.block

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import android.content.Intent

/** Finds out which app is in front, via Usage Access. */
class ForegroundAppDetector(private val context: Context) {
    data class Sample(val packageName: String, val timeMillis: Long)

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    /** The most recent app that came to the foreground since [sinceMillis], or null if none did. */
    fun latestSince(sinceMillis: Long): Sample? {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = manager.queryEvents(sinceMillis, System.currentTimeMillis())
        val event = UsageEvents.Event()
        var latest: Sample? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                latest = Sample(event.packageName, event.timeStamp)
            }
        }
        return latest
    }

    companion object {
        fun settingsIntent() = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    }
}
