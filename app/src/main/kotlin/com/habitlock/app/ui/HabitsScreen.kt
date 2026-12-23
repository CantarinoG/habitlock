package com.habitlock.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.habitlock.app.data.HabitSort
import com.habitlock.app.data.Snapshot
import com.habitlock.core.model.Category
import com.habitlock.core.model.Habit
import com.habitlock.core.schedule.Schedule

private val HabitSort.label get() = when (this) { HabitSort.Time -> "Time of day"; HabitSort.Next -> "Next reminder"; HabitSort.Name -> "Name" }

/** One group with no category when [grouped] is off. Habits whose category is gone come last, so none is out of reach. */
fun arrange(
    data: Snapshot, only: String?, sort: HabitSort, grouped: Boolean, now: Long, schedule: Schedule = Schedule(),
): List<Pair<Category?, List<Habit>>> {
    val byTime = compareBy<Habit>({ it.time }, { it.title.lowercase() })
    val order = when (sort) {
        HabitSort.Time -> byTime
        HabitSort.Name -> compareBy { it.title.lowercase() }
        HabitSort.Next -> data.habits.associate { it.id to (schedule.nextReminder(it, data.entries, now) ?: Long.MAX_VALUE) }
            .let { next -> compareBy<Habit> { next[it.id] }.then(byTime) }
    }
    val habits = data.habits.filter { only == null || it.categoryId == only }.sortedWith(order)
    if (!grouped) return if (habits.isEmpty()) emptyList() else listOf(null to habits)
    val groups = habits.groupBy { data.category(it.categoryId) }
    return (data.roots + null).mapNotNull { c -> groups[c]?.let { c to it } }
}

/** Every habit, whatever day it falls on. */
@Composable
fun HabitsScreen(vm: MainViewModel, data: Snapshot) {
    val settings by vm.settings.collectAsState()
    val (minutes) = rememberNow()
    // A category removed on another device must not leave an empty list behind.
    val only = vm.habitsOf?.takeIf { id -> data.roots.any { it.id == id } }
    val groups = remember(data, only, settings.habitSort, settings.groupHabits, minutes) {
        arrange(data, only, settings.habitSort, settings.groupHabits, System.currentTimeMillis())
    }
    Page {
        Header("All habits", vm::back)
        if (data.roots.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("All", only == null) { vm.habitsOf = null }
                data.roots.forEach { c -> Chip(c.name, only == c.id, tint(c.color)) { vm.habitsOf = c.id } }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SortMenu(settings.habitSort, vm::setHabitSort)
            Chip("Group by category", settings.groupHabits, role = Role.Checkbox) { vm.setGroupHabits(!settings.groupHabits) }
        }
        AnimatedContent(
            groups, contentKey = { g -> g.map { (c, list) -> c?.id to list.map { it.id } } }, transitionSpec = { Motion.swap() }, label = "habits",
        ) { shown ->
            Column {
                if (shown.isEmpty()) Muted(if (only == null) "No habits yet." else "No habits in this category.", Modifier.padding(vertical = 18.dp))
                for ((category, habits) in shown) {
                    if (settings.groupHabits) Section(category?.name ?: "No category")
                    habits.forEach { h -> HabitLine(h, data, remember(h, data, minutes) { nextText(h, data.entries) }) { vm.push(Route.Detail(h.id)) } }
                }
            }
        }
        Btn("New habit", Modifier.fillMaxWidth().padding(top = 26.dp), Tone.Main, onClick = vm::newHabit)
    }
}

@Composable
private fun Chip(text: String, chosen: Boolean, color: Color = Colors.Champagne, role: Role = Role.RadioButton, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.heightIn(min = 44.dp).clip(shape).background(fading(color.copy(alpha = if (chosen) .15f else 0f)))
            .border(1.dp, fading(if (chosen) color else Colors.Hair), shape)
            .clickable(role = role, onClick = onClick).semantics { selected = chosen }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fading(if (chosen) Colors.Ink else Colors.Mute), fontSize = 14.sp, maxLines = 1) }
}

@Composable
private fun SortMenu(sort: HabitSort, onSort: (HabitSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Chip("Sort: ${sort.label}", false, role = Role.DropdownList) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = Colors.Pill) {
            HabitSort.entries.forEach { s ->
                DropdownMenuItem({ Text(s.label, color = if (s == sort) Colors.Champagne else Colors.Ink) }, onClick = { onSort(s); open = false })
            }
        }
    }
}

@Composable
private fun HabitLine(habit: Habit, data: Snapshot, next: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 66.dp).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Open", onClick = onOpen).padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(data.kindOf(habit))
        Column(Modifier.weight(1f)) {
            Text(habit.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(kindLine(habit, data, ", ${daysText(habit.days)} at ${hm(habit.time)}"), color = Colors.Mute, fontSize = 14.sp, lineHeight = 20.sp)
            Muted(next)
        }
    }
    Hairline()
}
