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
import androidx.compose.animation.core.animateDpAsState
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import com.habitlock.app.photo.Photos
import com.habitlock.app.photo.reasonText
import com.habitlock.core.ai.Verdict
import kotlinx.coroutines.launch
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import java.time.Instant
import java.time.ZoneOffset

private val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(vm: MainViewModel, data: Snapshot) {
    // Still drawn while it slides away after saving.
    val kept = remember { arrayOfNulls<Draft>(1) }
    vm.draft?.let { kept[0] = it }
    val d = kept[0] ?: return
    fun set(change: Draft.() -> Draft) { vm.draft = vm.draft?.change() }

    Page(vm.editScroll) {
        Header(if (d.copied) "Duplicate habit" else if (d.id == null) "New habit" else "Edit habit", vm::back)
        Field(d.title, { v -> set { copy(title = v.take(200)) } }, label = "Title", keyboard = sentences)
        Field(d.description, { v -> set { copy(description = v.take(2000)) } }, label = "Description", minLines = 2, keyboard = sentences)

        FieldLabel("Category")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            data.roots.forEach { c ->
                KindChip(c, c.id == d.categoryId) { set { copy(categoryId = c.id, subcategoryId = data.children(c.id).firstOrNull()?.id) } }
            }
        }
        if (data.roots.isEmpty()) Muted("None yet. Add one under Categories first.")
        FieldLabel("Subcategory")
        AnimatedContent(d.categoryId, transitionSpec = { Motion.swap() }, label = "subcategories") { categoryId ->
        val children = categoryId?.let(data::children).orEmpty()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            children.forEach { c -> KindChip(c, c.id == d.subcategoryId) { set { copy(subcategoryId = c.id) } } }
        }
        if (children.isEmpty()) Muted("None yet. Add some under Categories.")
        }

        Section("When")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DateField("Starts on", d.startDate, Modifier.weight(1f)) { v -> set { copy(startDate = v) } }
            // The reminder follows the habit time until it is given its own.
            TimeField("Time", d.time, Modifier.weight(1f)) { v -> set { copy(time = v, remindAt = if (remindAt == time) v else remindAt) } }
        }
        FieldLabel("Repeats on")
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            DAY_NAMES.forEachIndexed { i, name ->
                val on = d.days and (1 shl i) != 0
                Box(
                    Modifier.weight(1f).height(46.dp).clip(CircleShape).background(fading(Colors.Champagne.copy(alpha = if (on) .17f else 0f)))
                        .border(1.dp, fading(if (on) Colors.Champagne else Colors.Hair), CircleShape)
                        .clickable(role = Role.Checkbox) { set { copy(days = days xor (1 shl i)) } }
                        .semantics { contentDescription = name; selected = on },
                    contentAlignment = Alignment.Center,
                ) { Text(name.take(1), color = fading(if (on) Colors.Ink else Colors.Mute)) }
            }
        }

        Section("How it gets completed")
        Choice("I mark it myself", "One tap", d.proof == Proof.Manual && !d.opens, { set { copy(proof = Proof.Manual, opens = false) } })
        Choice("Photo checked by AI", "Gemini compares it with your prompt", d.proof == Proof.Photo, { set { copy(proof = Proof.Photo, opens = false) } }) {
            Field(
                d.prompt, { v -> set { copy(prompt = v.take(2000)) } }, label = "What should the photo prove?", minLines = 4,
                placeholder = "Check that the photo shows an empty water bottle.", keyboard = sentences,
            )
            PromptTester(vm, d)
        }
        Choice("Opening an app", "The reminder opens it and completes the habit", d.opens, { set { copy(proof = Proof.Manual, opens = true) } }) {
            PickerField("App", d.openApp?.let { rememberAppName(it) ?: "Not on this phone" } ?: "Choose an app") { vm.push(Route.PickApp) }
        }

        Section("How it reminds you")
        Muted("Pick one or more. They all start at this time.")
        TimeField("Remind me at", d.remindAt) { v -> set { copy(remindAt = v) } }
        Spacer(Modifier.height(10.dp))
        Choice("Notification", "A normal notification", Reminder.Notify in d.reminders, { set { toggle(Reminder.Notify) } }, several = true)
        Choice("Alarm", "Rings once, until you stop it", Reminder.Alarm in d.reminders, { set { toggle(Reminder.Alarm) } }, several = true)
        Choice("Repeating alarm", "Rings again until completed or failed", Reminder.Repeat in d.reminders, { set { toggle(Reminder.Repeat) } }, several = true) {
            Field(
                d.every, { v -> set { copy(every = v.filter(Char::isDigit).take(3)) } }, label = "Every (minutes)",
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        Choice("Block the phone", "Only essential apps open until completed or failed", Reminder.Block in d.reminders, { set { toggle(Reminder.Block) } }, several = true) {
            Btn("Choose essential apps", Modifier.fillMaxWidth().padding(top = 10.dp)) { vm.push(Route.Apps) }
        }

        Section("When it fails")
        Choice("At a set time", "Fails if not complete by then", d.fails, { set { copy(fails = true) } }) {
            TimeField("Fail at", d.failAt) { v -> set { copy(failAt = v) } }
        }
        Choice("Never on its own", "You can still mark it failed", !d.fails, { set { copy(fails = false) } })

        Btn("Save habit", Modifier.fillMaxWidth().padding(top = 26.dp), Tone.Main, onClick = vm::saveDraft)
        d.id?.let { id -> Btn("Delete habit", Modifier.fillMaxWidth().padding(top = 6.dp), Tone.Quiet, danger = true) { vm.deleteHabit(id) } }
    }
}

@Composable
private fun KindChip(kind: Category, chosen: Boolean, onClick: () -> Unit) {
    val color = tint(kind.color)
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp))
            .background(fading(if (chosen) color.copy(alpha = .12f).compositeOver(Colors.Black) else Colors.Black))
            .border(1.dp, fading(if (chosen) color else Colors.Hair), RoundedCornerShape(18.dp))
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = chosen }.padding(start = 6.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(kind, 36.dp)
        Text(kind.name, color = fading(if (chosen) Colors.Ink else Colors.Mute))
    }
}

@Composable
private fun Choice(title: String, text: String, chosen: Boolean, onClick: () -> Unit, several: Boolean = false, more: (@Composable ColumnScope.() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).clickable(role = if (several) Role.Checkbox else Role.RadioButton, onClick = onClick)
            .semantics { selected = chosen }.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (several) CheckBox(chosen) else {
            val ring by animateDpAsState(if (chosen) 6.dp else 1.5.dp, Motion.normal(), label = "ring")
            Box(Modifier.size(20.dp).border(ring, fading(if (chosen) Colors.Champagne else Colors.Mute), CircleShape))
        }
        Column { Text(title); Muted(text) }
    }
    if (more != null) Expanding(chosen, Modifier.padding(start = 34.dp, bottom = 18.dp), more)
    Hairline()
}

/** Square, to tell "any of these" apart from "one of these". */
@Composable
private fun CheckBox(checked: Boolean) {
    val fill = fading(Colors.Champagne.copy(alpha = if (checked) 1f else 0f))
    Box(
        Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(fill)
            .border(1.5.dp, fading(if (checked) Colors.Champagne else Colors.Mute), RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) { Glyph(Glyphs.CHECK, Colors.OnChampagne.copy(alpha = fill.alpha), 15.dp) }
}

/** Runs the unsaved prompt against any photo from the gallery. */
@Composable
private fun PromptTester(vm: MainViewModel, draft: Draft) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Verdict?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        result = null
        scope.launch {
            val jpeg = Photos.read(context, uri)
            if (jpeg == null) vm.say("Could not open this photo") else result = vm.tryPrompt(vm.draft ?: draft, jpeg)
            busy = false
        }
    }
    if (!settings.hasApiKey) Muted("Photo checks need a Gemini key. Add yours in Settings.", Modifier.padding(top = 10.dp))
    Btn(if (busy) "Checking" else "Test this prompt", Modifier.fillMaxWidth().padding(top = 10.dp), enabled = !busy) {
        if (draft.prompt.isBlank()) vm.say("Write what the photo should prove")
        else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    when (val r = result) {
        is Verdict.Accepted -> Text("Passes: ${r.note}", Modifier.padding(top = 10.dp))
        is Verdict.Rejected -> Text("Rejected: ${r.note}", Modifier.padding(top = 10.dp), color = Colors.Fail)
        is Verdict.Unavailable -> Muted(reasonText(r.reason), Modifier.padding(top = 10.dp))
        null -> Unit
    }
}

/** Material's dialogs, reached from a field that shows the current value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeField(label: String, value: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickerField(label, hm(value), modifier) { open = true }
    if (open) {
        val state = rememberTimePickerState(value / 60, value % 60, is24Hour = true)
        Dialog({ open = false }) {
            Column(Modifier.clip(RoundedCornerShape(28.dp)).background(Colors.Pill).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, Modifier.fillMaxWidth().padding(bottom = 16.dp), fontSize = 18.sp)
                TimePicker(state)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Cancel", Modifier.weight(1f), Tone.Quiet) { open = false }
                    Btn("Set", Modifier.weight(1f), Tone.Main) { onChange(state.hour * 60 + state.minute); open = false }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(label: String, value: LocalDate, modifier: Modifier = Modifier, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickerField(label, value.full(), modifier) { open = true }
    if (open) {
        // Material's date picker speaks UTC midnights.
        val state = rememberDatePickerState(value.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextAction("Set") {
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }
            },
            dismissButton = { TextAction("Cancel") { open = false } },
        ) { DatePicker(state) }
    }
}
