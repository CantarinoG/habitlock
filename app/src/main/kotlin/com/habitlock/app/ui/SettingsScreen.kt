package com.habitlock.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.ContextCompat
import com.habitlock.core.ai.GeminiModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.habitlock.app.account.Account
import com.habitlock.app.block.BlockService
import com.habitlock.app.block.ForegroundAppDetector
import com.habitlock.core.sync.SupabaseException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: MainViewModel) {
    Page {
        Title("Settings", modifier = Modifier.padding(vertical = 18.dp))
        GeminiSection(vm)
        BlockingSection(vm)
        PermissionsSection(vm)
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
                else if (vm.photosWaiting()) "Some photos are still waiting to be checked and will be deleted. Sign out anyway?"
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

@Composable
private fun BlockingSection(vm: MainViewModel) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val names by produceState("", settings.allowedApps) {
        val chosen = BlockService.essentialApps(context)
        value = loadLaunchableApps(context).filter { it.packageName in chosen }.joinToString(", ") { it.label }.ifEmpty { "None" }
    }
    Section("Blocking")
    SettingRow("Essential apps", names) { vm.push(Route.Apps) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
            .toggleable(settings.testMode, role = Role.Switch, onValueChange = vm::setTestMode).padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { Text("Test mode"); Muted("Blocks still appear on time, but you can close them.") }
        Switch(
            settings.testMode, null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Colors.OnChampagne, checkedTrackColor = Colors.Champagne,
                uncheckedThumbColor = Colors.Mute, uncheckedTrackColor = Colors.Pill, uncheckedBorderColor = Colors.Mute,
            ),
        )
    }
    Hairline()
}

private fun Context.open(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure { runCatching { startActivity(SystemSettings.appDetailsIntent(this)) } }
}

private class Permission(val name: String, val granted: Boolean, val why: String, val ask: () -> Unit)

@Composable
private fun PermissionsSection(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()
    var version by remember { mutableIntStateOf(0) }
    // The user leaves for system settings and comes back, so look again every time.
    LifecycleResumeEffect(Unit) { version++; onPauseOrDispose {} }
    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        version++
        if (!granted) context.open(SystemSettings.appDetailsIntent(context))
    }
    val list = remember(version) {
        buildList {
            add(Permission("Notifications", SystemSettings.hasNotificationPermission(context), "Needed for reminders") {
                if (Build.VERSION.SDK_INT >= 33) runtime.launch(Manifest.permission.POST_NOTIFICATIONS)
            })
            if (Build.VERSION.SDK_INT >= 34) {
                val allowed = context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
                add(Permission("Full-screen alarms", allowed, "Needed to show alarms over the lock screen") {
                    context.open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")))
                })
            }
            add(Permission("Display over other apps", SystemSettings.canDrawOverlays(context), "Needed to block the phone") {
                context.open(SystemSettings.overlayIntent(context))
            })
            add(Permission("Usage access", ForegroundAppDetector(context).hasAccess(), "Needed to notice when you leave an essential app") {
                context.open(ForegroundAppDetector.settingsIntent())
            })
            val camera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            add(Permission("Camera", camera, "Needed for photo checks") { runtime.launch(Manifest.permission.CAMERA) })
            add(Permission("Unrestricted battery", SystemSettings.isIgnoringBatteryOptimizations(context), "Keeps reminders on time") {
                context.open(SystemSettings.batteryOptimizationIntent(context))
            })
            add(Permission("Notification shade guard", SystemSettings.isBlockGuardEnabled(context), "Optional. Closes the shade during a block") {
                context.open(SystemSettings.accessibilityIntent())
            })
        }
    }
    Section("Permissions")
    for (p in list) SettingRow(p.name, if (p.granted) null else p.why, if (p.granted) "Allowed" else "Allow", if (p.granted) Colors.Mute else Colors.Champagne, p.ask)
    if (SystemSettings.isXiaomi) {
        // Android offers no way to read these two, so the user confirms them by visiting.
        @Composable fun step(id: String, name: String, why: String, intent: () -> Intent) {
            val seen = id in settings.confirmedSteps
            SettingRow(name, why, if (seen) "Opened" else "Open", if (seen) Colors.Mute else Colors.Champagne) {
                scope.launch { vm.settingsRepo.confirmStep(id) }
                context.open(intent())
            }
        }
        step("autostart", "Autostart", "Xiaomi phones stop apps without it") { SystemSettings.autostartIntent(context) }
        step("popups", "Pop-ups in background", "Turn on \"Display pop-up windows while running in the background\"") { SystemSettings.miuiPermissionEditorIntent(context) }
    }
}

@Composable
private fun GeminiSection(vm: MainViewModel) {
    val settings by vm.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var models by remember { mutableStateOf<List<GeminiModel>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    Section("Gemini")
    Field(
        key, { key = it }, placeholder = if (settings.hasApiKey) "Key saved. Paste another to replace it" else "Paste your API key",
        visual = PasswordVisualTransformation(), keyboard = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    Muted("Used for photo checks. Photos go to Google's Gemini with your key. Get a free key at aistudio.google.com. It stays encrypted on this phone.", Modifier.padding(vertical = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn(if (busy) "Checking" else if (key.isBlank()) "Test key" else "Save and test", Modifier.weight(1f), enabled = !busy && (key.isNotBlank() || settings.hasApiKey)) {
            busy = true
            scope.launch {
                if (key.isNotBlank()) { vm.settingsRepo.setApiKey(key); key = "" }
                models = vm.checkKey()
                busy = false
            }
        }
        if (settings.hasApiKey) Btn("Remove key", Modifier.weight(1f), Tone.Quiet, danger = true) {
            scope.launch { vm.settingsRepo.setApiKey(""); models = emptyList() }
        }
    }
    if (settings.hasApiKey) Muted("Model: ${settings.geminiModel}" + if (models.isEmpty()) "" else ". Tap another to change it.", Modifier.padding(top = 12.dp, bottom = 4.dp))
    if (settings.hasApiKey) Muted("If it cannot answer, other free Flash models are tried.", Modifier.padding(bottom = 4.dp))
    for (m in models) SettingRow(m.displayName, m.id, if (m.id == settings.geminiModel) "In use" else null, Colors.Champagne) {
        scope.launch { vm.settingsRepo.setModel(m.id) }
    }
}
