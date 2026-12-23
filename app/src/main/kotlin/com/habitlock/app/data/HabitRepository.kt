package com.habitlock.app.data

import androidx.room.withTransaction
import com.habitlock.core.model.Category
import com.habitlock.core.model.Entry
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Status
import com.habitlock.core.sync.Changes
import com.habitlock.core.sync.SyncStore
import com.habitlock.core.sync.mergeEntry
import com.habitlock.core.sync.newest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

/** Everything the user has, deleted rows excluded. */
data class Snapshot(
    val categories: List<Category> = emptyList(),
    val habits: List<Habit> = emptyList(),
    val entries: Map<String, Entry> = emptyMap(),
) {
    fun habit(id: String) = habits.firstOrNull { it.id == id }
    fun category(id: String?) = categories.firstOrNull { it.id == id }
    val roots get() = categories.filter { it.parentId == null }
    fun children(id: String) = categories.filter { it.parentId == id }

    /** The subcategory, or the category for a habit that has none. */
    fun kindOf(habit: Habit) = category(habit.subcategoryId) ?: category(habit.categoryId)
    fun entry(habitId: String, date: LocalDate) = entries[Entry.idFor(habitId, date)]
    fun results(habitId: String) = entries.values.filter { it.habitId == habitId }
}

/** The phone's own copy of the data. Everything works from here; the server only ever catches up. */
class HabitRepository(
    private val db: AppDatabase,
    private val cursors: Cursors,
    private val now: () -> Long = System::currentTimeMillis,
) : SyncStore {
    interface Cursors {
        suspend fun get(): String?
        suspend fun set(cursor: String?)
    }

    private val dao = db.dao()

    val data: Flow<Snapshot> = combine(dao.categories(), dao.habits(), dao.entries()) { c, h, e ->
        Snapshot(
            c.filter { !it.deleted }.map { it.toModel() }.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })),
            h.filter { !it.deleted }.map { it.toModel() },
            e.associate { it.id to it.toModel() },
        )
    }.flowOn(Dispatchers.Default)

    val unsynced: Flow<Int> = dao.dirtyCount()

    suspend fun snapshot() = data.first()

    /** Clocks can step backwards, but an edit must always be newer than what it replaces. */
    private fun stamp(previous: Long?) = maxOf(now(), (previous ?: 0) + 1)

    suspend fun saveHabit(habit: Habit) = db.withTransaction {
        val old = dao.habit(habit.id)?.toModel()
        val at = stamp(old?.updatedAt)
        val from = if (old == null || !old.sameSchedule(habit)) at else old.activeFrom
        dao.putHabits(listOf(habit.copy(activeFrom = from, updatedAt = at).toRow(dirty = true)))
    }

    suspend fun setHabitDeleted(id: String, deleted: Boolean) = db.withTransaction {
        val old = dao.habit(id)?.toModel() ?: return@withTransaction
        dao.putHabits(listOf(old.copy(deleted = deleted, updatedAt = stamp(old.updatedAt)).toRow(dirty = true)))
    }

    suspend fun saveCategory(category: Category) = db.withTransaction {
        val at = stamp(dao.category(category.id)?.updatedAt)
        dao.putCategories(listOf(category.copy(updatedAt = at).toRow(dirty = true)))
    }

    suspend fun setCategoriesDeleted(ids: List<String>, deleted: Boolean) = db.withTransaction {
        dao.putCategories(ids.mapNotNull { dao.category(it) }.map { it.copy(deleted = deleted, updatedAt = stamp(it.updatedAt), dirty = true) })
    }

    /** Records the user's decision for a day. */
    suspend fun setStatus(habitId: String, date: LocalDate, status: Status, note: String? = null) = db.withTransaction {
        val old = dao.entry(Entry.idFor(habitId, date))
        dao.putEntries(listOf(Entry.of(habitId, date, status, stamp(old?.updatedAt), note = note).toRow(dirty = true)))
    }

    /** Stores failures worked out by the clock, unless a result landed in the meantime. */
    suspend fun addOverdue(entries: List<Entry>) = db.withTransaction {
        val fresh = entries.filter { e -> dao.entry(e.id).let { it == null || it.status == Status.Open } }
        dao.putEntries(fresh.map { it.toRow(dirty = true) })
    }

    suspend fun fired(): Map<String, Long> = dao.fired().associate { it.occurrenceId to it.at }

    suspend fun markFired(occurrenceId: String, at: Long) {
        dao.putFired(FiredRow(occurrenceId, at))
        dao.pruneFired(at - 3 * 24 * 60 * 60_000L)
    }

    /** Does nothing if there ever were categories, even deleted ones, so clearing them out sticks. */
    suspend fun addStarterCategories() = db.withTransaction {
        if (dao.categoryCount() > 0) return@withTransaction
        fun new(name: String, icon: String, color: String, order: Int, parent: String? = null) =
            Category(UUID.randomUUID().toString(), parent, name, icon, color, order, updatedAt = now())
        val health = new("Health", "Heart", "Rose", 0)
        val mind = new("Mind", "Idea", "Mauve", 1)
        val all = listOf(
            health, new("Sleep", "Sleep", "Iris", 0, health.id), new("Nutrition", "Nutrition", "Sage", 1, health.id),
            new("Water", "Water", "Mist", 2, health.id), new("Exercise", "Exercise", "Copper", 3, health.id),
            mind, new("Reading", "Reading", "Brass", 0, mind.id), new("Meditation", "Lotus", "Lagoon", 1, mind.id),
        )
        dao.putCategories(all.map { it.toRow(dirty = true) })
    }

    /** Forgets everything on this phone, for signing out. */
    suspend fun clear() {
        withContext(Dispatchers.IO) { db.clearAllTables() }
        cursors.set(null)
    }

    override suspend fun pending() = Changes(
        dao.dirtyCategories().map { it.toModel() }, dao.dirtyHabits().map { it.toModel() }, dao.dirtyEntries().map { it.toModel() },
    )

    override suspend fun merge(remote: Changes) = db.withTransaction {
        // A row stays dirty only when the local copy won and still has to be uploaded.
        dao.putCategories(remote.categories.map { r -> newest(dao.category(r.id)?.toModel(), r).let { it.toRow(dirty = it != r) } })
        dao.putHabits(remote.habits.map { r -> newest(dao.habit(r.id)?.toModel(), r).let { it.toRow(dirty = it != r) } })
        dao.putEntries(remote.entries.map { r -> mergeEntry(dao.entry(r.id)?.toModel(), r).let { it.toRow(dirty = it != r) } })
    }

    override suspend fun markSent(sent: Changes) = db.withTransaction {
        sent.categories.forEach { dao.sentCategory(it.id, it.updatedAt) }
        sent.habits.forEach { dao.sentHabit(it.id, it.updatedAt) }
        sent.entries.forEach { dao.sentEntry(it.id, it.updatedAt) }
    }

    override suspend fun cursor() = cursors.get()
    override suspend fun setCursor(cursor: String) = cursors.set(cursor)
}
