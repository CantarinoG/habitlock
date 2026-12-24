package com.habitlock.core

import com.habitlock.core.model.*
import com.habitlock.core.model.Status.*
import com.habitlock.core.schedule.*
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

class StatsTest {
    private val today = LocalDate.parse("2026-12-24")
    private val habit = Habit("h", "Walk", categoryId = "c", startDate = "2026-12-22", time = 600, activeFrom = 0, updatedAt = 0)

    @Test fun `days run up to today and are empty before the habit started`() {
        val entries = listOf(Entry.of("h", today.minusDays(2), Done, 1), Entry.of("h", today.minusDays(1), Failed, 1)).associateBy { it.id }
        assertEquals(listOf(emptyList(), listOf(Done), listOf(Failed), listOf(Open)), Schedule(ZoneOffset.UTC).days(listOf(habit), entries, today, 4))
    }

    @Test fun `open habits count for today but not for past days`() {
        val day = listOf(Done, Open, Waiting, Failed)
        assertEquals(25, progress(day).percent)
        assertEquals(50, settled(day).percent)
        assertEquals(0, settled(listOf(Open)).total)
    }

    @Test fun `perfect days skip empty days and an undecided today`() {
        val good = listOf(Done, Done)
        assertEquals(2, perfectDays(listOf(good, listOf(Failed), good, emptyList(), good, listOf(Done, Open))))
        assertEquals(2, perfectDays(listOf(listOf(Failed), good, good)), "today counts once it is done")
        assertEquals(0, perfectDays(listOf(good, listOf(Failed, Open))), "today is already lost")
        assertEquals(1, perfectDays(listOf(good, listOf(Done, Open), good)), "a past day left open was not perfect")
        assertEquals(0, perfectDays(emptyList()))
    }
}
