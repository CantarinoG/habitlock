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
import com.habitlock.app.data.Snapshot
import com.habitlock.core.model.*
import com.habitlock.core.schedule.*
import java.time.LocalDate
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization

private val names = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)

@Composable
fun CategoriesScreen(vm: MainViewModel, data: Snapshot) {
    Page {
        Title("Categories", modifier = Modifier.padding(vertical = 18.dp))
        for (c in data.roots) {
            val children = data.children(c.id)
            val count = data.habits.count { it.categoryId == c.id }
            val open = vm.openCategory == c.id
            KindRow(c, 18.sp, "$count habit${if (count == 1) "" else "s"}, ${children.size} subcategor${if (children.size == 1) "y" else "ies"}") {
                vm.openCategory = if (open) null else c.id
            }
            Expanding(open, Modifier.padding(start = 22.dp, bottom = 18.dp)) {
                children.forEach { s -> KindRow(s, 16.sp, null, "Change") { vm.push(Route.Look(s.id)) } }
                AddRow("New subcategory") { vm.addCategory(it, c) }
                Btn("Change ${c.name} icon and colour", Modifier.fillMaxWidth().padding(top = 6.dp), Tone.Quiet) { vm.push(Route.Look(c.id)) }
            }
            Hairline()
        }
        Section("New category")
        AddRow("Such as Home") { vm.addCategory(it, null) }
    }
}

@Composable
private fun KindRow(kind: Category, size: androidx.compose.ui.unit.TextUnit, detail: String?, action: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 66.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(kind)
        Column(Modifier.weight(1f)) {
            Text(kind.name, fontSize = size)
            if (detail != null) Muted(detail)
        }
        if (action != null) Muted(action)
    }
}

@Composable
private fun AddRow(placeholder: String, onAdd: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    fun add() { if (name.isNotBlank()) { onAdd(name); name = "" } }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(name, { name = it }, Modifier.weight(1f), placeholder = placeholder, keyboard = names, actions = KeyboardActions(onDone = { add() }))
        Btn("Add", onClick = ::add)
    }
}

@Composable
fun LookScreen(vm: MainViewModel, data: Snapshot, id: String) {
    // Still drawn while it slides away after being removed.
    val kept = remember { arrayOfNulls<Category>(1) }
    data.category(id)?.let { kept[0] = it }
    val kind = kept[0] ?: return
    val parent = data.category(kind.parentId)
    var name by remember { mutableStateOf(kind.name) }
    fun rename() { name.trim().takeIf { it.isNotEmpty() && it != kind.name }?.let { vm.saveCategory(kind.copy(name = it)) } }

    Page {
        Header(kind.name, { rename(); vm.back() })
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Badge(kind, 104.dp)
            Muted(parent?.let { "Subcategory of ${it.name}" } ?: "Category", Modifier.padding(top = 10.dp))
        }
        Field(name, { name = it.take(60) }, label = "Name", keyboard = names, actions = KeyboardActions(onDone = { rename() }))
        Section("Colour")
        Grid(PALETTE.keys.toList()) { color ->
            val chosen = color == kind.color
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, fading(if (chosen) tint(color) else tint(color).copy(alpha = 0f)), RoundedCornerShape(16.dp))
                    .clickable(role = Role.RadioButton) { vm.saveCategory(kind.copy(color = color)) }.semantics { selected = chosen }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(34.dp).background(tint(color), CircleShape))
                Text(color, color = if (chosen) Colors.Ink else Colors.Mute, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
            }
        }
        Section("Icon")
        Grid(DRAWINGS.keys.toList()) { icon ->
            val chosen = icon == kind.icon
            val color = fading(tint(kind.color))
            Box(
                Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(18.dp))
                    .background(fading(color.copy(alpha = if (chosen) .17f else 0f)))
                    .border(1.dp, fading(color.copy(alpha = if (chosen) 1f else 0f)), RoundedCornerShape(18.dp))
                    .clickable(role = Role.RadioButton) { vm.saveCategory(kind.copy(icon = icon)) }
                    .semantics { contentDescription = icon; selected = chosen },
                contentAlignment = Alignment.Center,
            ) { Drawing(icon, color, 40.dp) }
        }
        Btn("Done", Modifier.fillMaxWidth().padding(top = 28.dp), Tone.Main) { rename(); vm.back() }
        Btn("Remove ${if (parent == null) "category" else "subcategory"}", Modifier.fillMaxWidth().padding(top = 6.dp), Tone.Quiet, danger = true) {
            vm.removeCategory(kind)
        }
    }
}

@Composable
private fun <T> Grid(items: List<T>, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { Box(Modifier.weight(1f)) { cell(it) } } }
        }
    }
}
