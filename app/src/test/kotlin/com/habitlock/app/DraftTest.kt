package com.habitlock.app

import com.habitlock.app.ui.Draft
import com.habitlock.app.ui.PALETTE
import com.habitlock.app.ui.daysText
import com.habitlock.app.ui.untilText
import com.habitlock.core.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DraftTest {
    private val ok = Draft(title = "Run", categoryId = "c")

    @Test fun `explains what is missing`() {
        assertNull(ok.problem())
        assertNotNull(ok.copy(title = " ").problem())
        assertNotNull(ok.copy(days = 0).problem())
        assertNotNull(ok.copy(proof = Proof.Photo).problem())
        assertNotNull(ok.copy(failAt = ok.time).problem())
        assertNotNull(ok.copy(remindAt = 23 * 60, failAt = 22 * 60).problem())
        assertNull(ok.copy(remindAt = 23 * 60, fails = false).problem())
        assertNotNull(ok.copy(reminders = setOf(Reminder.Repeat), every = "0").problem())
    }

    @Test fun `a copy is a new habit starting today`() {
        val habit = ok.copy(id = "h", startDate = LocalDate.parse("2020-01-01")).toHabit()
        val copy = Draft.of(habit, copy = true)
        assertNull(copy.id)
        assertEquals("Run (copy)", copy.title)
        assertEquals(LocalDate.now(), copy.startDate)
        assertNotEquals("h", copy.toHabit().id)
        assertEquals(habit, Draft.of(habit).toHabit())
    }

    @Test fun `texts`() {
        assertEquals("Weekdays", daysText(31)); assertEquals("Mon, Wed", daysText(5))
        assertEquals("in 1 h 40 min", untilText(100)); assertEquals("now", untilText(-3))
        assertEquals(10, PALETTE.size)
    }

    @Test fun `the fail time starts at the end of the day`() {
        assertEquals(23 * 60 + 59, Draft().failAt)
        val never = Habit("h", "Water", categoryId = "c", startDate = "2026-12-01", time = 60, failAt = null, activeFrom = 0, updatedAt = 0)
        assertEquals(23 * 60 + 59, Draft.of(never, copy = false).failAt)
    }

    @Test fun `reminders combine, but only one kind of alarm at a time`() {
        val d = ok.toggle(Reminder.Alarm).toggle(Reminder.Block)
        assertEquals(setOf(Reminder.Notify, Reminder.Alarm, Reminder.Block), d.reminders)
        assertEquals(setOf(Reminder.Notify, Reminder.Repeat, Reminder.Block), d.toggle(Reminder.Repeat).reminders)
        assertNotNull(ok.toggle(Reminder.Notify).problem())
    }

    @Test fun `an app is required when opening one completes the habit, and never replaces a photo`() {
        assertNotNull(ok.copy(opens = true).problem())
        val linked = ok.copy(opens = true, openApp = "org.app")
        assertNull(linked.problem())
        assertEquals("org.app", linked.toHabit().openApp)
        assertTrue(Draft.of(linked.toHabit()).opens)
        assertNull(linked.copy(opens = false).toHabit().openApp)
        assertNull(linked.copy(proof = Proof.Photo, prompt = "x").toHabit().openApp)
    }
}
