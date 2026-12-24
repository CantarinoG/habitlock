package com.habitlock.app.reminders

import android.app.KeyguardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.habitlock.app.container
import com.habitlock.app.photo.CaptureActivity
import com.habitlock.app.ui.*
import com.habitlock.core.model.Proof
import com.habitlock.core.model.Reminder
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Occurrence
import kotlinx.coroutines.launch

/** The full-screen alarm, also over the lock screen. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            HabitlockTheme {
                val ringing by AlarmService.ringing.collectAsState()
                val current = ringing.firstOrNull()
                LaunchedEffect(current == null, unlocking) { if (current == null && unlocking == null) finish() }
                BackHandler { AlarmService.silence(this) }
                (current ?: unlocking)?.let { Content(it) }
            }
        }
    }

    /** The habit whose app opens as soon as the phone is unlocked. */
    private var unlocking by mutableStateOf<Occurrence?>(null)

    private fun openApp(o: Occurrence, app: String) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            LinkedApp.open(this, o.habit.id, o.date, app)
            return
        }
        // Quiet while the user unlocks. If they do not, the habit stays open.
        unlocking = o
        AlarmService.silence(this)
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { LinkedApp.open(this@AlarmActivity, o.habit.id, o.date, app); unlocking = null }
            override fun onDismissCancelled() { unlocking = null }
            override fun onDismissError() { unlocking = null }
        })
    }

    @Composable
    private fun Content(o: Occurrence) {
        val data by container.habits.data.collectAsState(null)
        val kind = data?.kindOf(o.habit)
        val (minutes, today) = rememberNow()
        val scope = rememberCoroutineScope()
        val app = rememberAppName(o.habit.openApp)
        val repeats = Reminder.Repeat in o.habit.reminders
        Column(
            Modifier.fillMaxSize().background(Colors.Black).systemBarsPadding().padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BigClock(minutes, today, Modifier.padding(top = 30.dp))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                TracedDrawing(kind?.icon ?: "Leaf", tint(kind?.color), minOf(maxWidth, maxHeight, 300.dp), stroke = 2.dp)
            }
            Text(kind?.name.orEmpty(), color = tint(kind?.color))
            Title(o.habit.title, 28.sp, align = TextAlign.Center)
            Muted(if (repeats) "Rings every ${o.habit.everyMinutes} min until completed or failed" else "Alarm", Modifier.padding(bottom = 10.dp))
            Btn(completeLabel(o.habit), Modifier.fillMaxWidth(), Tone.Main) {
                if (app != null) openApp(o, o.habit.openApp!!) else scope.launch { complete(o) }
            }
            // With an app to open, stopping the alarm is what opens it.
            if (app == null || repeats) Btn(if (repeats) "Silence for ${o.habit.everyMinutes} min" else "Stop alarm", Modifier.fillMaxWidth()) { AlarmService.silence(this@AlarmActivity) }
            // Giving up here would lift the block.
            if (Reminder.Block !in o.habit.reminders) Btn("Mark failed", Modifier.fillMaxWidth(), Tone.Quiet, danger = true) {
                scope.launch { container.habits.setStatus(o.habit.id, o.date, Status.Failed) }
            }
        }
    }

    private suspend fun complete(o: Occurrence) {
        if (o.habit.proof == Proof.Photo) {
            AlarmService.silence(this)
            CaptureActivity.open(this, o.habit.id, o.date)
        } else {
            container.habits.setStatus(o.habit.id, o.date, Status.Done)
        }
    }
}
