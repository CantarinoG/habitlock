package com.habitlock.app.photo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.habitlock.app.block.BlockService
import com.habitlock.app.block.BlockState
import com.habitlock.app.container
import com.habitlock.app.ui.*
import com.habitlock.core.ai.Verdict
import com.habitlock.core.model.Category
import com.habitlock.core.model.Habit
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Takes the photo that proves a habit, straight from the camera so an old picture cannot be used. */
class CaptureActivity : ComponentActivity() {
    private sealed interface Step {
        data object Camera : Step
        data object Checking : Step
        data class Result(val verdict: Verdict?) : Step
    }

    /** Lives here so it survives a rejected photo. */
    private var flash by mutableStateOf(false)
    private var step by mutableStateOf<Step>(Step.Camera)
    private var target by mutableStateOf<Pair<String, LocalDate>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        read(intent)
        setContent { HabitlockTheme { Content() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    private fun read(intent: Intent) {
        val habit = intent.getStringExtra("habit") ?: return finish()
        target = habit to LocalDate.parse(intent.getStringExtra("date"))
        step = Step.Camera
    }

    override fun onStart() {
        super.onStart()
        BlockState.capturing.value = true
    }

    override fun onStop() {
        super.onStop()
        BlockState.capturing.value = false
    }

    @Composable
    private fun Content() {
        val data by container.habits.data.collectAsState(null)
        val (habitId, date) = target ?: return
        val snapshot = data ?: return Box(Modifier.fillMaxSize().background(Colors.Black))
        val habit = snapshot.habit(habitId) ?: return LaunchedEffect(Unit) { finish() }
        val kind = snapshot.kindOf(habit)
        Column(Modifier.fillMaxSize().background(Colors.Black).systemBarsPadding().padding(start = 22.dp, end = 22.dp, bottom = 20.dp)) {
            when (val s = step) {
                Step.Camera -> Camera(habit) { bitmapToJpeg -> check(habit, date, bitmapToJpeg) }
                Step.Checking -> Centered {
                    BusyDrawing(kind?.icon ?: "Leaf", tint(kind?.color), 240.dp)
                    Text("Checking your photo", Modifier.padding(top = 20.dp), fontSize = 22.sp)
                }
                is Step.Result -> Result(s.verdict, kind)
            }
        }
    }

    private fun check(habit: Habit, date: LocalDate, image: ImageProxy) {
        step = Step.Checking
        // Runs in the app's scope: leaving the screen must not lose the result.
        val verdict = container.scope.async {
            val jpeg = image.use { Photos.prepare(it.toBitmap(), it.imageInfo.rotationDegrees) }
            container.photos.submit(habit, date, jpeg)
        }
        lifecycleScope.launch { step = Step.Result(verdict.await()) }
    }

    @Composable
    private fun ColumnScope.Centered(content: @Composable ColumnScope.() -> Unit) = Column(
        Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally, content,
    )

    @Composable
    private fun ColumnScope.Camera(habit: Habit, onPhoto: (ImageProxy) -> Unit) {
        val owner = LocalLifecycleOwner.current
        var allowed by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(this@CaptureActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
        LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
        val controller = remember { LifecycleCameraController(this@CaptureActivity) }
        // Front cameras usually have none.
        var hasFlash by remember { mutableStateOf(false) }
        fun checkFlash() { hasFlash = controller.cameraInfo?.hasFlashUnit() == true }
        LaunchedEffect(allowed) {
            if (!allowed) return@LaunchedEffect
            controller.bindToLifecycle(owner)
            controller.initializationFuture.addListener(::checkFlash, ContextCompat.getMainExecutor(this@CaptureActivity))
        }
        LaunchedEffect(flash, hasFlash) {
            controller.imageCaptureFlashMode = if (flash && hasFlash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        }
        var problem by remember { mutableStateOf<String?>(null) }

        Header(habit.title, ::finish)
        Muted(habit.prompt)
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp).clip(RoundedCornerShape(28.dp)).background(Colors.Pill), contentAlignment = Alignment.Center) {
            if (allowed) {
                AndroidView({ PreviewView(it).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; this.controller = controller } }, Modifier.fillMaxSize())
            } else {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Habitlock needs the camera to check this habit.", textAlign = TextAlign.Center)
                    Btn("Allow camera", tone = Tone.Main) { ask.launch(Manifest.permission.CAMERA) }
                }
            }
        }
        problem?.let { Text(it, Modifier.padding(bottom = 10.dp), color = Colors.Fail) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (allowed && hasFlash) TextAction(if (flash) "Flash on" else "Flash off", if (flash) Colors.Champagne else Colors.Ink) { flash = !flash }
            }
            Box(
                Modifier.size(70.dp).border(3.dp, Colors.Ink, CircleShape).padding(8.dp).clip(CircleShape).background(if (allowed) Colors.Ink else Colors.Mute)
                    .clickable(allowed, role = Role.Button) {
                        problem = null
                        controller.takePicture(
                            ContextCompat.getMainExecutor(this@CaptureActivity),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) = onPhoto(image)
                                override fun onError(e: ImageCaptureException) {
                                    Log.w("Habitlock", "Could not take the photo", e)
                                    problem = "Could not take the photo. Try again."
                                }
                            },
                        )
                    }.semantics { contentDescription = "Take photo" },
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (allowed) TextAction("Flip") {
                    val other = if (controller.cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    if (controller.hasCamera(other)) { controller.cameraSelector = other; checkFlash() }
                }
            }
        }
    }

    @Composable
    private fun ColumnScope.Result(verdict: Verdict?, kind: Category?) {
        val (title, note) = when (verdict) {
            is Verdict.Accepted -> "Completed" to verdict.note
            is Verdict.Rejected -> "Not yet" to verdict.note
            is Verdict.Unavailable -> "Saved for later" to "${reasonText(verdict.reason)} Your photo is kept and counts from when you took it."
            null -> "Too late" to "This habit had already failed when you took the photo."
        }
        Centered {
            TracedDrawing(kind?.icon ?: "Leaf", tint(kind?.color), 220.dp, stroke = 2.dp)
            Title(title, 32.sp, Modifier.padding(top = 20.dp, bottom = 8.dp))
            Muted(note, Modifier.widthIn(max = 300.dp), TextAlign.Center)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (verdict is Verdict.Rejected) Btn("Take another photo", Modifier.fillMaxWidth(), Tone.Main) { step = Step.Camera }
            Btn(if (verdict is Verdict.Rejected) "Not now" else "Done", Modifier.fillMaxWidth(), if (verdict is Verdict.Rejected) Tone.Plain else Tone.Main) {
                finish()
            }
        }
    }

    companion object {
        fun open(context: Context, habitId: String, date: LocalDate) = context.startActivity(intent(context, habitId, date))

        fun intent(context: Context, habitId: String, date: LocalDate): Intent =
            Intent(context, CaptureActivity::class.java).putExtra("habit", habitId).putExtra("date", date.toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
