package com.habitlock.app

import com.habitlock.app.data.HabitSort
import com.habitlock.app.data.Snapshot
import com.habitlock.app.ui.arrange
import com.habitlock.core.model.*
import com.habitlock.core.schedule.Schedule
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HabitListTest {
    private val s = Schedule(ZoneOffset.UTC)
    private val now = s.millis(LocalDate.parse("2026-12-23"), 12 * 60)
    private fun habit(id: String, hour: Int, category: String) =
        Habit(id, id, categoryId = category, startDate = "2026-12-01", time = hour * 60, activeFrom = 0, updatedAt = 0)
    private val data = Snapshot(
        listOf(Category("m", null, "Mind", "Idea", "Mauve", updatedAt = 0), Category("h", null, "Health", "Heart", "Rose", updatedAt = 0)),
        listOf(habit("run", 8, "h"), habit("Eat", 20, "h"), habit("read", 21, "m"), habit("lost", 9, "gone")), emptyMap(),
    )
    private fun show(only: String? = null, sort: HabitSort = HabitSort.Time, grouped: Boolean = false) =
        arrange(data, only, sort, grouped, now, s).map { (c, list) -> c?.name to list.map { it.id } }

    @Test fun `one list, sorted as asked`() {
        assertEquals(listOf(null to listOf("run", "lost", "Eat", "read")), show())
        assertEquals(listOf(null to listOf("Eat", "lost", "read", "run")), show(sort = HabitSort.Name))
        assertEquals("tonight comes before tomorrow morning", listOf(null to listOf("Eat", "read", "run", "lost")), show(sort = HabitSort.Next))
    }

    @Test fun `grouping keeps every habit and filtering keeps one category`() {
        assertEquals(listOf("Mind" to listOf("read"), "Health" to listOf("run", "Eat"), null to listOf("lost")), show(grouped = true))
        assertEquals(listOf(null to listOf("run", "Eat")), show(only = "h"))
        assertTrue(show(only = "empty").isEmpty())
    }
}
