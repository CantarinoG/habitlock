package com.habitlock.app.block

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import com.habitlock.app.container
import com.habitlock.app.data.AppSettings
import com.habitlock.app.data.Snapshot
import com.habitlock.app.photo.CaptureActivity
import com.habitlock.app.reminders.AlarmService
import com.habitlock.app.reminders.LinkedApp
import com.habitlock.app.reminders.Notifications
import com.habitlock.app.ui.defaultEssentialApps
import com.habitlock.core.model.Proof
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Occurrence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Keeps the block screen up while a habit demands it. Twice a second it works out what should be
 * on screen: the full block, a small pill while an essential app is open, or nothing during a
 * call or while taking the photo.
 */
class BlockService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val snapshot = MutableStateFlow<Snapshot?>(null)
    private val settings = MutableStateFlow<AppSettings?>(null)
    private val detector by lazy { ForegroundAppDetector(this) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private lateinit var overlay: BlockOverlay

    /** An essential app the user opened from the block. */
    private class Pass(val packageName: String, val since: Long, val enforced: Boolean)

    private var pass: Pass? = null
    private var allowed: Set<String> = emptySet()
    private var standAsideUntil = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        overlay = BlockOverlay(
            this,
            onComplete = ::complete,
            onFail = { o -> scope.launch { container.habits.setStatus(o.habit.id, o.date, Status.Failed) } },
            onClose = { o ->
                AlarmService.silence(this)
                scope.launch { container.settings.closeBlock(o) }
            },
            onOpenApp = ::open,
            onReturn = { pass = null },
            onSilence = { AlarmService.silence(this) },
        )
        foreground("Complete your habit to unlock it.")
        scope.launch { container.habits.data.collect { snapshot.value = it } }
        scope.launch { container.settings.settings.collect { settings.value = it } }
        scope.launch {
            snapshot.first { it != null }
            settings.first { it != null }
            while (tick()) delay(500)
            stopSelf()
        }
    }

    // If Android kills the service it brings it back, and the first tick decides whether it is still needed.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun foreground(text: String) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifications.BLOCK_ID, Notifications.block(this, text), type)
    }

    /** False once there is nothing left to block for. */
    private fun tick(): Boolean {
        val data = snapshot.value ?: return true
        val now = System.currentTimeMillis()
        val set = settings.value ?: return true
        val current = container.schedule.blocking(data.habits, data.entries, now).firstOrNull { !set.isClosed(it) }
        if (current == null && BlockState.capturing.value) {
            // The photo is being judged, and a rejection needs the block again right away.
            overlay.hide()
            return true
        }
        if (current == null || !Settings.canDrawOverlays(this)) {
            overlay.hide()
            return false
        }
        val inCall = audio.mode in CALL_MODES
        when {
            BlockState.capturing.value || inCall || SystemClock.elapsedRealtime() < standAsideUntil -> overlay.hide()
            pass?.let(::stillAllowed) == true -> overlay.showPill()
            else -> {
                pass = null
                overlay.showFull(BlockOverlay.Ui(current, data.kindOf(current.habit), test = set.testMode, ringing = AlarmService.ringing.value.isNotEmpty()))
            }
        }
        return true
    }

    private fun stillAllowed(p: Pass): Boolean {
        val waited = System.currentTimeMillis() - p.since
        if (!p.enforced) return waited < UNENFORCED_MS
        val front = detector.latestSince(p.since) ?: return waited < OPEN_TIMEOUT_MS
        return front.packageName in allowed || front.packageName in SYSTEM_PACKAGES
    }

    private fun open(packageName: String) {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return
        scope.launch {
            allowed = essentialApps(this@BlockService)
            pass = Pass(packageName, System.currentTimeMillis(), enforced = detector.hasAccess())
            overlay.showPill()
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun complete(o: Occurrence) {
        when {
            o.habit.proof == Proof.Photo -> {
                // Give the camera a moment to open. If it never does, the block comes back.
                standAsideUntil = SystemClock.elapsedRealtime() + CAMERA_OPEN_MS
                CaptureActivity.open(this, o.habit.id, o.date)
            }
            o.habit.openApp?.let { LinkedApp.open(this, o.habit.id, o.date, it) } == true -> Unit
            else -> scope.launch { container.habits.setStatus(o.habit.id, o.date, Status.Done) }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        overlay.hide()
        super.onDestroy()
    }

    companion object {
        private const val CAMERA_OPEN_MS = 3_000L
        private const val OPEN_TIMEOUT_MS = 6_000L

        /** Without usage access nobody can tell which app is open, so the pass simply runs out. */
        private const val UNENFORCED_MS = 60_000L
        private val CALL_MODES = setOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)
        private val SYSTEM_PACKAGES = setOf("com.android.systemui", "com.android.incallui", "com.android.server.telecom")

        /** False if Android would not let the block start yet. Without the overlay permission there is nothing to start. */
        fun start(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return true
            return try {
                context.startForegroundService(Intent(context, BlockService::class.java))
                true
            } catch (e: IllegalStateException) {
                Log.w("Habitlock", "Could not start the block", e)
                false
            }
        }

        suspend fun essentialApps(context: Context): Set<String> =
            context.container.settings.settings.first().allowedApps ?: defaultEssentialApps(context)
    }
}
