package com.habitlock.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.habitlock.core.model.Category
import com.habitlock.core.model.Status
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime

private fun parse(data: String): Path = PathParser().parsePathString(data).toPath()

/** A one-line drawing. [progress] traces the strokes from nothing (0) to complete (1). */
@Composable
fun Drawing(name: String, color: Color, size: Dp, modifier: Modifier = Modifier, stroke: Dp = 1.5.dp, progress: Float = 1f) {
    val paths = remember(name) { (DRAWINGS[name] ?: DRAWINGS.getValue("Leaf")).map(::parse) }
    Canvas(modifier.size(size)) {
        val factor = this.size.width / 200f
        val style = Stroke(stroke.toPx() / factor, cap = StrokeCap.Round, join = StrokeJoin.Round)
        scale(factor, Offset.Zero) {
            for (path in paths) {
                val shown = if (progress >= 1f) path else Path().also {
                    val measure = PathMeasure().apply { setPath(path, false) }
                    measure.getSegment(0f, measure.length * progress, it, true)
                }
                drawPath(shown, color, style = style)
            }
        }
    }
}

/** The drawing tracing itself over and over, while something is being checked. */
@Composable
fun BusyDrawing(name: String, color: Color, size: Dp) {
    val progress by rememberInfiniteTransition(label = "busy")
        .animateFloat(0.02f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "trace")
    Drawing(name, color, size, stroke = 2.dp, progress = progress.coerceAtMost(.999f))
}

@Composable
fun Glyph(data: String, color: Color = Colors.Champagne, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val path = remember(data) { parse(data) }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, Offset.Zero) {
            drawPath(path, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun Badge(kind: Category?, size: Dp = 48.dp, modifier: Modifier = Modifier) {
    val color = fading(tint(kind?.color))
    Box(
        modifier.size(size).clip(RoundedCornerShape(size / 3)).background(color.copy(alpha = .17f).compositeOver(Colors.Black)),
        contentAlignment = Alignment.Center,
    ) { Drawing(kind?.icon ?: "Leaf", color, size * .68f, stroke = if (size > 80.dp) 1.8.dp else 1.4.dp) }
}

enum class Tone { Main, Plain, Quiet }

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Plain, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val background = when (tone) { Tone.Main -> Colors.Champagne; Tone.Plain -> Colors.Pill; Tone.Quiet -> Color.Transparent }
    val color = when {
        danger -> Colors.Fail
        tone == Tone.Main -> Colors.OnChampagne
        tone == Tone.Quiet -> Colors.Mute
        else -> Colors.Ink
    }
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .97f else 1f, tween(Motion.QUICK), label = "press")
    Box(
        modifier.graphicsLayer { scaleX = press; scaleY = press }.heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(background.copy(alpha = background.alpha * if (enabled) 1f else .5f))
            .clickable(touch, LocalIndication.current, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontWeight = if (tone == Tone.Main) FontWeight.Medium else FontWeight.Normal, textAlign = TextAlign.Center) }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, color = Colors.Mute, fontSize = 14.sp, lineHeight = 20.sp, textAlign = align)

@Composable
fun Title(text: String, size: TextUnit = 28.sp, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, fontSize = size, lineHeight = size * 1.15f, textAlign = align)

@Composable
fun Section(text: String) = Text(text, Modifier.padding(top = 30.dp, bottom = 10.dp), fontSize = 18.sp)

@Composable
fun Hairline() = Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Hair))

@Composable
fun BigClock(minutes: Int, date: LocalDate, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(hm(minutes), style = TextStyle(fontSize = 60.sp, letterSpacing = 5.sp, fontFeatureSettings = "tnum", color = Colors.Ink))
        Text(date.long(), Modifier.padding(top = 2.dp))
    }
}

/** Minutes after midnight and today's date, kept current. */
@Composable
fun rememberNow(): Pair<Int, LocalDate> {
    fun read() = LocalTime.now().let { it.hour * 60 + it.minute } to LocalDate.now()
    val now by produceState(read()) {
        while (true) {
            // Delays stand still while the phone sleeps, so a long one would leave an old time on screen.
            delay(1_000)
            value = read()
        }
    }
    return now
}

@Composable
fun Header(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.offset(x = (-12).dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = "Back" },
            contentAlignment = Alignment.Center,
        ) { Glyph(Glyphs.BACK, size = 26.dp) }
        Text(title, Modifier.weight(1f), fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun TextAction(text: String, color: Color = Colors.Ink, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fading(color)) }
}

@Composable
fun StatusMark(status: Status?, modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val color = fading(if (status == Status.Failed) Colors.Fail else Colors.Champagne)
    val fill by animateFloatAsState(if (status == Status.Done) 1f else 0f, Motion.normal(), label = "fill")
    Box(
        modifier.size(size).clip(CircleShape).background(color.copy(alpha = fill)).border(1.5.dp, color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(status, contentAlignment = Alignment.Center, label = "mark", transitionSpec = {
            (fadeIn(Motion.normal()) + scaleIn(Motion.normal(), .4f)) togetherWith fadeOut(tween(Motion.QUICK))
        }) { shown -> when (shown) {
            Status.Done -> Glyph(Glyphs.CHECK, Colors.OnChampagne, size * .7f)
            Status.Failed -> Glyph(Glyphs.X, Colors.Fail, size * .6f)
            Status.Waiting -> Box(Modifier.size(size * .3f).clip(CircleShape).background(color))
            else -> Unit
        } }
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String? = null, placeholder: String = "",
    minLines: Int = 1, singleLine: Boolean = minLines == 1, keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default, visual: VisualTransformation = VisualTransformation.None,
) {
    Column(modifier) {
        if (label != null) FieldLabel(label)
        BasicTextField(
            value, onChange,
            Modifier.fillMaxWidth().semantics { contentDescription = label ?: placeholder },
            textStyle = TextStyle(color = Colors.Ink, fontSize = 16.sp, lineHeight = 22.sp),
            cursorBrush = SolidColor(Colors.Champagne), minLines = minLines, singleLine = singleLine,
            keyboardOptions = keyboard, keyboardActions = actions, visualTransformation = visual,
        ) { inner ->
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Colors.Pill).padding(14.dp)) {
                if (value.isEmpty()) Text(placeholder, color = Colors.Mute.copy(alpha = .7f))
                inner()
            }
        }
    }
}

@Composable
fun FieldLabel(text: String) = Muted(text, Modifier.padding(top = 14.dp, bottom = 6.dp))

/** Looks like a [Field] but opens a picker. */
@Composable
fun PickerField(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier) {
        FieldLabel(label)
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.Pill)
                .clickable(role = Role.Button, onClickLabel = "Change $label", onClick = onClick).padding(14.dp),
        ) { Text(value) }
    }
}
