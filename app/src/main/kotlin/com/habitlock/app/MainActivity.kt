package com.habitlock.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.habitlock.app.account.SyncWorker
import com.habitlock.app.ui.App
import com.habitlock.app.ui.HabitlockTheme
import com.habitlock.app.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) open(intent)
        setContent { HabitlockTheme { App(vm) } }
    }

    override fun onStart() {
        super.onStart()
        // Brings in what changed on other devices.
        SyncWorker.soon(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        intent.getStringExtra(EXTRA_HABIT)?.let(vm::openHabit)
        // Coming back from the recent apps repeats the old intent, which should not start another habit.
        val again = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent.getBooleanExtra(EXTRA_NEW, false) && !again) vm.newHabitWhenReady()
    }

    companion object {
        const val EXTRA_HABIT = "habit"
        const val EXTRA_NEW = "new"
    }
}
