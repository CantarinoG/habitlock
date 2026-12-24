package com.habitlock.app

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.habitlock.app.data.Snapshot
import com.habitlock.app.widgets.*
import com.habitlock.core.model.*
import com.habitlock.core.schedule.Schedule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

/** Draws the widgets the way a launcher would. The pictures end up in app/build/widgets. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "w392dp-h850dp-440dpi")
class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val schedule = Schedule(ZoneOffset.UTC)
    private val today = LocalDate.parse("2026-12-24")
    private fun at(hour: Int) = schedule.millis(today, 0) + hour * 3_600_000L

    private val kinds = listOf(
        Category("health", null, "Health", "Heart", "Rose", updatedAt = 0),
        Category("water", "health", "Water", "Water", "Mist", 0, updatedAt = 0),
        Category("food", "health", "Nutrition", "Nutrition", "Sage", 1, updatedAt = 0),
        Category("sleep", "health", "Sleep", "Sleep", "Iris", 2, updatedAt = 0),
        Category("unused", "health", "Unused", "Leaf", "Iris", 3, updatedAt = 0),
        Category("home", null, "Home", "House", "Copper", updatedAt = 0),
    )
    private fun habit(id: String, title: String, hour: Int, category: String, sub: String?, proof: Proof = Proof.Manual) =
        Habit(id, title, categoryId = category, subcategoryId = sub, startDate = "2026-11-01", time = hour * 60, failAt = (hour + 3) * 60, proof = proof, activeFrom = 0, updatedAt = 0)
    private val habits = listOf(
        habit("a", "Drink a glass of water", 7, "health", "water"), habit("b", "Make the bed", 8, "home", null, Proof.Photo),
        habit("c", "Take vitamins", 9, "health", "food"), habit("d", "Lights out", 20, "health", "sleep"),
    )
    private val missed = mapOf("a" to setOf(18, 26), "b" to setOf(8), "c" to setOf(7, 12, 23, 26), "d" to setOf(6, 9, 14, 20, 21, 26, 28))
    private val entries = (1..59).flatMap { back ->
        habits.map { Entry.of(it.id, today.minusDays(back.toLong()), if (back in missed.getValue(it.id)) Status.Failed else Status.Done, 1) }
    } + Entry.of("a", today, Status.Done, 1)
    private val data = Snapshot(kinds, habits, entries.associateBy { it.id })

    private fun draw(name: String, height: Int = 200, content: @Composable () -> Unit): List<String> = runBlocking {
        val size = DpSize(356.dp, height.dp)
        val views = GlanceRemoteViews().compose(context, size, content = content).remoteViews
        val density = context.resources.displayMetrics.density
        val (w, h) = (size.width.value * density).toInt() to (size.height.value * density).toInt()
        // Lists only fill inside a widget host.
        val frame = AppWidgetHostView(context)
        frame.addView(views.apply(context, frame))
        repeat(2) {
            frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            frame.layout(0, 0, w, h)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { frame.draw(Canvas(it)) }
        File("build/widgets").mkdirs()
        File("build/widgets/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fun texts(v: View): List<String> = when (v) {
            is TextView -> listOf("${v.text}".also { t -> assertTrue("$name: '$t' is cut off", (v.layout?.getEllipsisCount(0) ?: 0) == 0) })
            is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
            else -> emptyList()
        }
        texts(frame)
    }

    @Test fun `today shows the next habit, then the others with open ones first`() {
        val texts = draw("today") { TodayContent(data, at(8), schedule) }
        assertEquals(listOf("Today", "1 of 4 done", "Make the bed", "Due now, fails 11:00", "Photo", "Take vitamins", "09:00, fails at 12:00", "Lights out", "20:00, fails at 23:00"), texts.take(9))
        assertTrue("one habit further down the list", texts.size <= 11)
    }

    @Test fun `today without anything left, without habits and stretched`() {
        val done = data.copy(entries = data.entries + habits.map { Entry.of(it.id, today, Status.Done, 2) }.associateBy { it.id })
        assertTrue("Nothing left today" in draw("today-done") { TodayContent(done, at(22), schedule) })
        assertTrue("No habits yet" in draw("today-empty") { TodayContent(Snapshot(), at(8), schedule) })
        assertTrue("Drink a glass of water" in draw("today-tall", 300) { TodayContent(data, at(8), schedule) })
    }

    @Test fun `stretched to four rows it shows six habits below the card`() {
        val more = habits + listOf(
            habit("e", "Walk for 20 minutes", 12, "health", null), habit("f", "Read ten pages", 19, "home", null), habit("g", "Water the plants", 17, "home", null),
        )
        val texts = draw("today-full", 420) { TodayContent(data.copy(habits = more), at(8), schedule) }
        assertEquals(6, more.count { it.title in texts.drop(5) })
        assertEquals("finished ones come last", "Drink a glass of water", texts[texts.size - 2])
    }

    private fun stats(name: String, shown: String?, span: Int, category: String? = "health", data: Snapshot = this.data) =
        draw(name) { StatsContent(data, at(8), schedule, category, shown, span, Intent(context, StatsSetupActivity::class.java)) }

    @Test fun `stats start with percentages of the category and what is in it`() {
        assertEquals(
            listOf("Health", "Today", "33%", "7 days", "95%", "30 days", "85%", "Water", "100%", "100%", "93%", "Nutrition", "0%", "100%", "86%", "Sleep", "0%", "83%", "76%"),
            stats("stats", null, 0),
        )
    }

    @Test fun `a percentage opens its days`() {
        assertEquals(listOf("Health", "Last 30 days, 75 of 88", "85%", "5 perfect days in a row", "100% the 30 days before"), stats("stats-30", "health", 30))
        assertEquals(listOf("Sleep", "Last 7 days, 5 of 6", "83%"), stats("stats-7", "sleep", 7).take(3))
    }

    @Test fun `stats survive a perfect day, no habits and a deleted category`() {
        val done = data.copy(entries = data.entries + habits.map { Entry.of(it.id, today, Status.Done, 2) }.associateBy { it.id })
        assertTrue("100%" in stats("stats-done", null, 0, data = done))
        assertTrue("–" in stats("stats-idle", null, 0, data = data.copy(habits = emptyList())))
        assertTrue("Choose a category" in stats("stats-gone", null, 0, category = "deleted"))
        assertEquals("falls back to the percentages", "Today", stats("stats-gone-sub", "deleted", 30)[1])
    }

    @Test fun `redraws when a habit becomes due and at midnight`() {
        assertEquals(at(9), nextRedraw(data, schedule, at(8)))
        assertEquals(at(24), nextRedraw(data, schedule, at(21)))
    }

    @Test fun `exactly two habits fit below the card on different phones`() {
        assertEquals(50.dp, rowHeight(202.dp))
        assertEquals(41.dp, rowHeight(184.dp))
        assertEquals("a stretched widget shows more of them", 49.5.dp, rowHeight(300.dp))
        assertEquals("six at four rows", 53.dp, rowHeight(420.dp))
        assertEquals("a tiny one still scrolls", 40.dp, rowHeight(110.dp))
    }
}
