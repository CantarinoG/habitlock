package com.habitlock.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.habitlock.app.data.Snapshot
import com.habitlock.core.model.Habit

/** Every habit, whatever day it falls on, grouped by category. */
@Composable
fun HabitsScreen(vm: MainViewModel, data: Snapshot) {
    val groups = data.habits.sortedWith(compareBy({ it.time }, { it.title.lowercase() })).groupBy { data.category(it.categoryId) }
    val (minutes) = rememberNow()
    Page {
        Header("All habits", vm::back)
        if (groups.isEmpty()) Muted("No habits yet.")
        // Habits whose category is gone come last, so none is ever out of reach.
        for (category in data.roots + null) {
            val habits = groups[category] ?: continue
            Section(category?.name ?: "No category")
            habits.forEach { h -> HabitLine(h, data, remember(h, data, minutes) { nextText(h, data.entries) }) { vm.push(Route.Detail(h.id)) } }
        }
        Btn("New habit", Modifier.fillMaxWidth().padding(top = 26.dp), Tone.Main, onClick = vm::newHabit)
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
