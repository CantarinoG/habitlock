package com.habitlock.app.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import com.habitlock.app.container
import com.habitlock.app.data.Snapshot
import com.habitlock.app.ui.Colors
import com.habitlock.app.ui.Glyphs
import com.habitlock.app.ui.tint
import com.habitlock.core.model.Category
import com.habitlock.core.schedule.Schedule
import com.habitlock.core.schedule.Tally
import com.habitlock.core.schedule.days
import com.habitlock.core.schedule.perfectDays
import com.habitlock.core.schedule.progress
import com.habitlock.core.schedule.settled
import kotlinx.coroutines.launch

/** Percentages of one category and its subcategories. Tapping one shows its days, in the widget itself. */
class StatsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.container
        val first = container.habits.snapshot()
        val setup = Intent(context, StatsSetupActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, GlanceAppWidgetManager(context).getAppWidgetId(id))
        Widgets.now.value = System.currentTimeMillis()
        provideContent {
            val data by container.habits.data.collectAsState(first)
            val now by Widgets.now.collectAsState()
            StatsContent(data, now, container.schedule, currentState(CATEGORY), currentState(SHOWN), currentState(SPAN) ?: 0, setup)
        }
    }

    companion object {
        val CATEGORY = stringPreferencesKey("category")

        /** The category or subcategory whose days are open, and how many of them. No days means the percentages. */
        val SHOWN = stringPreferencesKey("shown")
        val SPAN = intPreferencesKey("span")
    }
}

class StatsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = StatsWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        context.container.run { scope.launch { reminders.refresh() } }
    }
}

private fun Snapshot.habitsIn(kind: Category) = habits.filter { (if (kind.parentId == null) it.categoryId else it.subcategoryId) == kind.id }

@Composable
fun StatsContent(data: Snapshot, now: Long, schedule: Schedule, categoryId: String?, shownId: String?, span: Int, setup: Intent) {
    val category = data.category(categoryId)
    if (category == null) return Frame {
        Column(
            GlanceModifier.fillMaxSize().clickable(actionStartActivity(setup)),
            verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Line("Choose a category", size = 18)
            Line("Tap to pick what this widget shows", color = Colors.Mute, size = 14)
        }
    }
    // A subcategory can be deleted while its days are open.
    val shown = data.category(shownId)?.takeIf { it.id == category.id || it.parentId == category.id }
    if (span > 0 && shown != null) Days(shown, data, now, schedule, span) else Percentages(category, data, now, schedule)
}

@Composable
private fun Percentages(category: Category, data: Snapshot, now: Long, schedule: Schedule) {
    val subs = data.children(category.id).filter { data.habitsIn(it).isNotEmpty() }
    val room = (LocalSize.current.height - 14.dp - TOTAL) / 3
    val height = room.takeIf { it in 34.dp..48.dp } ?: 42.dp
    Frame(GlanceModifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)) {
        Kind(category, data, now, schedule, TOTAL, total = true)
        LazyColumn(GlanceModifier.defaultWeight().fillMaxWidth()) {
            items(subs, { it.id.hashCode().toLong() }) {
                Column(GlanceModifier.fillMaxWidth().height(height)) {
                    Hair()
                    Kind(it, data, now, schedule, height - 1.dp, total = false)
                }
            }
        }
    }
}

private val TOTAL = 60.dp
private fun Tally.text() = if (total == 0) "–" else "$percent%"

@Composable
private fun Kind(kind: Category, data: Snapshot, now: Long, schedule: Schedule, height: Dp, total: Boolean) {
    val month = schedule.days(data.habitsIn(kind), data.entries, schedule.dateOf(now), 30)
    Row(GlanceModifier.fillMaxWidth().height(height), verticalAlignment = Alignment.CenterVertically) {
        Row(GlanceModifier.defaultWeight().fillMaxHeight().clickable(show(kind, 30)), verticalAlignment = Alignment.CenterVertically) {
            Badge(kind, if (total) 40.dp else 32.dp)
            Spacer(GlanceModifier.width(10.dp))
            Line(kind.name)
        }
        // One day has nothing to plot, so today opens the week it ends.
        Cell("Today", progress(month.last()), 88.dp, total, show(kind, 7)) { text ->
            Line(text, GlanceModifier.fillMaxWidth(), if (total) tint(kind.color) else Colors.Ink, if (total) 30 else 18, bold = true, end = true)
        }
        for (days in listOf(7, 30)) Cell("$days days", settled(month.takeLast(days).flatten()), 60.dp, total, show(kind, days)) { text ->
            Line(text, GlanceModifier.fillMaxWidth(), Colors.Mute, end = true)
        }
    }
}

@Composable
private fun Cell(title: String, tally: Tally, width: Dp, titled: Boolean, action: Action, number: @Composable (String) -> Unit) {
    Column(GlanceModifier.width(width).fillMaxHeight().padding(end = 6.dp).clickable(action), verticalAlignment = Alignment.CenterVertically) {
        if (titled) Line(title, GlanceModifier.fillMaxWidth(), if (title == "Today") Colors.Ink else Colors.Mute, 14, end = true)
        number(tally.text())
    }
}

@Composable
private fun Days(kind: Category, data: Snapshot, now: Long, schedule: Schedule, span: Int) {
    val today = schedule.dateOf(now)
    val all = schedule.days(data.habitsIn(kind), data.entries, today, 365)
    val days = all.takeLast(span)
    val tally = settled(days.flatten())
    val before = settled(all.dropLast(span).takeLast(span).flatten())
    val color = tint(kind.color)
    val size = LocalSize.current
    Frame(GlanceModifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp)) {
        Row(GlanceModifier.fillMaxWidth().height(44.dp).clickable(show(kind, 0)), verticalAlignment = Alignment.CenterVertically) {
            Box(GlanceModifier.width(34.dp).fillMaxHeight(), contentAlignment = Alignment.CenterStart) { Glyph(Glyphs.BACK, color, 24.dp, "Back to the percentages") }
            Column(GlanceModifier.defaultWeight()) {
                Line(kind.name)
                Line("Last $span days, ${tally.done} of ${tally.total}", color = Colors.Mute, size = 14)
            }
            Line(tally.text(), size = 30)
        }
        Spacer(GlanceModifier.height(4.dp))
        val width = size.width - 32.dp
        val height = (size.height - 92.dp).coerceIn(48.dp, 400.dp)
        Image(ImageProvider(Pictures.graph(LocalContext.current, days, today, color, width, height)), "Share done on each day", GlanceModifier.size(width, height))
        Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            val run = perfectDays(all)
            Line("$run perfect ${if (run == 1) "day" else "days"} in a row", GlanceModifier.defaultWeight(), size = 14)
            if (before.total > 0) Line("${before.percent}% the $span days before", color = Colors.Mute, size = 14)
        }
    }
}

private fun show(kind: Category, span: Int): Action = actionRunCallback<ShowDays>(actionParametersOf(ShowDays.KIND to kind.id, ShowDays.SPAN to span))

class ShowDays : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) {
            it[StatsWidget.SHOWN] = parameters[KIND] ?: return@updateAppWidgetState
            it[StatsWidget.SPAN] = parameters[SPAN] ?: 0
        }
        StatsWidget().update(context, glanceId)
    }

    companion object {
        val KIND = ActionParameters.Key<String>("kind")
        val SPAN = ActionParameters.Key<Int>("span")
    }
}
