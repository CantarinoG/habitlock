package com.habitlock.core

import com.habitlock.core.model.*
import com.habitlock.core.schedule.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.*

class ScheduleTest {
    private val s = Schedule(ZoneId.of("America/Sao_Paulo"))
    private val wed = LocalDate.parse("2026-12-23")
    private fun at(h: Int, m: Int = 0, date: LocalDate = wed) = s.millis(date, h * 60 + m)

    private fun habit(
        reminder: Reminder = Reminder.Notify, remind: Int = 16 * 60 + 30, fail: Int? = 17 * 60,
        days: Int = Habit.ALL_DAYS, start: String = "2026-12-01", activeFrom: Long = at(8, 0, LocalDate.parse("2026-12-20")), id: String = "h",
    ) = Habit(id, "Water", categoryId = "c", startDate = start, time = remind, days = days, reminders = setOf(reminder),
        remindAt = remind, failAt = fail, activeFrom = activeFrom, updatedAt = 1)

    private fun map(vararg e: Entry) = e.associateBy { it.id }

    @Test fun `scheduled only on chosen weekdays from the start date`() {
        val mondays = habit(days = 1)
        assertFalse(s.isScheduled(mondays, wed))
        assertTrue(s.isScheduled(mondays, LocalDate.parse("2026-12-28")))
        assertFalse(s.isScheduled(habit(start = "2026-12-24"), wed))
        assertFalse(s.isScheduled(habit(), LocalDate.parse("2026-12-19")), "before the habit existed")
    }

    @Test fun `old results stay visible after the schedule changes`() {
        val h = habit(days = 1)
        val done = Entry.of("h", wed, Status.Done, 5)
        assertEquals(Status.Done, s.occurrences(listOf(h), map(done), wed).single().status)
        assertTrue(s.occurrences(listOf(h), emptyMap(), wed).isEmpty())
    }

    @Test fun `fails every missed day at its fail time`() {
        val failed = s.overdue(listOf(habit()), map(Entry.of("h", LocalDate.parse("2026-12-21"), Status.Done, 1)), at(16, 59))
        assertEquals(listOf("2026-12-20", "2026-12-22"), failed.map { it.date })
        assertTrue(failed.all { it.auto && it.status == Status.Failed })
        assertEquals(at(17, 0, LocalDate.parse("2026-12-20")), failed.first().updatedAt)
        assertEquals("2026-12-23", s.overdue(listOf(habit()), emptyMap(), at(17)).last().date)
    }

    @Test fun `never fails retroactively, without a fail time, or while a photo waits`() {
        assertTrue(s.overdue(listOf(habit(activeFrom = at(17, 30))), emptyMap(), at(18)).isEmpty())
        assertTrue(s.overdue(listOf(habit(fail = null)), emptyMap(), at(23)).isEmpty())
        val h = habit(activeFrom = at(8))
        assertTrue(s.overdue(listOf(h), map(Entry.of("h", wed, Status.Waiting, at(16, 50))), at(18)).isEmpty())
    }

    @Test fun `reopening before the fail time can still fail, after it cannot`() {
        val h = habit(activeFrom = at(8))
        assertEquals(1, s.overdue(listOf(h), map(Entry.of("h", wed, Status.Open, at(16, 40))), at(18)).size)
        assertEquals(0, s.overdue(listOf(h), map(Entry.of("h", wed, Status.Open, at(17, 40))), at(18)).size)
    }

    @Test fun `a reminder goes off once, a repeating one until resolved or failed`() {
        val once = habit()
        val key = Entry.idFor("h", wed)
        assertTrue(s.due(listOf(once), emptyMap(), emptyMap(), at(16, 29)).isEmpty())
        assertEquals(1, s.due(listOf(once), emptyMap(), emptyMap(), at(16, 30)).size)
        assertTrue(s.due(listOf(once), emptyMap(), mapOf(key to at(16, 30)), at(16, 45)).isEmpty())

        val repeat = habit(Reminder.Repeat)
        assertTrue(s.due(listOf(repeat), emptyMap(), mapOf(key to at(16, 30)), at(16, 39)).isEmpty())
        assertEquals(1, s.due(listOf(repeat), emptyMap(), mapOf(key to at(16, 30)), at(16, 40)).size)
        assertTrue(s.due(listOf(repeat), map(Entry.of("h", wed, Status.Done, 1)), mapOf(key to at(16, 30)), at(16, 40)).isEmpty())
        assertTrue(s.due(listOf(repeat), emptyMap(), mapOf(key to at(16, 30)), at(17)).isEmpty())
    }

    @Test fun `blocks from the reminder until done or failed`() {
        val h = habit(Reminder.Block)
        assertTrue(s.blocking(listOf(h), emptyMap(), at(16, 29)).isEmpty())
        assertEquals(1, s.blocking(listOf(h), emptyMap(), at(16, 30)).size)
        assertTrue(s.blocking(listOf(h), emptyMap(), at(17)).isEmpty())
        for (status in listOf(Status.Done, Status.Failed, Status.Waiting)) {
            assertTrue(s.blocking(listOf(h), map(Entry.of("h", wed, status, 1)), at(16, 45)).isEmpty())
        }
        assertTrue(s.blocking(listOf(habit(Reminder.Block, activeFrom = at(16, 45))), emptyMap(), at(16, 50)).isEmpty())
    }

    @Test fun `next wake is the reminder, then the repeat, then the fail time, then tomorrow`() {
        val h = listOf(habit(Reminder.Repeat))
        val key = Entry.idFor("h", wed)
        assertEquals(at(16, 30), s.nextWake(h, emptyMap(), emptyMap(), at(9)))
        assertEquals(at(16, 40), s.nextWake(h, emptyMap(), mapOf(key to at(16, 30)), at(16, 31)))
        assertEquals(at(17), s.nextWake(h, emptyMap(), mapOf(key to at(16, 55)), at(16, 56)))
        assertEquals(at(16, 30, wed.plusDays(1)), s.nextWake(h, map(Entry.of("h", wed, Status.Done, 1)), emptyMap(), at(16, 31)))
        assertEquals(at(16, 30, LocalDate.parse("2026-12-30")), s.nextWake(listOf(habit(days = 4)), emptyMap(), emptyMap(), at(18)))
        assertNull(s.nextWake(emptyList(), emptyMap(), emptyMap(), at(9)))
    }

    @Test fun `a block without a fail time wakes at midnight to lift`() {
        val h = listOf(habit(Reminder.Block, fail = null, days = 4))
        assertEquals(at(0, 0, wed.plusDays(1)), s.nextWake(h, emptyMap(), emptyMap(), at(18)))
    }

    @Test fun `stats by category and subcategory ignore open and waiting days`() {
        val cats = listOf(
            Category("c", null, "Health", "Heart", "Rose", updatedAt = 1),
            Category("w", "c", "Water", "Water", "Mist", updatedAt = 1),
            Category("m", null, "Mind", "Idea", "Mauve", updatedAt = 1),
        )
        val h = habit().copy(subcategoryId = "w")
        val entries = listOf(Status.Done, Status.Done, Status.Failed, Status.Waiting, Status.Open)
            .mapIndexed { i, st -> Entry.of("h", wed.minusDays(i.toLong()), st, 1) } + Entry.of("h", LocalDate.parse("2026-11-30"), Status.Failed, 1)
        val stats = statsByCategory(cats, listOf(h), entries, YearMonth.parse("2026-12")).single()
        assertEquals(Tally(2, 3), stats.tally)
        assertEquals(67, stats.tally.percent)
        assertEquals(Tally(2, 3), stats.subcategories.single().second)
        assertEquals(2, streak(entries))
    }

    @Test fun `next reminder is the first open one still ahead`() {
        val thu = wed.plusDays(1)
        val done = map(Entry.of("h", wed, Status.Done, 1))
        assertEquals(at(16, 30), s.nextReminder(habit(), emptyMap(), at(9)))
        assertEquals(at(16, 30, thu), s.nextReminder(habit(), done, at(9)), "already done today")
        assertEquals(at(16, 30, thu), s.nextReminder(habit(), emptyMap(), at(16, 40)), "went off already")
        assertEquals(at(16, 30, thu), s.nextReminder(habit(activeFrom = at(16, 35)), emptyMap(), at(16, 35)), "added too late for today")
        assertEquals(at(16, 30, wed.plusDays(7)), s.nextReminder(habit(days = 4), emptyMap(), at(18)), "Wednesdays only")
        val later = LocalDate.parse("2027-03-01")
        assertEquals(at(16, 30, later), s.nextReminder(habit(start = "2027-03-01"), emptyMap(), at(9)), "starts months ahead")
        assertNull(s.nextReminder(habit(days = 0), emptyMap(), at(9)))
    }

    @Test fun `a block or repeating alarm in progress counts as now`() {
        for (r in listOf(Reminder.Block, Reminder.Repeat)) {
            assertEquals(at(16, 40), s.nextReminder(habit(r), emptyMap(), at(16, 40)))
            assertEquals(at(16, 30, wed.plusDays(1)), s.nextReminder(habit(r), emptyMap(), at(17, 5)), "failed by now")
        }
    }

    @Test fun `alarm and block work together`() {
        val h = habit().copy(reminders = setOf(Reminder.Repeat, Reminder.Block))
        val key = Entry.idFor("h", wed)
        assertEquals(1, s.due(listOf(h), emptyMap(), emptyMap(), at(16, 30)).size)
        assertEquals(1, s.blocking(listOf(h), emptyMap(), at(16, 30)).size)
        assertEquals(1, s.due(listOf(h), emptyMap(), mapOf(key to at(16, 30)), at(16, 40)).size, "keeps ringing during the block")
        assertEquals(at(16, 40), s.nextWake(listOf(h), emptyMap(), mapOf(key to at(16, 30)), at(16, 31)))
        val done = map(Entry.of("h", wed, Status.Done, 1))
        assertTrue(s.due(listOf(h), done, emptyMap(), at(16, 40)).isEmpty() && s.blocking(listOf(h), done, at(16, 40)).isEmpty())
        assertTrue(s.due(listOf(habit(Reminder.Block)), emptyMap(), emptyMap(), at(16, 40)).isEmpty(), "a block alone makes no sound")
    }

    @Test fun `reminders read single values, old names and unknown kinds`() {
        val both = setOf(Reminder.Alarm, Reminder.Block)
        assertEquals("alarm,block", Reminders.write(setOf(Reminder.Block, Reminder.Alarm)))
        assertEquals(both, Reminders.read("alarm,block"))
        assertEquals(setOf(Reminder.Repeat), Reminders.read("Repeat"))
        assertEquals(both, Reminders.read("alarm,hologram,block"))
        assertEquals(setOf(Reminder.Notify), Reminders.read(""))
    }
}
