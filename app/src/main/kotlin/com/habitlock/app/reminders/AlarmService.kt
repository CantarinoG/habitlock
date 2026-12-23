package com.habitlock.app.reminders

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import com.habitlock.app.data.Snapshot
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Occurrence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Plays the alarm sound until it is silenced, and shows [AlarmActivity] over the lock screen. */
class AlarmService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        // Always enter the foreground first: Android insists on it even when there is nothing left to ring for.
        ServiceCompat.startForeground(this, Notifications.ALARM_ID, Notifications.alarm(this, ringing.value.firstOrNull()?.habit?.title ?: "Alarm", pending), type)
        if (ringing.value.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // With permission to draw over other apps, the alarm can open even while the phone is in use.
        if (Settings.canDrawOverlays(this)) runCatching { startActivity(open) }
        if (player == null) startSound()
        return START_NOT_STICKY
    }

    private fun startSound() {
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "habitlock:alarm").apply { acquire(MAX_RING_MS) }
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val sounds = listOfNotNull(
            RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        )
        player = sounds.firstNotNullOfOrNull { uri ->
            val candidate = MediaPlayer()
            try {
                candidate.apply { setAudioAttributes(attributes); setDataSource(this@AlarmService, uri); isLooping = true; prepare(); start() }
            } catch (e: Exception) {
                Log.w("Habitlock", "Cannot play $uri", e)
                candidate.release()
                null
            }
        }
        val pattern = VibrationEffect.createWaveform(longArrayOf(0, 700, 900), 0)
        val vibrator = getSystemService(Vibrator::class.java)
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(pattern, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        else @Suppress("DEPRECATION") vibrator.vibrate(pattern, attributes)
        scope.launch { delay(MAX_RING_MS); silence(this@AlarmService) }
    }

    override fun onDestroy() {
        scope.cancel()
        player?.run { runCatching { stop() }; release() }
        getSystemService(Vibrator::class.java).cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        private const val MAX_RING_MS = 30 * 60_000L

        /** What is ringing right now, the first on screen. */
        val ringing = MutableStateFlow<List<Occurrence>>(emptyList())

        /** False if Android would not let the alarm start. */
        fun ring(context: Context, o: Occurrence): Boolean {
            ringing.update { list -> list.filter { it.habit.id != o.habit.id } + o }
            return try {
                context.startForegroundService(Intent(context, AlarmService::class.java))
                true
            } catch (e: IllegalStateException) {
                Log.w("Habitlock", "Could not start the alarm", e)
                ringing.value = emptyList()
                false
            }
        }

        fun silence(context: Context) {
            ringing.value = emptyList()
            context.stopService(Intent(context, AlarmService::class.java))
        }

        fun stopIfResolved(context: Context, data: Snapshot, today: LocalDate) {
            if (ringing.value.isEmpty()) return
            ringing.update { list ->
                list.filter { o ->
                    o.date == today && data.habit(o.habit.id) != null && (data.entry(o.habit.id, today)?.status ?: Status.Open) == Status.Open
                }
            }
            if (ringing.value.isEmpty()) silence(context)
        }
    }
}
