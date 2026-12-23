package com.habitlock.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.habitlock.core.model.Category
import com.habitlock.core.model.Entry
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Proof
import com.habitlock.core.model.Reminders
import com.habitlock.core.model.Status
import kotlinx.coroutines.flow.Flow

// Each row carries `dirty`: it has changes the server has not seen yet.

@Entity(tableName = "categories")
data class CategoryRow(
    @PrimaryKey val id: String, val parentId: String?, val name: String, val icon: String, val color: String,
    val sortOrder: Int, val deleted: Boolean, val updatedAt: Long, val dirty: Boolean,
) {
    fun toModel() = Category(id, parentId, name, icon, color, sortOrder, deleted, updatedAt)
}

fun Category.toRow(dirty: Boolean) = CategoryRow(id, parentId, name, icon, color, sortOrder, deleted, updatedAt, dirty)

@Entity(tableName = "habits")
data class HabitRow(
    @PrimaryKey val id: String, val title: String, val description: String, val categoryId: String, val subcategoryId: String?,
    val startDate: String, val time: Int, val days: Int, val proof: Proof, val prompt: String, val reminder: String,
    val remindAt: Int, val everyMinutes: Int, val failAt: Int?, val activeFrom: Long, val deleted: Boolean,
    val updatedAt: Long, val dirty: Boolean, val openApp: String?,
) {
    fun toModel() = Habit(
        id, title, description, categoryId, subcategoryId, startDate, time, days, proof, prompt, Reminders.read(reminder),
        remindAt, everyMinutes, failAt, activeFrom, deleted, updatedAt, openApp,
    )
}

fun Habit.toRow(dirty: Boolean) = HabitRow(
    id, title, description, categoryId, subcategoryId, startDate, time, days, proof, prompt, Reminders.write(reminders),
    remindAt, everyMinutes, failAt, activeFrom, deleted, updatedAt, dirty, openApp,
)

@Entity(tableName = "entries")
data class EntryRow(
    @PrimaryKey val id: String, val habitId: String, val date: String, val status: Status, val auto: Boolean,
    val note: String?, val updatedAt: Long, val dirty: Boolean,
) {
    fun toModel() = Entry(id, habitId, date, status, auto, note, updatedAt)
}

fun Entry.toRow(dirty: Boolean) = EntryRow(id, habitId, date, status, auto, note, updatedAt, dirty)

/** When a reminder last went off on this phone. */
@Entity(tableName = "fired")
data class FiredRow(@PrimaryKey val occurrenceId: String, val at: Long)

@Dao
interface HabitDao {
    @Query("SELECT * FROM categories") fun categories(): Flow<List<CategoryRow>>
    @Query("SELECT * FROM habits") fun habits(): Flow<List<HabitRow>>
    @Query("SELECT * FROM entries") fun entries(): Flow<List<EntryRow>>

    @Query("SELECT COUNT(*) FROM categories") suspend fun categoryCount(): Int
    @Query("SELECT * FROM categories WHERE id = :id") suspend fun category(id: String): CategoryRow?
    @Query("SELECT * FROM habits WHERE id = :id") suspend fun habit(id: String): HabitRow?
    @Query("SELECT * FROM entries WHERE id = :id") suspend fun entry(id: String): EntryRow?

    @Query("SELECT * FROM categories WHERE dirty") suspend fun dirtyCategories(): List<CategoryRow>
    @Query("SELECT * FROM habits WHERE dirty") suspend fun dirtyHabits(): List<HabitRow>
    @Query("SELECT * FROM entries WHERE dirty") suspend fun dirtyEntries(): List<EntryRow>
    @Query(
        "SELECT (SELECT COUNT(*) FROM categories WHERE dirty) + (SELECT COUNT(*) FROM habits WHERE dirty) + " +
            "(SELECT COUNT(*) FROM entries WHERE dirty)",
    )
    fun dirtyCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCategories(rows: List<CategoryRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putHabits(rows: List<HabitRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putEntries(rows: List<EntryRow>)

    @Query("UPDATE categories SET dirty = 0 WHERE id = :id AND updatedAt = :at") suspend fun sentCategory(id: String, at: Long)
    @Query("UPDATE habits SET dirty = 0 WHERE id = :id AND updatedAt = :at") suspend fun sentHabit(id: String, at: Long)
    @Query("UPDATE entries SET dirty = 0 WHERE id = :id AND updatedAt = :at") suspend fun sentEntry(id: String, at: Long)

    @Query("SELECT * FROM fired") suspend fun fired(): List<FiredRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFired(row: FiredRow)
    @Query("DELETE FROM fired WHERE at < :before") suspend fun pruneFired(before: Long)
}

@Database(entities = [CategoryRow::class, HabitRow::class, EntryRow::class, FiredRow::class], version = 2)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): HabitDao

    companion object {
        val MIGRATIONS = arrayOf(
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE habits ADD COLUMN openApp TEXT")
            },
        )
    }
}
