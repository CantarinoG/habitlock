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
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InstalledApp(val packageName: String, val label: String, val icon: Drawable)

/** Apps with a launcher icon, by name, except this one. */
suspend fun loadLaunchableApps(context: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .distinctBy { it.activityInfo.packageName }
        .filter { it.activityInfo.packageName != context.packageName }
        .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
        .sortedBy { it.label.lowercase() }
}

/** Phone and messages, until the user chooses. */
fun defaultEssentialApps(context: Context): Set<String> = setOfNotNull(
    context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
    Telephony.Sms.getDefaultSmsPackage(context),
)

@Composable
fun AppIcon(icon: Drawable, size: androidx.compose.ui.unit.Dp) {
    val bitmap = remember(icon) { icon.toBitmap(144, 144).asImageBitmap() }
    Image(bitmap, null, Modifier.size(size).clip(RoundedCornerShape(size / 3.2f)))
}

@Composable
fun AppsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()
    val apps by produceState<List<InstalledApp>?>(null) { value = loadLaunchableApps(context) }
    val chosen = settings.allowedApps ?: remember { defaultEssentialApps(context) }
    // Keep the order from when the screen opened, so rows do not jump while tapping.
    val sorted = remember(apps) { apps?.sortedByDescending { it.packageName in chosen } }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 22.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
        item {
            Header("Essential apps", vm::back)
            Muted("These still open while the phone is blocked.", Modifier.padding(bottom = 10.dp))
            if (sorted == null) Muted("Loading apps")
        }
        items(sorted.orEmpty(), key = { it.packageName }) { app ->
            val on = app.packageName in chosen
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Checkbox) {
                    scope.launch { vm.settingsRepo.setAllowedApps(if (on) chosen - app.packageName else chosen + app.packageName) }
                }.semantics { selected = on }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.icon, 48.dp)
                Text(app.label, Modifier.weight(1f))
                StatusMark(if (on) Status.Done else null)
            }
            Hairline()
        }
    }
}

/** Picks the app that completes the habit being edited. */
@Composable
fun PickAppScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val apps by produceState<List<InstalledApp>?>(null) { value = loadLaunchableApps(context) }
    var search by remember { mutableStateOf("") }
    val shown = apps.orEmpty().filter { it.label.contains(search.trim(), ignoreCase = true) }

    LazyColumn(Modifier.fillMaxSize().imePadding().statusBarsPadding().padding(horizontal = 22.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
        item {
            Header("Choose an app", vm::back)
            Field(search, { search = it }, Modifier.padding(bottom = 10.dp), placeholder = "Search")
            if (apps == null) Muted("Loading apps") else if (shown.isEmpty()) Muted("No app with this name.")
        }
        items(shown, key = { it.packageName }) { app ->
            val on = app.packageName == vm.draft?.openApp
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.RadioButton) {
                    vm.draft = vm.draft?.copy(openApp = app.packageName)
                    vm.back()
                }.semantics { selected = on }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.icon, 48.dp)
                Text(app.label, Modifier.weight(1f))
                if (on) StatusMark(Status.Done)
            }
            Hairline()
        }
    }
}
