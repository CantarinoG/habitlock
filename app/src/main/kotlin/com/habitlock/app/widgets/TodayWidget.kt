package com.habitlock.app.widgets

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.unit.ColorProvider
import com.habitlock.app.MainActivity
import com.habitlock.app.R
import com.habitlock.app.container
import com.habitlock.app.data.Snapshot
import com.habitlock.app.photo.CaptureActivity
import com.habitlock.app.reminders.LinkedApp
import com.habitlock.app.ui.Colors
import com.habitlock.app.ui.Glyphs
import com.habitlock.app.ui.hm
import com.habitlock.app.ui.tint
import com.habitlock.core.model.Proof
import com.habitlock.core.model.Status
import com.habitlock.core.schedule.Occurrence
import com.habitlock.core.schedule.Schedule
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/** The next habit with its button, and the rest of the day below. */
class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.container
        val first = container.habits.snapshot()
        Widgets.now.value = System.currentTimeMillis()
        provideContent {
            val data by container.habits.data.collectAsState(first)
            val now by Widgets.now.collectAsState()
            TodayContent(data, now, container.schedule)
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = TodayWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // Sets the time for the next redraw.
        context.container.run { scope.launch { reminders.refresh() } }
    }
}

@Composable
fun TodayContent(data: Snapshot, now: Long, schedule: Schedule) {
    val context = LocalContext.current
    val today = schedule.dateOf(now)
    val day = Day(schedule.occurrences(data.habits, data.entries, today))
    val app = Intent(context, MainActivity::class.java)
    Frame {
        Row(GlanceModifier.fillMaxWidth().height(HEAD).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.defaultWeight().fillMaxHeight().clickable(actionStartActivity(app)), verticalAlignment = Alignment.CenterVertically) {
                Line("Today", GlanceModifier.defaultWeight(), size = 20)
                if (day.total > 0) Line("${day.done} of ${day.total} done", color = Colors.Mute, size = 14)
            }
            Box(
                GlanceModifier.size(HEAD).clickable(actionStartActivity(Intent(app).putExtra(MainActivity.EXTRA_NEW, true))),
                contentAlignment = Alignment.Center,
            ) { Glyph(Glyphs.PLUS, Colors.Champagne, 24.dp, "New habit") }
        }
        Box(GlanceModifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            val next = day.next
            Box(
                GlanceModifier.fillMaxWidth().height(CARD)
                    .background(ImageProvider(R.drawable.widget_outline), colorFilter = ColorFilter.tint(ColorProvider(tint(next?.let { data.kindOf(it.habit)?.color })))),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (next != null) Next(next, data, (now - schedule.millis(today, 0)) / Schedule.MINUTE)
                else Column(GlanceModifier.fillMaxWidth().padding(horizontal = 16.dp).clickable(actionStartActivity(app))) {
                    Line(if (data.habits.isEmpty()) "No habits yet" else if (day.total == 0) "Nothing scheduled today" else "Nothing left today")
                    Line(if (data.habits.isEmpty()) "Add the first one with +" else if (day.total == 0) "Enjoy the day off." else "Every habit has a result.", color = Colors.Mute, size = 14)
                }
            }
        }
        Spacer(GlanceModifier.height(GAP))
        val height = rowHeight(LocalSize.current.height)
        LazyColumn(GlanceModifier.defaultWeight().fillMaxWidth()) {
            items(day.rest, { it.habit.id.hashCode().toLong() }) { Row(it, data, height) }
        }
    }
}

private val HEAD = 44.dp
private val CARD = 54.dp
private val GAP = 4.dp

/** Phones differ in how high a row of icons is, so the rows stretch a little to end with a whole habit. */
fun rowHeight(widget: Dp): Dp {
    val room = widget - HEAD - CARD - GAP
    return (room / (room / 50.dp).roundToInt().coerceAtLeast(1)).coerceIn(40.dp, 60.dp)
}

@Composable
private fun Next(o: Occurrence, data: Snapshot, minutes: Long) {
    val context = LocalContext.current
    val habit = o.habit
    val linked = habit.openApp?.takeIf { LinkedApp.name(context, it) != null }
    val (label, action) = when {
        habit.proof == Proof.Photo -> "Photo" to actionStartActivity(CaptureActivity.intent(context, habit.id, o.date))
        linked != null -> "Open" to actionStartActivity(LinkedApp.intent(context, habit.id, o.date, linked))
        else -> "Done" to setDone(o, true)
    }
    Row(GlanceModifier.fillMaxWidth().fillMaxHeight().padding(start = 7.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(GlanceModifier.defaultWeight().fillMaxHeight().clickable(openHabit(context, o)), verticalAlignment = Alignment.CenterVertically) {
            Badge(data.kindOf(habit), 40.dp)
            Spacer(GlanceModifier.width(12.dp))
            Column {
                Line(habit.title)
                Line((if (habit.time <= minutes) "Due now" else "At ${hm(habit.time)}") + habit.failAt?.let { ", fails ${hm(it)}" }.orEmpty(), color = Colors.Mute, size = 14)
            }
        }
        Spacer(GlanceModifier.width(8.dp))
        Box(
            GlanceModifier.width(78.dp).height(44.dp).background(ImageProvider(R.drawable.widget_button)).clickable(action),
            contentAlignment = Alignment.Center,
        ) { Line(label, color = Colors.OnChampagne, bold = true) }
    }
}

@Composable
private fun Row(o: Occurrence, data: Snapshot, height: Dp) {
    val context = LocalContext.current
    val habit = o.habit
    val kind = data.kindOf(habit)
    // The circle does what it does in the app: it marks a linked habit without opening the app.
    val tick = if (o.status == Status.Open && habit.proof == Proof.Photo) actionStartActivity(CaptureActivity.intent(context, habit.id, o.date))
        else setDone(o, o.status == Status.Open)
    Column(GlanceModifier.fillMaxWidth().height(height).padding(start = 14.dp, end = 6.dp)) {
        Hair()
        Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.defaultWeight().fillMaxHeight().clickable(openHabit(context, o)), verticalAlignment = Alignment.CenterVertically) {
                Badge(kind, 36.dp)
                Spacer(GlanceModifier.width(12.dp))
                Column {
                    val failed = o.status == Status.Failed
                    Line(habit.title, color = if (failed) Colors.Mute else Colors.Ink, struck = failed)
                    val state = when (o.status) {
                        Status.Open -> habit.failAt?.let { ", fails at ${hm(it)}" }.orEmpty()
                        Status.Done -> ", done"
                        Status.Failed -> ", failed"
                        Status.Waiting -> ", waiting for check"
                    }
                    Line(hm(habit.time) + state, color = Colors.Mute, size = 14)
                }
            }
            Box(GlanceModifier.width(44.dp).fillMaxHeight().clickable(tick), contentAlignment = Alignment.Center) {
                Image(
                    ImageProvider(Pictures.mark(context, o.status, tint(kind?.color), 26.dp)),
                    (if (o.status == Status.Open) "Complete " else "Reopen ") + habit.title, GlanceModifier.size(26.dp),
                )
            }
        }
    }
}

private fun openHabit(context: Context, o: Occurrence): Action =
    actionStartActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_HABIT, o.habit.id))

private fun setDone(o: Occurrence, done: Boolean): Action =
    actionRunCallback<SetDone>(actionParametersOf(SetDone.HABIT to o.habit.id, SetDone.DATE to o.date.toString(), SetDone.DONE to done))

class SetDone : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val habit = parameters[HABIT] ?: return
        val date = LocalDate.parse(parameters[DATE] ?: return)
        val done = parameters[DONE] ?: return
        val habits = context.container.habits
        // A second tap can arrive before the first one shows.
        val open = (habits.snapshot().entry(habit, date)?.status ?: Status.Open) == Status.Open
        if (open == done) habits.setStatus(habit, date, if (done) Status.Done else Status.Open)
        context.container.reminders.refresh()
    }

    companion object {
        val HABIT = ActionParameters.Key<String>("habit")
        val DATE = ActionParameters.Key<String>("date")
        val DONE = ActionParameters.Key<Boolean>("done")
    }
}
