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
import androidx.compose.animation.AnimatedContent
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
import com.habitlock.app.data.Snapshot
import com.habitlock.core.model.*
import com.habitlock.core.schedule.*
import java.time.LocalDate
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun HistoryScreen(vm: MainViewModel, data: Snapshot) {
    val (_, today) = rememberNow()
    val schedule = remember(today) { Schedule() }
    val day = vm.historyDay
    val month = YearMonth.from(day)
    fun show(target: YearMonth) { vm.historyDay = minOf(target.atEndOfMonth(), today).let { if (YearMonth.from(today) == target) today else it } }

    Page {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val year = if (month.year == today.year) "" else " ${month.year}"
            Title(month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + year, 28.sp, Modifier.weight(1f))
            MonthArrow("Previous month", true) { show(month.minusMonths(1)) }
            MonthArrow("Next month", month < YearMonth.from(today), flip = true) { show(month.plusMonths(1)) }
        }
        Row { DAY_NAMES.forEach { Muted(it, Modifier.weight(1f), TextAlign.Center) } }
        AnimatedContent(month, transitionSpec = { Motion.drift(targetState > initialState) }, label = "month") { month -> Column {
        val lead = month.atDay(1).dayOfWeek.value - 1
        for (week in 0 until (lead + month.lengthOfMonth() + 6) / 7) {
            Row(Modifier.padding(top = 4.dp)) {
                for (cell in 0 until 7) {
                    val number = week * 7 + cell - lead + 1
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (number in 1..month.lengthOfMonth()) {
                            val date = month.atDay(number)
                            val list = if (date > today) emptyList() else schedule.occurrences(data.habits, data.entries, date)
                            DayCell(number, list, date == day, date <= today) { vm.historyDay = date }
                        }
                    }
                }
            }
        }
        } }

        val list = schedule.occurrences(data.habits, data.entries, day)
        val label = if (day == today) "Today" else day.short()
        Section(if (list.isEmpty()) label else "$label: ${list.count { it.status == Status.Done }} of ${list.size} complete")
        AnimatedContent(day to list, contentKey = { it.first }, transitionSpec = { Motion.swap() }, label = "day") { (_, shown) -> Column {
            if (shown.isEmpty()) Muted("Nothing was scheduled.")
            shown.forEach { o -> HabitRow(o, data, { vm.push(Route.Detail(o.habit.id)) }, null) }
        } }

        Section(if (month == YearMonth.from(today)) "This month by category" else "Month by category")
        val stats = remember(data, month) { statsByCategory(data.categories, data.habits, data.entries.values, month) }
        if (stats.isEmpty()) Muted("Results show here after the first day.")
        for (s in stats) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Meter(s.category, s.tally, nested = false)
                s.subcategories.forEach { (sub, tally) -> Meter(sub, tally, nested = true) }
            }
            Hairline()
        }
    }
}

@Composable
private fun MonthArrow(label: String, enabled: Boolean, flip: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(if (flip) "M9 5L16 12L9 19" else Glyphs.BACK, if (enabled) Colors.Champagne else Colors.Hair) }
}

@Composable
private fun DayCell(number: Int, list: List<Occurrence>, chosen: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val share = if (list.isEmpty()) 0f else list.count { it.status == Status.Done } / list.size.toFloat()
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(fading(Colors.Champagne.copy(alpha = if (chosen) .2f else 0f)))
            .clickable(enabled, role = Role.Button, onClick = onClick).semantics { selected = chosen },
        contentAlignment = Alignment.Center,
    ) {
        if (enabled) Canvas(Modifier.size(37.dp)) {
            if (list.isNotEmpty()) drawCircle(Colors.Champagne.copy(alpha = .3f), style = Stroke(1.dp.toPx()))
            if (share > 0) drawArc(Colors.Champagne, -90f, 360 * share, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        Text("$number", color = if (enabled) Colors.Ink else Colors.Mute.copy(alpha = .6f), fontSize = 14.sp)
    }
}

@Composable
private fun Meter(kind: Category, tally: Tally, nested: Boolean) {
    val color = tint(kind.color)
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (nested) 40.dp else 50.dp).padding(start = if (nested) 20.dp else 0.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val text = if (nested) Colors.Mute else Colors.Ink
        val size = if (nested) 14.sp else 16.sp
        Badge(kind, if (nested) 30.dp else 40.dp)
        Text(kind.name, Modifier.width(if (nested) 82.dp else 92.dp), color = text, fontSize = size, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color(0xFF2A2725))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(growing(tally.percent / 100f)).background(color))
        }
        Text("${tally.percent}%", Modifier.width(44.dp), color = text, fontSize = size, textAlign = TextAlign.End)
    }
}
