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
import com.habitlock.app.account.Account
import com.habitlock.core.sync.SupabaseException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: MainViewModel) {
    Page {
        Title("Settings", modifier = Modifier.padding(vertical = 18.dp))
        AccountSection(vm)
    }
}

@Composable
fun SettingRow(title: String, detail: String? = null, value: String? = null, valueColor: Color = Colors.Mute, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { Text(title); if (detail != null) Muted(detail) }
        if (value != null) Text(value, color = valueColor, fontSize = 14.sp)
    }
    Hairline()
}

@Composable
private fun AccountSection(vm: MainViewModel) {
    val account by vm.account.collectAsState()
    val settings by vm.settings.collectAsState()
    val unsynced by vm.unsynced.collectAsState()
    val problem by vm.syncProblem.collectAsState()
    var confirm by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Section("Account")
    Text((account as? Account.State.SignedIn)?.email.orEmpty(), Modifier.padding(bottom = 6.dp))
    val last = settings.lastSyncAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
    val status = when {
        problem != null -> syncMessage(problem)
        unsynced > 0 -> "$unsynced change${if (unsynced == 1) "" else "s"} waiting to upload"
        last == null -> "Not synced yet"
        else -> "Last synced ${if (last.toLocalDate() == LocalDate.now()) "today" else last.toLocalDate().short()} at ${hm(last.hour * 60 + last.minute)}"
    }
    SettingRow("Sync", status, if (problem == SupabaseException.Kind.SignedOut) "Sign in" else "Sync now", Colors.Champagne) {
        if (problem == SupabaseException.Kind.SignedOut) vm.push(Route.SignIn) else vm.syncNow()
    }
    val question = confirm
    if (question == null) {
        Btn("Sign out", Modifier.fillMaxWidth().padding(top = 16.dp)) {
            scope.launch {
                // Signing out erases this phone's copy, so upload first and warn if that fails.
                vm.trySync()
                confirm = if (vm.unsynced.value > 0) "Some changes are not uploaded yet and will be lost. Sign out anyway?"
                else "Your habits stay in your account and leave this phone. Reminders stop until you sign in again."
            }
        }
    } else {
        Text(question, Modifier.padding(vertical = 14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Sign out", Modifier.weight(1f), danger = true) { vm.signOut() }
            Btn("Stay", Modifier.weight(1f)) { confirm = null }
        }
    }
}
