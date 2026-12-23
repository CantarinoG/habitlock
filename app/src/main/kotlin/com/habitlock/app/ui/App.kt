package com.habitlock.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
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
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.Brush
import com.habitlock.app.account.Account
import com.habitlock.core.sync.SupabaseException

private data class Tab(val route: Route, val label: String, val glyph: String)

private val TABS = listOf(
    Tab(Route.Today, "Today", Glyphs.TODAY), Tab(Route.History, "History", Glyphs.HIST),
    Tab(Route.Categories, "Categories", Glyphs.CAT), Tab(Route.Settings, "Settings", Glyphs.SET),
)

@Composable
fun App(vm: MainViewModel) {
    val account by vm.account.collectAsState()
    val data by vm.data.collectAsState()
    Box(Modifier.fillMaxSize().background(Colors.Black)) {
        val snapshot = data
        val signedIn = if (account == Account.State.Loading || snapshot == null) null else account != Account.State.SignedOut
        AnimatedContent(signedIn, transitionSpec = { Motion.swap() }, label = "account") { shown ->
            when (shown) {
                null -> Unit
                false -> SignInScreen(vm)
                true -> snapshot?.let { SignedIn(vm, it) }
            }
        }
    }
}

@Composable
private fun SignedIn(vm: MainViewModel, data: Snapshot) {
    val route = vm.stack.last()
    val problem by vm.syncProblem.collectAsState()
    BackHandler(vm.stack.size > 1) { vm.back() }
    AnimatedContent(
        vm.stack, Modifier.fillMaxSize(), contentKey = { it.last() }, label = "screen",
        transitionSpec = {
            val from = TABS.indexOfFirst { it.route == initialState.last() }
            val to = TABS.indexOfFirst { it.route == targetState.last() }
            Motion.drift(forward = if (from >= 0 && to >= 0) to > from else targetState.size >= initialState.size)
        },
    ) { stack ->
        Box(Modifier.fillMaxSize().ignoreTouches(transition.targetState != EnterExitState.Visible)) { when (val shown = stack.last()) {
            Route.Today -> TodayScreen(vm, data, signInNeeded = problem == SupabaseException.Kind.SignedOut)
            Route.History -> HistoryScreen(vm, data)
            Route.Categories -> CategoriesScreen(vm, data)
            Route.Settings -> SettingsScreen(vm)
            Route.Habits -> HabitsScreen(vm, data)
            is Route.Detail -> DetailScreen(vm, data, shown.habitId)
            Route.Edit -> EditScreen(vm, data)
            is Route.Look -> LookScreen(vm, data, shown.categoryId)
            Route.Apps -> AppsScreen(vm)
            Route.PickApp -> PickAppScreen(vm)
            Route.SignIn -> SignInScreen(vm, onBack = vm::back)
        } }
    }
    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
        val tabs = TABS.any { it.route == route }
        // Lists fade out behind the tab bar instead of showing up again below it.
        val fade = if (tabs) Modifier.background(Brush.verticalGradient(0f to Color.Transparent, .45f to Colors.Black)) else Modifier
        Column(fade.navigationBarsPadding()) {
            ToastBar(vm)
            AnimatedVisibility(
                tabs, enter = fadeIn(Motion.normal()) + slideInVertically(Motion.normal()) { it / 2 },
                exit = fadeOut(tween(Motion.QUICK)) + slideOutVertically(Motion.normal()) { it / 2 },
            ) { TabBar(route, vm) }
        }
    }
}

@Composable
private fun ToastBar(vm: MainViewModel) {
    // The last message stays readable while it fades away.
    var last by remember { mutableStateOf(vm.toast) }
    LaunchedEffect(vm.toast) { vm.toast?.let { last = it } }
    AnimatedVisibility(
        vm.toast != null, enter = fadeIn(Motion.normal()) + slideInVertically(Motion.normal()) { it / 2 },
        exit = fadeOut(tween(Motion.QUICK)) + slideOutVertically(Motion.normal()) { it / 2 },
    ) { (vm.toast ?: last)?.let { ToastCard(it, vm::undo) } }
}

@Composable
private fun ToastCard(toast: Toast, onUndo: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 18.dp, vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFFF5EFE9))
            .heightIn(min = 52.dp).padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(toast.text, Modifier.weight(1f).padding(vertical = 10.dp), color = Colors.OnChampagne, fontSize = 15.sp)
        if (toast.undo != null) {
            Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onUndo).padding(14.dp)) {
                Text("Undo", color = Colors.OnChampagne, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun TabBar(route: Route, vm: MainViewModel) {
    Row(
        Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Colors.Pill).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TABS.forEachIndexed { i, tab ->
            if (i == 2) {
                Box(
                    Modifier.padding(horizontal = 5.dp).size(50.dp).clip(CircleShape).background(Colors.Champagne)
                        .clickable(role = Role.Button, onClick = vm::newHabit).semantics { contentDescription = "New habit" },
                    contentAlignment = Alignment.Center,
                ) { Glyph(Glyphs.PLUS, Colors.OnChampagne, 26.dp) }
            }
            val current = tab.route == route
            Column(
                Modifier.weight(1f).heightIn(min = 50.dp).clip(RoundedCornerShape(26.dp)).clickable(role = Role.Tab) { vm.tab(tab.route) }
                    .semantics { selected = current },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Glyph(tab.glyph, fading(if (current) Colors.Champagne else Colors.Mute))
                Text(tab.label, color = fading(if (current) Colors.Ink else Colors.Mute), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
            }
        }
    }
}

/** Scrolling page body with room for the tab bar and system bars. */
@Composable
fun Page(scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().imePadding().statusBarsPadding().verticalScroll(scroll).navigationBarsPadding()
            .padding(start = 22.dp, end = 22.dp, bottom = 120.dp),
        content = content,
    )
}
