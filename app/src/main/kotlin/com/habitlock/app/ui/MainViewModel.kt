package com.habitlock.app.ui

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.habitlock.app.account.Account
import com.habitlock.app.container
import com.habitlock.app.data.AppSettings
import com.habitlock.app.data.HabitSort
import com.habitlock.app.data.Snapshot
import com.habitlock.app.photo.CaptureActivity
import com.habitlock.app.reminders.LinkedApp
import com.habitlock.app.photo.ReviewWorker
import com.habitlock.core.ai.GeminiException
import com.habitlock.core.ai.GeminiModel
import com.habitlock.core.ai.Verdict
import com.habitlock.core.ai.pickModel
import com.habitlock.core.model.Category
import com.habitlock.core.model.Entry
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Proof
import com.habitlock.core.model.Reminder
import com.habitlock.core.model.Status
import com.habitlock.core.sync.SupabaseException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** 23:59, so a new habit has the whole day unless the user wants it stricter. */
private const val END_OF_DAY = 23 * 60 + 59

sealed interface Route {
    data object Today : Route
    data object History : Route
    data object Categories : Route
    data object Settings : Route
    data object Habits : Route
    data class Detail(val habitId: String) : Route
    data object Edit : Route
    data class Look(val categoryId: String) : Route
    data object Apps : Route
    data object PickApp : Route

    /** Shown over the app when the session ended but the data is still here. */
    data object SignIn : Route
}

/** The habit editor's fields. Lives in the view model so choosing essential apps does not lose it. */
data class Draft(
    val id: String? = null,
    val copied: Boolean = false,
    val title: String = "",
    val description: String = "",
    val categoryId: String? = null,
    val subcategoryId: String? = null,
    val startDate: LocalDate = LocalDate.now(),
    val time: Int = 19 * 60,
    val days: Int = Habit.ALL_DAYS,
    val proof: Proof = Proof.Manual,
    val prompt: String = "",
    /** Completed by opening [openApp]. */
    val opens: Boolean = false,
    val openApp: String? = null,
    val reminders: Set<Reminder> = setOf(Reminder.Notify),
    val remindAt: Int = 19 * 60,
    val every: String = "10",
    val fails: Boolean = true,
    val failAt: Int = END_OF_DAY,
) {
    /** The first thing that stops it from being saved, if anything. */
    fun problem(): String? = when {
        title.isBlank() -> "Give the habit a title"
        categoryId == null -> "Pick a category"
        days == 0 -> "Pick at least one day"
        proof == Proof.Photo && prompt.isBlank() -> "Write what the photo should prove"
        opens && openApp == null -> "Choose the app to open"
        reminders.isEmpty() -> "Pick at least one reminder"
        Reminder.Repeat in reminders && (every.toIntOrNull() ?: 0) !in 1..720 -> "Repeat every 1 to 720 minutes"
        fails && failAt <= time -> "The fail time must be after the habit time"
        fails && failAt <= remindAt -> "The fail time must be after the reminder"
        else -> null
    }

    /** The two kinds of alarm replace each other. */
    fun toggle(kind: Reminder): Draft = copy(
        reminders = when (kind) {
            in reminders -> reminders - kind
            Reminder.Alarm -> reminders - Reminder.Repeat + kind
            Reminder.Repeat -> reminders - Reminder.Alarm + kind
            else -> reminders + kind
        },
    )

    fun toHabit() = Habit(
        id = id ?: UUID.randomUUID().toString(), title = title.trim(), description = description.trim(),
        categoryId = categoryId!!, subcategoryId = subcategoryId, startDate = startDate.toString(), time = time, days = days,
        proof = proof, prompt = prompt.trim(), reminders = reminders, remindAt = remindAt,
        everyMinutes = every.toIntOrNull()?.coerceIn(1, 720) ?: 10, failAt = failAt.takeIf { fails }, activeFrom = 0, updatedAt = 0,
        openApp = openApp.takeIf { opens && proof == Proof.Manual },
    )

    companion object {
        fun of(h: Habit, copy: Boolean = false) = Draft(
            id = h.id.takeIf { !copy }, copied = copy, title = if (copy) "${h.title} (copy)" else h.title, description = h.description,
            categoryId = h.categoryId, subcategoryId = h.subcategoryId,
            startDate = if (copy) LocalDate.now() else LocalDate.parse(h.startDate), time = h.time, days = h.days, proof = h.proof,
            prompt = h.prompt, reminders = h.reminders, remindAt = h.remindAt, every = h.everyMinutes.toString(),
            opens = h.openApp != null, openApp = h.openApp, fails = h.failAt != null, failAt = h.failAt ?: END_OF_DAY,
        )
    }
}

data class Toast(val text: String, val undo: (suspend () -> Unit)? = null, val id: Long = System.nanoTime())

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.container
    private val habits = container.habits
    val settingsRepo = container.settings

    val account = container.account.state.stateIn(viewModelScope, SharingStarted.Eagerly, Account.State.Loading)
    val data = habits.data.stateIn(viewModelScope, SharingStarted.Eagerly, null as Snapshot?)
    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val unsynced = habits.unsynced.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val syncProblem = container.account.problem

    var stack by mutableStateOf<List<Route>>(listOf(Route.Today))
        private set
    var draft by mutableStateOf<Draft?>(null)
    /** Kept while choosing an app, so the form is where it was left. */
    var editScroll = ScrollState(0)
        private set
    var toast by mutableStateOf<Toast?>(null)
        private set
    var openCategory by mutableStateOf<String?>(null)
    /** The category the list of all habits is narrowed to, if any. */
    var habitsOf by mutableStateOf<String?>(null)
    var historyDay by mutableStateOf<LocalDate>(LocalDate.now())

    fun tab(route: Route) { stack = if (route == Route.Today) listOf(route) else listOf(Route.Today, route) }
    fun push(route: Route) { stack = stack + route }
    fun back() {
        if (stack.last() == Route.Edit) draft = null
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    fun openHabit(id: String) { stack = listOf(Route.Today, Route.Detail(id)) }

    fun say(text: String, undo: (suspend () -> Unit)? = null) {
        val shown = Toast(text, undo).also { toast = it }
        viewModelScope.launch { delay(4500); if (toast?.id == shown.id) toast = null }
    }

    fun undo() {
        val action = toast?.undo ?: return
        toast = null
        viewModelScope.launch { action() }
    }

    fun setStatus(habit: Habit, date: LocalDate, status: Status) = viewModelScope.launch {
        val before: Entry? = habits.snapshot().entry(habit.id, date)
        habits.setStatus(habit.id, date, status)
        say(
            when (status) { Status.Done -> "Marked complete"; Status.Failed -> "Marked failed"; else -> "Reopened" },
        ) { habits.setStatus(habit.id, date, before?.status ?: Status.Open, before?.note) }
    }

    /** Completes the habit, or asks for the photo it needs. */
    fun complete(habit: Habit, date: LocalDate, openApp: Boolean = true) {
        when {
            habit.proof == Proof.Photo -> CaptureActivity.open(getApplication(), habit.id, date)
            openApp && habit.openApp?.let { LinkedApp.open(getApplication(), habit.id, date, it) } == true -> Unit
            else -> setStatus(habit, date, Status.Done)
        }
    }

    /** For the widget's plus, which can be what starts the app. Leaves a habit that is being edited alone. */
    fun newHabitWhenReady() {
        viewModelScope.launch {
            data.first { it != null }
            if (draft == null) newHabit()
        }
    }

    fun newHabit() {
        val data = data.value ?: return
        val category = data.roots.firstOrNull()
        val next = ((LocalTime.now().hour + 1) * 60).coerceAtMost(22 * 60)
        draft = Draft(
            categoryId = category?.id, subcategoryId = category?.let { data.children(it.id).firstOrNull()?.id },
            time = next, remindAt = next,
        )
        editScroll = ScrollState(0)
        push(Route.Edit)
    }

    fun edit(habit: Habit, copy: Boolean = false) { draft = Draft.of(habit, copy); editScroll = ScrollState(0); push(Route.Edit) }

    fun saveDraft() {
        val d = draft ?: return
        d.problem()?.let { return say(it) }
        val habit = d.toHabit()
        viewModelScope.launch {
            habits.saveHabit(habit)
            draft = null
            openHabit(habit.id)
            say(if (d.copied) "Copy saved" else "Habit saved")
        }
    }

    fun deleteHabit(id: String) = viewModelScope.launch {
        habits.setHabitDeleted(id, true)
        draft = null
        tab(Route.Today)
        say("Habit deleted") { habits.setHabitDeleted(id, false) }
    }

    fun addCategory(name: String, parent: Category?) {
        val snapshot = data.value ?: return
        val siblings = if (parent == null) snapshot.roots else snapshot.children(parent.id)
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return
        if (siblings.any { it.name.equals(clean, ignoreCase = true) }) return say("$clean already exists")
        val category = Category(
            UUID.randomUUID().toString(), parent?.id, clean, parent?.icon ?: "Leaf", parent?.color ?: "Champagne",
            (siblings.maxOfOrNull { it.sortOrder } ?: -1) + 1, updatedAt = 0,
        )
        viewModelScope.launch {
            habits.saveCategory(category)
            openCategory = parent?.id ?: category.id
            push(Route.Look(category.id))
        }
    }

    fun saveCategory(category: Category) = viewModelScope.launch { habits.saveCategory(category) }

    fun removeCategory(category: Category) {
        val snapshot = data.value ?: return
        if (snapshot.habits.any { it.categoryId == category.id || it.subcategoryId == category.id }) {
            return say("${category.name} still has habits. Move them first.")
        }
        val ids = listOf(category.id) + snapshot.children(category.id).map { it.id }
        viewModelScope.launch {
            back()
            habits.setCategoriesDeleted(ids, true)
            say("${category.name} removed") { habits.setCategoriesDeleted(ids, false) }
        }
    }

    /**
     * Returns a message to show, or null once signed in. Runs in the view model's scope because
     * the sign-in screen disappears, and its own scope with it, before the first sync is done.
     */
    suspend fun authenticate(create: Boolean, email: String, password: String): String? =
        viewModelScope.async { signIn(create, email, password) }.await()

    private suspend fun signIn(create: Boolean, email: String, password: String): String? = try {
        if (create) container.account.signUp(email, password) else container.account.signIn(email, password)
        stack = listOf(Route.Today)
        if (!create) container.account.sync()
        null
    } catch (e: SupabaseException) {
        when (e.kind) {
            SupabaseException.Kind.Network -> "No connection. You need one to sign in, but not after that."
            SupabaseException.Kind.WrongCredentials -> "Wrong email or password."
            SupabaseException.Kind.EmailTaken -> "This email already has an account. Sign in instead."
            SupabaseException.Kind.WeakPassword -> "Choose a stronger password."
            SupabaseException.Kind.InvalidEmail -> "Check the email address."
            SupabaseException.Kind.ConfirmationRequired -> "This server asks for email confirmation, which Habitlock does not use."
            SupabaseException.Kind.RateLimited -> "Too many attempts. Try again in a few minutes."
            else -> "Something went wrong. Try again."
        }
    }

    /** Checks the key by listing the models it can use. Returns them, or says why it could not. */
    suspend fun checkKey(): List<GeminiModel> {
        val config = settingsRepo.geminiConfig() ?: return emptyList<GeminiModel>().also { say("Paste a key first") }
        return try {
            val models = container.gemini.listModels(config.apiKey)
            pickModel(models, config.model)?.let { settingsRepo.setModel(it) }
            say("The key works")
            ReviewWorker.soon(getApplication()) // Photos may have been waiting for a working key.
            models.filter { m -> "flash" in m.id && listOf("image", "tts", "live", "audio").none { it in m.id } }
        } catch (e: GeminiException) {
            say(
                when (e.kind) {
                    GeminiException.Kind.Auth -> "Gemini does not accept this key"
                    GeminiException.Kind.Network -> "No connection"
                    else -> "Gemini did not answer. Try again."
                },
            )
            emptyList()
        }
    }

    suspend fun tryPrompt(draft: Draft, jpeg: ByteArray): Verdict = container.photos.judge(draft.title, draft.prompt, jpeg)

    fun syncNow() = viewModelScope.launch { say(syncMessage(container.account.sync())) }

    suspend fun trySync() = container.account.sync()

    fun setHabitSort(sort: HabitSort) = viewModelScope.launch { settingsRepo.setHabitSort(sort) }
    fun setGroupHabits(on: Boolean) = viewModelScope.launch { settingsRepo.setGroupHabits(on) }

    fun setTestMode(on: Boolean) = viewModelScope.launch {
        settingsRepo.setTestMode(on)
        container.reminders.refresh()
    }

    fun photosWaiting() = container.photos.anyWaiting()
    fun signOut() = viewModelScope.launch { container.photos.clear(); container.account.signOut(); stack = listOf(Route.Today) }
}

fun syncMessage(problem: SupabaseException.Kind?): String = when (problem) {
    null -> "Everything is synced"
    SupabaseException.Kind.Network -> "No connection. Changes are safe here and sync later."
    SupabaseException.Kind.SignedOut -> "Sign in again to keep syncing"
    SupabaseException.Kind.RateLimited -> "The server is busy. Trying again later."
    else -> "The server refused the sync"
}
