package com.habitlock.app.block

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.habitlock.app.ui.*
import com.habitlock.core.model.Category
import com.habitlock.core.schedule.Occurrence

/** Swallows Back, so it cannot dismiss the block. */
@SuppressLint("ViewConstructor")
private class Root(context: Context, private val swallowBack: Boolean) : FrameLayout(context) {
    override fun dispatchKeyEvent(event: KeyEvent) =
        if (swallowBack && event.keyCode == KeyEvent.KEYCODE_BACK) true else super.dispatchKeyEvent(event)
}

/** The windows the block draws over other apps. Main thread only. */
class BlockOverlay(
    private val context: Context,
    private val onComplete: (Occurrence) -> Unit,
    private val onFail: (Occurrence) -> Unit,
    private val onClose: (Occurrence) -> Unit,
    private val onOpenApp: (String) -> Unit,
    private val onReturn: () -> Unit,
    private val onSilence: () -> Unit,
) {
    /** [test] adds a way to close the block without a result. */
    data class Ui(val occurrence: Occurrence, val kind: Category?, val test: Boolean, val ringing: Boolean)

    private class Attached(val view: View, val owner: OverlayLifecycleOwner, val full: Boolean)

    private val windows = context.getSystemService(WindowManager::class.java)
    private var attached: Attached? = null
    private var ui by mutableStateOf<Ui?>(null)

    fun showFull(next: Ui) {
        ui = next
        if (attached?.full == true) return
        hide()
        attached = attach(fullParams(), full = true) { ui?.let { BlockScreen(it) } }
        BlockState.covering.value = true
    }

    fun showPill() {
        if (attached?.full == false) return
        hide()
        attached = attach(pillParams(), full = false) {
            Text(
                "Back to habit",
                Modifier.padding(10.dp).clip(RoundedCornerShape(22.dp)).background(Colors.Champagne).clickable(role = Role.Button, onClick = onReturn)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                color = Colors.OnChampagne, fontSize = 14.sp,
            )
        }
    }

    fun hide() {
        BlockState.covering.value = false
        val old = attached ?: return
        attached = null
        runCatching { windows.removeView(old.view) }
        old.owner.stop()
    }

    private fun attach(params: WindowManager.LayoutParams, full: Boolean, content: @Composable () -> Unit): Attached {
        val owner = OverlayLifecycleOwner().also { it.start() }
        val root = Root(context, swallowBack = full)
        // Compose looks these owners up from the root of the window.
        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        root.setViewTreeViewModelStoreOwner(owner)
        root.addView(ComposeView(context).apply { setContent { HabitlockTheme(content) } })
        // The system fades the window in and out, so removing it stays immediate for us.
        params.windowAnimations = android.R.style.Animation_Toast
        windows.addView(root, params)
        return Attached(root, owner, full)
    }

    private fun fullParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.OPAQUE,
    ).apply {
        // Cover the status and navigation bars as well.
        if (android.os.Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    private fun pillParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.END; y = 90 }

    @Composable
    private fun BlockScreen(ui: Ui) {
        val o = ui.occurrence
        val (minutes, today) = rememberNow()
        var asking by remember(o.habit.id) { mutableStateOf(false) }
        Column(
            Modifier.fillMaxSize().background(Colors.Black).padding(start = 22.dp, end = 22.dp, top = 52.dp, bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (ui.test) {
                Row(
                    Modifier.fillMaxWidth().border(1.dp, Colors.Champagne, RoundedCornerShape(28.dp)).padding(start = 18.dp, end = 3.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Test mode", Modifier.weight(1f))
                    Btn("Close") { onClose(o) }
                }
            }
            BigClock(minutes, today, Modifier.padding(top = 10.dp))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                TracedDrawing(ui.kind?.icon ?: "Leaf", tint(ui.kind?.color), minOf(maxWidth, maxHeight, 290.dp), stroke = 2.dp)
            }
            Text(ui.kind?.name.orEmpty(), color = tint(ui.kind?.color))
            Title(o.habit.title, 28.sp, align = TextAlign.Center)
            val limit = o.habit.failAt?.let { ",\nor until it fails at ${hm(it)}" }.orEmpty()
            Muted("Your phone is blocked until this is done$limit.", align = TextAlign.Center)
            if (ui.ringing) Btn("Silence alarm", Modifier.fillMaxWidth(), onClick = onSilence)
            if (asking) {
                Text("Mark it failed and unlock?")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Mark failed", Modifier.weight(1f), danger = true) { onFail(o) }
                    Btn("Keep going", Modifier.weight(1f)) { asking = false }
                }
            } else {
                Btn(completeLabel(o.habit), Modifier.fillMaxWidth(), Tone.Main) { onComplete(o) }
                Btn("I can't do this today", Modifier.fillMaxWidth(), Tone.Quiet) { asking = true }
            }
            Essentials()
        }
    }

    @Composable
    private fun Essentials() {
        val context = LocalContext.current
        val apps by produceState(emptyList<InstalledApp>()) {
            val chosen = BlockService.essentialApps(context)
            value = loadLaunchableApps(context).filter { it.packageName in chosen }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).heightIn(min = 82.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (app in apps) {
                Column(
                    Modifier.width(82.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { onOpenApp(app.packageName) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    AppIcon(app.icon, 54.dp)
                    Text(app.label, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
