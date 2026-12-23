package com.habitlock.app.account

import com.habitlock.app.data.HabitRepository
import com.habitlock.app.data.SettingsRepository
import com.habitlock.core.sync.Session
import com.habitlock.core.sync.SupabaseAuth
import com.habitlock.core.sync.SupabaseException
import com.habitlock.core.sync.SyncEngine
import com.habitlock.core.sync.SyncRemote
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Sign-in state and syncing. Only signing in and up need a connection. */
class Account(
    private val settings: SettingsRepository,
    private val habits: HabitRepository,
    private val auth: SupabaseAuth,
    remote: (suspend () -> String) -> SyncRemote,
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface State {
        data object Loading : State
        data object SignedOut : State
        data class SignedIn(val email: String) : State
    }

    val state: Flow<State> = settings.session.map { if (it == null) State.SignedOut else State.SignedIn(it.email) }

    /** What went wrong with the last sync; null when it worked. */
    val problem = MutableStateFlow<SupabaseException.Kind?>(null)

    private val tokenLock = Mutex()
    private val syncLock = Mutex()
    private val engine = SyncEngine(habits, remote(::accessToken))

    suspend fun signUp(email: String, password: String) {
        start(auth.signUp(email, password))
        habits.addStarterCategories()
    }

    suspend fun signIn(email: String, password: String) = start(auth.signIn(email, password))

    private suspend fun start(session: Session) {
        val current = settings.session.first()
        // Signing in again after the session was revoked must keep what is on the phone.
        if (current?.userId != session.userId) habits.clear()
        settings.setSession(session)
        problem.value = null
    }

    suspend fun signOut() = syncLock.withLock {
        settings.session.first()?.let { auth.signOut(it) }
        settings.setSession(null)
        settings.setLastSync(null)
        habits.clear()
        problem.value = null
    }

    /** Refresh tokens can only be used once, so refreshing must never happen twice at the same time. */
    private suspend fun accessToken(): String = tokenLock.withLock {
        val session = settings.session.first() ?: throw SupabaseException(SupabaseException.Kind.SignedOut, "Signed out")
        if (session.expiresAt - now() > 60_000) return@withLock session.accessToken
        auth.refresh(session).also { settings.setSession(it) }.accessToken
    }

    /** Returns null on success, or what went wrong. */
    suspend fun sync(): SupabaseException.Kind? = syncLock.withLock {
        if (settings.session.first() == null) return@withLock null
        val result = try {
            engine.sync()
            // Signing up can end in a sign-in, for example after confirming the email.
            habits.addStarterCategories()
            settings.setLastSync(now())
            null
        } catch (e: SupabaseException) {
            e.kind
        }
        problem.value = result
        result
    }
}
