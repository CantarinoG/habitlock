package com.habitlock.app.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.habitlock.app.R
import com.habitlock.app.ui.Colors
import com.habitlock.app.ui.DRAWINGS
import com.habitlock.app.ui.Glyphs
import com.habitlock.app.ui.tint
import com.habitlock.core.model.Category
import com.habitlock.core.model.Status
import java.time.LocalDate

@Composable
fun Frame(modifier: GlanceModifier = GlanceModifier, content: @Composable ColumnScope.() -> Unit) {
    GlanceTheme {
        Column(
            // The drawable rounds the corners before Android 12, where cornerRadius does nothing.
            GlanceModifier.fillMaxSize().appWidgetBackground().background(ImageProvider(R.drawable.widget_background)).cornerRadius(26.dp).then(modifier),
            content = content,
        )
    }
}

@Composable
fun Line(
    text: String, modifier: GlanceModifier = GlanceModifier, color: Color = Colors.Ink, size: Int = 16, bold: Boolean = false,
    end: Boolean = false, struck: Boolean = false,
) {
    // The space is fixed, so very large system text only grows this far.
    val scale = LocalContext.current.resources.configuration.fontScale
    Text(
        text, modifier, maxLines = 1,
        style = TextStyle(
            ColorProvider(color), (size * minOf(scale, 1.1f) / scale).sp, if (bold) FontWeight.Medium else FontWeight.Normal,
            textAlign = if (end) TextAlign.End else TextAlign.Start, textDecoration = if (struck) TextDecoration.LineThrough else null,
        ),
    )
}

@Composable
fun Hair() = Box(GlanceModifier.fillMaxWidth().height(1.dp).background(ColorProvider(Colors.Hair))) {}

@Composable
fun Badge(kind: Category?, size: Dp) =
    Image(ImageProvider(Pictures.badge(LocalContext.current, kind?.icon, tint(kind?.color), size)), null, GlanceModifier.size(size))

@Composable
fun Glyph(path: String, color: Color, size: Dp, description: String? = null) =
    Image(ImageProvider(Pictures.glyph(LocalContext.current, path, color, size)), description, GlanceModifier.size(size))

/** Widgets cannot draw, so the app's drawings reach them as pictures. */
object Pictures {
    private val kept = LruCache<String, Bitmap>(60)

    private fun make(context: Context, key: String, width: Dp, height: Dp, draw: Canvas.(density: Float) -> Unit): Bitmap {
        val density = context.resources.displayMetrics.density
        val w = (width.value * density).toInt().coerceAtLeast(1)
        val h = (height.value * density).toInt().coerceAtLeast(1)
        return kept["$key $w $h"] ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).draw(density); kept.put("$key $w $h", it) }
    }

    private fun pen(color: Color, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb(); style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun ink(color: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toArgb() }

    fun badge(context: Context, icon: String?, color: Color, size: Dp) = make(context, "badge $icon ${color.toArgb()}", size, size) { density ->
        val side = width.toFloat()
        drawRoundRect(RectF(0f, 0f, side, side), side / 3, side / 3, ink(color.copy(alpha = .17f).compositeOver(Colors.Black)))
        val scale = side * .68f / 200
        translate(side * .16f, side * .16f)
        scale(scale, scale)
        val pen = pen(color, 1.4f * density / scale)
        (DRAWINGS[icon] ?: DRAWINGS.getValue("Leaf")).forEach { drawPath(PathParser.createPathFromPathData(it), pen) }
    }

    fun glyph(context: Context, path: String, color: Color, size: Dp) = make(context, "glyph $path ${color.toArgb()}", size, size) {
        scale(width / 24f, width / 24f)
        drawPath(PathParser.createPathFromPathData(path), pen(color, 1.7f))
    }

    fun mark(context: Context, status: Status, color: Color, size: Dp) = make(context, "mark $status ${color.toArgb()}", size, size) { density ->
        val middle = width / 2f
        val line = 1.5f * density
        val shown = if (status == Status.Failed) Colors.Fail else color
        drawCircle(middle, middle, middle - line / 2, if (status == Status.Done) ink(shown) else pen(shown, line))
        if (status == Status.Waiting) drawCircle(middle, middle, middle * .3f, ink(shown))
        if (status != Status.Done && status != Status.Failed) return@make
        translate(middle * .32f, middle * .32f)
        scale(middle * 1.36f / 24, middle * 1.36f / 24)
        if (status == Status.Done) drawPath(PathParser.createPathFromPathData(Glyphs.CHECK), pen(Colors.OnChampagne, 2.2f))
        else drawPath(PathParser.createPathFromPathData(Glyphs.X), pen(Colors.Fail, 2.2f))
    }

    /** One bar for each day up to [today]: as high as its share done, dimmer unless all was, a red foot if nothing was. */
    fun graph(context: Context, days: List<List<Status>>, today: LocalDate, color: Color, width: Dp, height: Dp) =
        make(context, "graph $days $today ${color.toArgb()}", width, height) { density ->
            val week = days.size <= 7
            val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Colors.Mute.toArgb(); textSize = 12.5f * density }
            // Room for the outline around today.
            val edge = 2 * density
            val bottom = this.height - 19 * density
            val gap = (if (week) 10 else 4) * density
            val bar = (this.width - 2 * edge - gap * (days.size - 1)) / days.size
            val round = minOf(4 * density, bar / 2)
            days.forEachIndexed { i, day ->
                val left = edge + i * (bar + gap)
                val done = day.count { it == Status.Done }
                val slot = RectF(left, edge, left + bar, bottom)
                if (day.isNotEmpty()) {
                    drawRoundRect(slot, round, round, ink(Color(0xFF1F1C1A)))
                    if (done > 0) {
                        val fill = RectF(slot).apply { top = bottom - (bottom - edge) * done / day.size }
                        drawRoundRect(fill, round, round, ink(if (done == day.size) color else color.copy(alpha = .6f).compositeOver(Colors.Black)))
                    } else if (Status.Failed in day) {
                        drawRect(left, bottom - 3 * density, left + bar, bottom, ink(Colors.Fail))
                    }
                    if (i == days.lastIndex) {
                        slot.inset(-1.2f * density, -1.2f * density)
                        drawRoundRect(slot, round * 1.2f, round * 1.2f, pen(Colors.Mute, density))
                    }
                }
                if (week) {
                    label.textAlign = Paint.Align.CENTER
                    val letter = "MTWTFSS"[today.minusDays((days.lastIndex - i).toLong()).dayOfWeek.value - 1]
                    drawText("$letter", left + bar / 2, this.height - 4 * density, label)
                }
            }
            if (!week) {
                drawText("${days.size} days ago", 0f, this.height - 4 * density, label)
                label.textAlign = Paint.Align.RIGHT
                drawText("Today", this.width.toFloat(), this.height - 4 * density, label)
            }
        }
}
