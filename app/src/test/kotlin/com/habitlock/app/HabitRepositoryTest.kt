package com.habitlock.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.habitlock.app.data.AppDatabase
import com.habitlock.app.data.HabitRepository
import com.habitlock.core.model.*
import com.habitlock.core.sync.Changes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class HabitRepositoryTest {
    private var clock = 1000L
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    private val repo = HabitRepository(db, object : HabitRepository.Cursors {
        var saved: String? = null
        override suspend fun get() = saved
        override suspend fun set(cursor: String?) { saved = cursor }
    }) { clock }
    private val day = LocalDate.parse("2026-12-23")
    private val habit = Habit("h", "Water", categoryId = "c", startDate = "2026-12-01", time = 60, failAt = 120, activeFrom = 0, updatedAt = 0)

    @After fun close() = db.close()

    @Test fun `only schedule edits move the active start`() = runBlocking {
        repo.saveHabit(habit)
        clock = 2000; repo.saveHabit(repo.snapshot().habit("h")!!.copy(title = "Drink"))
        assertEquals(1000L, repo.snapshot().habit("h")!!.activeFrom)
        clock = 3000; repo.saveHabit(repo.snapshot().habit("h")!!.copy(failAt = 180))
        assertEquals(3000L, repo.snapshot().habit("h")!!.activeFrom)
        assertEquals("Drink", repo.snapshot().habit("h")!!.title)
    }

    @Test fun `edits stay newer even when the clock goes back`() = runBlocking {
        repo.setStatus("h", day, Status.Done)
        clock = 10; repo.setStatus("h", day, Status.Open)
        assertEquals(1001L, repo.snapshot().entry("h", day)!!.updatedAt)
    }

    @Test fun `an automatic failure does not replace a result that just landed`() = runBlocking {
        repo.setStatus("h", day, Status.Done)
        repo.addOverdue(listOf(Entry.of("h", day, Status.Failed, 5000, auto = true)))
        assertEquals(Status.Done, repo.snapshot().entry("h", day)!!.status)
    }

    @Test fun `merging keeps newer local edits pending and marks the rest clean`() = runBlocking {
        repo.saveHabit(habit)
        repo.merge(Changes(habits = listOf(habit.copy(title = "Old", updatedAt = 1), habit.copy(id = "x", title = "New", updatedAt = 1))))
        assertEquals("Water", repo.snapshot().habit("h")!!.title)
        assertEquals("New", repo.snapshot().habit("x")!!.title)
        assertEquals(listOf("h"), repo.pending().habits.map { it.id })
        val sent = repo.pending()
        clock = 5000; repo.saveHabit(habit.copy(title = "Changed while sending"))
        repo.markSent(sent)
        assertEquals(1, repo.pending().habits.size)
        repo.markSent(repo.pending())
        assertTrue(repo.pending().isEmpty)
    }

    @Test fun `deleting hides a habit but still uploads it, and can be undone`() = runBlocking {
        repo.saveHabit(habit)
        repo.setHabitDeleted("h", true)
        assertNull(repo.snapshot().habit("h"))
        assertTrue(repo.pending().habits.single().deleted)
        repo.setHabitDeleted("h", false)
        assertNotNull(repo.snapshot().habit("h"))
    }

    @Test fun `starter categories appear once, and stay away after being deleted`() = runBlocking {
        repo.addStarterCategories()
        val ids = repo.snapshot().categories.map { it.id }
        assertEquals(8, ids.size)
        assertEquals(8, repo.pending().categories.size)
        repo.addStarterCategories()
        assertEquals(8, repo.snapshot().categories.size)
        repo.setCategoriesDeleted(ids, true)
        repo.addStarterCategories()
        assertTrue(repo.snapshot().categories.isEmpty())
    }
}
