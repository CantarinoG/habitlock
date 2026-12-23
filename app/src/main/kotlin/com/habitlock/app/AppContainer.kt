package com.habitlock.app

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.habitlock.app.account.Account
import com.habitlock.app.account.SyncWorker
import com.habitlock.app.data.AndroidKeystoreCipher
import com.habitlock.app.data.AppDatabase
import com.habitlock.app.data.HabitRepository
import com.habitlock.app.data.HttpUrlConnectionTransport
import com.habitlock.app.data.SettingsRepository
import com.habitlock.core.ai.GeminiClient
import com.habitlock.core.ai.PhotoJudge
import com.habitlock.core.schedule.Schedule
import com.habitlock.core.sync.SupabaseAuth
import com.habitlock.core.sync.SupabaseRemote
import com.habitlock.app.photo.PhotoChecks
import com.habitlock.app.reminders.Notifications
import com.habitlock.app.reminders.ReminderEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

private val Context.dataStore by preferencesDataStore("settings")

/** Wires the app together by hand. */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = HttpUrlConnectionTransport()

    val settings = SettingsRepository(context.dataStore, AndroidKeystoreCipher())
    val habits = HabitRepository(Room.databaseBuilder(context, AppDatabase::class.java, "habitlock.db").addMigrations(*AppDatabase.MIGRATIONS).build(), settings)
    val account = Account(
        settings, habits,
        SupabaseAuth(http, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY),
        remote = { token -> SupabaseRemote(http, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, token) },
    )

    /** Read fresh each time, so travelling to another time zone just works. */
    val schedule get() = Schedule()

    val reminders = ReminderEngine(context, habits, settings) { schedule }

    val gemini = GeminiClient(http, BuildConfig.GEMINI_URL)
    val photos = PhotoChecks(context, habits, PhotoJudge(gemini) { settings.geminiConfig() }, { schedule })

    fun start() {
        Notifications.createChannels(context)
        // Any change, from the user or another device, can move what happens next.
        scope.launch { habits.data.distinctUntilChanged().conflate().collect { reminders.refresh() } }
        SyncWorker.periodically(context)
        scope.launch { habits.unsynced.distinctUntilChanged().filter { it > 0 }.collect { SyncWorker.soon(context) } }
    }
}
