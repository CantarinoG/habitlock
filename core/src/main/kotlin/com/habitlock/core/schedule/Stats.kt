package com.habitlock.core.schedule

import com.habitlock.core.model.Category
import com.habitlock.core.model.Entry
import com.habitlock.core.model.Habit
import com.habitlock.core.model.Status
import java.time.LocalDate
import java.time.YearMonth

/** Completed days out of the days that have a result. Open and waiting days count for neither. */
data class Tally(val done: Int, val total: Int) {
    val percent get() = if (total == 0) 0 else Math.round(done * 100f / total)
}

data class CategoryStats(val category: Category, val tally: Tally, val subcategories: List<Pair<Category, Tally>>)

fun tally(entries: Collection<Entry>) = Tally(
    done = entries.count { it.status == Status.Done },
    total = entries.count { it.status == Status.Done || it.status == Status.Failed },
)

/** Per-category results for [month]; categories without a single result are left out. */
fun statsByCategory(categories: List<Category>, habits: List<Habit>, entries: Collection<Entry>, month: YearMonth): List<CategoryStats> {
    val inMonth = entries.filter { it.date.startsWith(month.toString()) }.groupBy { it.habitId }
    fun sum(filter: (Habit) -> Boolean) = tally(habits.filter { !it.deleted && filter(it) }.flatMap { inMonth[it.id].orEmpty() })
    val live = categories.filter { !it.deleted }.sortedWith(compareBy({ it.sortOrder }, { it.name }))
    return live.filter { it.parentId == null }.map { c ->
        CategoryStats(
            c,
            sum { it.categoryId == c.id },
            live.filter { it.parentId == c.id }.map { s -> s to sum { it.subcategoryId == s.id } }.filter { it.second.total > 0 },
        )
    }.filter { it.tally.total > 0 }
}

/** Completed results in a row, newest first. */
fun streak(entries: Collection<Entry>): Int = entries
    .filter { it.status == Status.Done || it.status == Status.Failed }
    .sortedByDescending { it.date }
    .takeWhile { it.status == Status.Done }.size

/** What each of the [count] days up to [today] holds, oldest first. A day with nothing scheduled is empty. */
fun Schedule.days(habits: List<Habit>, entries: Map<String, Entry>, today: LocalDate, count: Int): List<List<Status>> =
    (count - 1 downTo 0).map { back -> occurrences(habits, entries, today.minusDays(back.toLong())).map { it.status } }

/** Done out of everything scheduled, so it climbs through the day. For judging past days use [settled]. */
fun progress(statuses: List<Status>) = Tally(statuses.count { it == Status.Done }, statuses.size)

/** Done out of what has a result, so what is still open does not count against anyone. */
fun settled(statuses: List<Status>) = Tally(statuses.count { it == Status.Done }, statuses.count { it == Status.Done || it == Status.Failed })

/** Days in a row, back from the last one, with everything done. Skips empty days, and the last one while it can still become perfect. */
fun perfectDays(days: List<List<Status>>): Int {
    val last = days.lastOrNull() ?: return 0
    val undecided = Status.Failed !in last && last.any { it != Status.Done }
    return (if (undecided) days.dropLast(1) else days).asReversed().filter { it.isNotEmpty() }.takeWhile { day -> day.all { it == Status.Done } }.size
}
