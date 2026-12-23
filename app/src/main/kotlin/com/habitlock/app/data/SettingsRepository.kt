package com.habitlock.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.habitlock.core.ai.GeminiConfig
import com.habitlock.core.model.Entry
import com.habitlock.core.schedule.Occurrence
import com.habitlock.core.sync.Session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.IOException

enum class HabitSort { Time, Next, Name }

data class AppSettings(
    val hasApiKey: Boolean = false,
    val geminiModel: String = DEFAULT_MODEL,
    /** Packages that still open while the phone is blocked; null until the user picks some. */
    val allowedApps: Set<String>? = null,
    val lastSyncAt: Long? = null,
    /** Manual setup steps the user confirmed, which Android gives no way to check. */
    val confirmedSteps: Set<String> = emptySet(),
    /** Blocks still appear on time, but each one can be closed. */
    val testMode: Boolean = false,
    /** Entry ids of the blocks closed in test mode. */
    val closedBlocks: Set<String> = emptySet(),
    /** How the list of all habits is laid out. */
    val habitSort: HabitSort = HabitSort.Time,
    val groupHabits: Boolean = false,
) {
    fun isClosed(o: Occurrence) = testMode && Entry.idFor(o.habit.id, o.date) in closedBlocks

    companion object {
        /** Google keeps this alias pointing at its current Flash model, which has a free tier. */
        const val DEFAULT_MODEL = "gemini-flash-latest"
    }
}

/** Settings that stay on this phone. Secrets are encrypted with a key held by the Android Keystore. */
class SettingsRepository(private val store: DataStore<Preferences>, private val cipher: SecretCipher) : HabitRepository.Cursors {
    private val prefs = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    val settings: Flow<AppSettings> = prefs.map { p ->
        AppSettings(
            p[API_KEY] != null, p[MODEL] ?: AppSettings.DEFAULT_MODEL, p[ALLOWED], p[LAST_SYNC], p[STEPS].orEmpty(), p[TEST_MODE] == true, p[CLOSED].orEmpty(),
            HabitSort.entries.firstOrNull { it.name == p[SORT] } ?: HabitSort.Time, p[GROUP] == true,
        )
    }

    /** Null when signed out. */
    val session: Flow<Session?> = prefs.map { p ->
        p[SESSION]?.let { runCatching { Json.decodeFromString<Session>(cipher.decrypt(it)) }.getOrNull() }
    }

    suspend fun setSession(session: Session?) = store.edit {
        if (session == null) it.remove(SESSION)
        else it[SESSION] = cipher.encrypt(Json.encodeToString(Session.serializer(), session))
    }

    /** Blank removes the key. */
    suspend fun setApiKey(key: String) = store.edit {
        if (key.isBlank()) it.remove(API_KEY) else it[API_KEY] = cipher.encrypt(key.trim())
    }

    suspend fun setModel(model: String) = store.edit { it[MODEL] = model }
    suspend fun setAllowedApps(packages: Set<String>) = store.edit { it[ALLOWED] = packages }
    suspend fun setLastSync(at: Long?) = store.edit { if (at == null) it.remove(LAST_SYNC) else it[LAST_SYNC] = at }
    suspend fun confirmStep(step: String) = store.edit { it[STEPS] = it[STEPS].orEmpty() + step }

    suspend fun setHabitSort(sort: HabitSort) = store.edit { it[SORT] = sort.name }
    suspend fun setGroupHabits(on: Boolean) = store.edit { it[GROUP] = on }

    /** Either way it starts clean, so leaving test mode brings back a block that is still due. */
    suspend fun setTestMode(on: Boolean) = store.edit { it[TEST_MODE] = on; it.remove(CLOSED) }

    suspend fun closeBlock(o: Occurrence) = store.edit {
        // Only the same day can still block, so older ones are dropped.
        it[CLOSED] = it[CLOSED].orEmpty().filter { id -> id.endsWith(o.date.toString()) }.toSet() + Entry.idFor(o.habit.id, o.date)
    }

    suspend fun geminiConfig(): GeminiConfig? {
        val p = prefs.first()
        val key = p[API_KEY]?.let { runCatching { cipher.decrypt(it) }.getOrNull() } ?: return null
        return GeminiConfig(key, p[MODEL] ?: AppSettings.DEFAULT_MODEL)
    }

    override suspend fun get(): String? = prefs.first()[CURSOR]
    override suspend fun set(cursor: String?) {
        store.edit { if (cursor == null) it.remove(CURSOR) else it[CURSOR] = cursor }
    }

    private companion object {
        val API_KEY = stringPreferencesKey("gemini_api_key_enc")
        val MODEL = stringPreferencesKey("gemini_model")
        val ALLOWED = stringSetPreferencesKey("allowed_apps")
        val SESSION = stringPreferencesKey("session_enc")
        val CURSOR = stringPreferencesKey("sync_cursor")
        val LAST_SYNC = longPreferencesKey("last_sync")
        val SORT = stringPreferencesKey("habit_sort")
        val GROUP = booleanPreferencesKey("group_habits")
        val TEST_MODE = booleanPreferencesKey("test_mode")
        val CLOSED = stringSetPreferencesKey("closed_blocks")
        val STEPS = stringSetPreferencesKey("confirmed_steps")
    }
}
