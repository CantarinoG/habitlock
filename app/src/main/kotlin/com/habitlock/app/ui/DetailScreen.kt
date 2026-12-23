package com.habitlock.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedContent
import com.habitlock.app.data.Snapshot
import com.habitlock.core.model.*
import com.habitlock.core.schedule.*
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(vm: MainViewModel, data: Snapshot, habitId: String) {
    val habit = data.habit(habitId)
    if (habit == null) { LaunchedEffect(Unit) { vm.back() }; return }
    val (minutes, today) = rememberNow()
    val schedule = remember(today) { Schedule() }
    val status = schedule.occurrences(listOf(habit), data.entries, today).firstOrNull()?.status
    val kind = data.kindOf(habit)
    val results = data.results(habitId)
    val month = tally(results.filter { it.date.startsWith(today.toString().take(7)) })
    val streak = streak(results)
    val note = data.entry(habitId, today)?.note

    Page {
        Header("", vm::back) {
            TextAction("Duplicate") { vm.edit(habit, copy = true) }
            TextAction("Edit") { vm.edit(habit) }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 200.dp)) {
            TracedDrawing(kind?.icon ?: "Leaf", tint(kind?.color).copy(alpha = .75f), 180.dp, Modifier.align(Alignment.TopEnd).offset(x = 30.dp), 1.6.dp)
            Column(Modifier.fillMaxWidth(.66f)) {
                Title(habit.title, 32.sp)
                val parent = data.category(habit.categoryId)?.takeIf { it.id != kind?.id }
                Text(kindLine(habit, data, parent?.let { " in ${it.name}" }.orEmpty()), Modifier.padding(top = 8.dp), color = Colors.Mute)
                if (habit.description.isNotEmpty()) Text(habit.description, Modifier.padding(top = 14.dp, bottom = 24.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AnimatedContent(status, transitionSpec = { Motion.swap() }, label = "status") { shown -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { when (shown) {
                null -> Muted("Not scheduled today")
                Status.Open -> {
                    Btn(completeLabel(habit), Modifier.fillMaxWidth(), Tone.Main) { vm.complete(habit, today) }
                    Btn("Mark failed", Modifier.fillMaxWidth(), danger = true) { vm.setStatus(habit, today, Status.Failed) }
                }
                Status.Waiting -> {
                    Text("Your photo is waiting to be checked")
                    Btn("Take another photo", Modifier.fillMaxWidth(), Tone.Main) { vm.complete(habit, today) }
                    Btn("Mark failed", Modifier.fillMaxWidth(), danger = true) { vm.setStatus(habit, today, Status.Failed) }
                }
                else -> {
                    Text(if (shown == Status.Done) "Completed today" else "Failed today")
                    Btn("Reopen", Modifier.fillMaxWidth()) { vm.setStatus(habit, today, Status.Open) }
                }
            } } }
            if (note != null) Muted(note)
        }
        Spacer(Modifier.height(18.dp))
        Fact("Repeats", "${daysText(habit.days)} at ${hm(habit.time)}")
        Fact("Proof", when {
            habit.proof == Proof.Photo -> "Photo checked by Gemini"
            habit.openApp != null -> "Opening ${rememberAppName(habit.openApp) ?: "an app that is not on this phone"}"
            else -> "You mark it"
        })
        Fact("Reminder", reminderText(habit))
        Fact("Next", remember(habit, data, minutes) { nextText(habit, data.entries) }.removePrefix("Next ").replaceFirstChar(Char::uppercase))
        Fact("Fails", habit.failAt?.let { "If not complete by ${hm(it)}" } ?: "Never on its own")
        if (month.total > 0) Section("${month.done} of ${month.total} complete this month" + if (streak > 1) ", $streak in a row" else "")
        else Section("History")
        val recent = results.filter { it.status == Status.Done || it.status == Status.Failed }.sortedByDescending { it.date }.take(14).reversed()
        if (recent.isEmpty()) Muted("Results show here after the first day.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (e in recent) {
                Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    StatusMark(e.status)
                    Muted(LocalDate.parse(e.date).dayOfMonth.toString())
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Muted(label, Modifier.width(92.dp))
        Text(value, Modifier.weight(1f))
    }
    Hairline()
}
