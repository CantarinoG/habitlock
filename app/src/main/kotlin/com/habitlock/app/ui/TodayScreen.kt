package com.habitlock.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.habitlock.app.data.Snapshot
import com.habitlock.app.reminders.LinkedApp
import com.habitlock.core.model.*
import com.habitlock.core.schedule.*
import java.time.LocalDate

@Composable
fun kindLine(habit: Habit, data: Snapshot, suffix: String) = buildAnnotatedString {
    val kind = data.kindOf(habit)
    withStyle(SpanStyle(tint(kind?.color))) { append(kind?.name ?: "No category") }
    append(suffix)
}

@Composable
fun HabitRow(o: Occurrence, data: Snapshot, onOpen: () -> Unit, onTick: (() -> Unit)?) {
    val failed = o.status == Status.Failed
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 66.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Open", onClick = onOpen).padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Badge(data.kindOf(o.habit), modifier = Modifier.alpha(animateFloatAsState(if (failed) .55f else 1f, label = "faded").value))
                Column {
                    Text(
                        o.habit.title, color = fading(if (failed) Colors.Mute else Colors.Ink), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (failed) TextDecoration.LineThrough else null,
                    )
                    val suffix = when (o.status) { Status.Failed -> ", failed"; Status.Waiting -> ", waiting for check"; else -> "" }
                    Text(kindLine(o.habit, data, ", ${hm(o.habit.time)}$suffix"), color = Colors.Mute, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
            val mark = Modifier.size(48.dp).clip(CircleShape)
            Box(
                if (onTick != null) {
                    mark.clickable(role = Role.Button, onClick = onTick)
                        .semantics { contentDescription = (if (o.status == Status.Open) "Complete " else "Reopen ") + o.habit.title }
                } else mark.semantics { contentDescription = o.status.name },
                contentAlignment = Alignment.Center,
            ) { StatusMark(o.status) }
        }
        Hairline()
    }
}

@Composable
fun TodayScreen(vm: MainViewModel, data: Snapshot, signInNeeded: Boolean) {
    val (minutes, today) = rememberNow()
    val schedule = remember(today) { Schedule() }
    val list = remember(data, today) { schedule.occurrences(data.habits, data.entries, today) }
    val done = list.count { it.status == Status.Done }
    val next = list.firstOrNull { it.status == Status.Open }
    Page {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Title("Today", modifier = Modifier.weight(1f))
            if (data.habits.isNotEmpty()) TextAction("All habits") { vm.push(Route.Habits) }
        }
        if (list.isNotEmpty()) Muted("$done of ${list.size} complete", Modifier.padding(top = 4.dp))
        if (signInNeeded) {
            Btn("Sign in again to keep syncing", Modifier.fillMaxWidth().padding(top = 20.dp)) { vm.push(Route.SignIn) }
        }
        Spacer(Modifier.height(18.dp))
        val card = when {
            data.habits.isEmpty() -> "none"
            list.isEmpty() -> "free"
            next == null -> "done"
            else -> next.habit.id
        }
        AnimatedContent(card to next, contentKey = { it.first }, transitionSpec = { Motion.swap() }, label = "next") { (shown, up) -> when (shown) {
            "none" -> EmptyCard("No habits yet", "Add the first one and choose how firmly it should remind you.") {
                Btn("New habit", Modifier.fillMaxWidth(), Tone.Main, onClick = vm::newHabit)
            }
            "free" -> EmptyCard("Nothing scheduled today", "Enjoy the day off.")
            "done" -> EmptyCard("Nothing left today", "Every habit has a result.")
            else -> up?.let { NextCard(vm, data, it, minutes) }
        } }
        Spacer(Modifier.height(8.dp))
        for (o in list) {
            HabitRow(o, data, { vm.push(Route.Detail(o.habit.id)) }) {
                when {
                    o.status != Status.Open -> vm.setStatus(o.habit, today, Status.Open)
                    // The tick only marks it. Opening the linked app is what the bigger buttons are for.
                    else -> vm.complete(o.habit, today, openApp = false)
                }
            }
        }
    }
}

@Composable
private fun EmptyCard(title: String, text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().border(1.dp, Colors.Champagne, RoundedCornerShape(26.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Title(title, 22.sp)
        Muted(text)
        action()
    }
}

@Composable
private fun NextCard(vm: MainViewModel, data: Snapshot, o: Occurrence, minutes: Int) {
    val habit = o.habit
    val kind = data.kindOf(habit)
    Column(Modifier.fillMaxWidth().border(1.dp, tint(kind?.color), RoundedCornerShape(26.dp)).padding(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(kind)
            Column {
                Text(kind?.name ?: "No category", color = tint(kind?.color))
                Muted(if (habit.time <= minutes) "Due now" else "Next, ${untilText(habit.time - minutes)}")
            }
        }
        Title(habit.title, 22.sp, Modifier.padding(top = 10.dp, bottom = 4.dp))
        Muted(habit.failAt?.let { "Fails at ${hm(it)}, ${untilText(it - minutes)}" } ?: "No fail time")
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn(completeLabel(habit), Modifier.weight(1f), Tone.Main) { vm.complete(habit, o.date) }
            Btn("Details", Modifier.weight(1f)) { vm.push(Route.Detail(habit.id)) }
        }
    }
}

/** The linked app's name, or null if there is none on this phone. */
@Composable
fun rememberAppName(packageName: String?): String? {
    val context = LocalContext.current
    return remember(packageName) { LinkedApp.name(context, packageName) }
}

@Composable
fun completeLabel(habit: Habit): String =
    if (habit.proof == Proof.Photo) "Take photo" else rememberAppName(habit.openApp)?.let { "Open $it" } ?: "Mark complete"
