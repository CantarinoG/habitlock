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
import com.habitlock.core.schedule.Schedule
import com.habitlock.core.sync.SupabaseAuth
import com.habitlock.core.sync.SupabaseRemote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

private val Context.dataStore by preferencesDataStore("settings")

/** Wires the app together by hand. */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = HttpUrlConnectionTransport()

    val settings = SettingsRepository(context.dataStore, AndroidKeystoreCipher())
    val habits = HabitRepository(Room.databaseBuilder(context, AppDatabase::class.java, "habitlock.db").build(), settings)
    val account = Account(
        settings, habits,
        SupabaseAuth(http, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY),
        remote = { token -> SupabaseRemote(http, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, token) },
    )

    /** Read fresh each time, so travelling to another time zone just works. */
    val schedule get() = Schedule()

    fun start() {
        SyncWorker.periodically(context)
        scope.launch { habits.unsynced.distinctUntilChanged().filter { it > 0 }.collect { SyncWorker.soon(context) } }
    }
}
