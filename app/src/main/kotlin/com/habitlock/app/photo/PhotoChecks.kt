package com.habitlock.app.photo

import android.content.Context
import com.habitlock.app.data.HabitRepository
import com.habitlock.app.reminders.Notifications
import com.habitlock.core.ai.PhotoJudge
import com.habitlock.core.ai.Verdict
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

fun reasonText(reason: Verdict.Reason) = when (reason) {
    Verdict.Reason.NoKey -> "Photos cannot be checked until you add a Gemini key in Settings."
    Verdict.Reason.BadKey -> "Gemini does not accept your key. Check it in Settings."
    Verdict.Reason.Offline -> "There is no connection right now."
    Verdict.Reason.RateLimited -> "Gemini's free limit is used up for now."
    Verdict.Reason.Other -> "Gemini did not answer properly."
}

/**
 * Photos as proof. A photo is stored and its habit marked as waiting before it is judged, so
 * neither the fail time nor a crash can take away something that was done in time.
 */
class PhotoChecks(
    private val context: Context,
    private val habits: HabitRepository,
    private val judge: PhotoJudge,
    private val schedule: () -> Schedule,
) {
    private val lock = Mutex()
    private val folder get() = File(context.filesDir, "waiting-photos").apply { mkdirs() }
    private fun file(habitId: String, date: LocalDate) = File(folder, "$habitId~$date.jpg")

    suspend fun judge(title: String, prompt: String, jpeg: ByteArray) = judge.judge(title, prompt, jpeg)

    /** Null if the habit had already failed when the photo was taken. */
    suspend fun submit(habit: Habit, date: LocalDate, jpeg: ByteArray): Verdict? = lock.withLock {
        if (habits.snapshot().entry(habit.id, date)?.status == Status.Failed) return@withLock null
        withContext(Dispatchers.IO) { file(habit.id, date).writeBytes(jpeg) }
        habits.setStatus(habit.id, date, Status.Waiting)
        settle(habit, date, jpeg).also { if (it is Verdict.Unavailable) ReviewWorker.soon(context) }
    }

    /** Judges what is still waiting. False if some photo should be tried again later. */
    suspend fun review(): Boolean = lock.withLock {
        var finished = true
        for (f in folder.listFiles().orEmpty()) {
            val habitId = f.nameWithoutExtension.substringBefore('~')
            val date = LocalDate.parse(f.nameWithoutExtension.substringAfter('~'))
            val data = habits.snapshot()
            val habit = data.habit(habitId)
            // Resolved some other way in the meantime, so the photo no longer matters.
            if (habit == null || data.entry(habitId, date)?.status != Status.Waiting) { f.delete(); continue }
            when (val v = settle(habit, date, f.readBytes())) {
                is Verdict.Accepted -> Notifications.photoResult(context, habit, "${habit.title}: completed", v.note)
                is Verdict.Rejected -> Notifications.photoResult(context, habit, "${habit.title}: photo rejected", v.note)
                // Only the user can fix the key, and saving one starts another review.
                is Verdict.Unavailable -> if (v.reason != Verdict.Reason.NoKey && v.reason != Verdict.Reason.BadKey) finished = false
            }
        }
        finished
    }

    private suspend fun settle(habit: Habit, date: LocalDate, jpeg: ByteArray): Verdict {
        val verdict = judge.judge(habit.title, habit.prompt, jpeg)
        if (verdict is Verdict.Unavailable) return verdict
        // The user may have marked it while Gemini was thinking.
        if (habits.snapshot().entry(habit.id, date)?.status == Status.Waiting) {
            when (verdict) {
                is Verdict.Accepted -> habits.setStatus(habit.id, date, Status.Done, verdict.note)
                is Verdict.Rejected -> {
                    val late = schedule().failTimePassed(habit, date, System.currentTimeMillis())
                    habits.setStatus(habit.id, date, if (late) Status.Failed else Status.Open, verdict.note)
                }
                is Verdict.Unavailable -> Unit
            }
        }
        file(habit.id, date).delete()
        return verdict
    }

    fun anyWaiting() = folder.listFiles().orEmpty().isNotEmpty()

    /** Waits for a check in progress, so it cannot write into an account that was just left. */
    suspend fun clear() = lock.withLock { folder.deleteRecursively() }
}
