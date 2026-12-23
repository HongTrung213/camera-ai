package com.trunks.cameraai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import android.util.Log
import android.view.Surface
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.HintStabilizer
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Optics
import com.trunks.cameraai.imaging.SteadyTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@Composable
fun CameraRoute(model: AppModel) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; asked = true }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { model.open(Screen.Edit(it)) } }
    val openPicker = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    // The permission may have been changed in the system settings.
    LifecycleResumeEffect(Unit) { allowed = granted(); onPauseOrDispose { } }

    if (allowed) {
        LiveCamera(model, openPicker)
    } else {
        // After a final "no" Android stops showing its dialog, so only the settings page can help.
        val blocked = asked && !(context as Activity).shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        PermissionScreen(blocked, openPicker) {
            if (blocked) context.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            else ask.launch(Manifest.permission.CAMERA)
        }
    }
}

@Composable
fun PermissionScreen(blocked: Boolean, onPick: () -> Unit, onAllow: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp), verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.permission_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.permission_body), Modifier.padding(top = 12.dp, bottom = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onAllow) { Text(stringResource(if (blocked) R.string.permission_settings else R.string.permission_allow)) }
        TextButton(onPick) { Text(stringResource(R.string.open_photo)) }
    }
}

@Composable
private fun LiveCamera(model: AppModel, onPick: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val mode by model.mode.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val lastShot by model.lastShot.collectAsStateWithLifecycle()
    val pages by model.pages.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()

    var live by remember { mutableStateOf(CameraUi()) }
    var front by rememberSaveable { mutableStateOf(false) }
    var flash by rememberSaveable { mutableStateOf(false) }
    var timer by rememberSaveable { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    /** Number of the photo being taken in a night burst, or 0. */
    var burst by remember { mutableIntStateOf(0) }
    var manual by remember { mutableStateOf(Manual()) }
    /** Counts how often the camera was opened, because its settings start afresh each time. */
    var opened by remember { mutableIntStateOf(0) }
    var focusSpot by remember { mutableStateOf<Offset?>(null) }
    /** Full-frame equivalent focal length on screen; 0 until the lenses are known. */
    var mm by rememberSaveable { mutableFloatStateOf(0f) }
    var cameraId by rememberSaveable { mutableStateOf<String?>(null) }

    val motion = remember { Motion(context) }
    // A texture can be drawn through the look's shader; the faster surface view can not.
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val worker = remember { Executors.newSingleThreadExecutor() }
    val controller = remember { CameraController(context, view, worker) }
    val lenses by controller.lenses.collectAsStateWithLifecycle()
    val abilities by controller.abilities.collectAsStateWithLifecycle()
    val rawAble by controller.rawAble.collectAsStateWithLifecycle()
    val task by model.task.collectAsStateWithLifecycle()
    val reading by controller.reading.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { worker.shutdown() } }
    LifecycleResumeEffect(Unit) { motion.start(); onPauseOrDispose { motion.stop() } }

    fun goTo(target: Float) {
        val choice = Optics.choose(lenses, target) ?: return
        mm = target
        if (choice.cameraId == cameraId) controller.zoom(choice.zoom) else cameraId = choice.cameraId
    }

    suspend fun take() {
        val shotMode = mode
        // Papers are read from above, where the phone has no clear "up".
        controller.capture?.targetRotation = when (if (shotMode.isScan) 0 else motion.quarterTurns) {
            1 -> Surface.ROTATION_270
            2 -> Surface.ROTATION_180
            3 -> Surface.ROTATION_90
            else -> Surface.ROTATION_0
        }
        val finish = Finish(settings.shape, settings.look, settings.frame, settings.stamp, settings.frameName, mm.takeIf { it > 0 && !front }?.roundToInt())
        val files = ArrayList<File>()
        val raw = if (shotMode == CameraMode.MANUAL && settings.raw && rawAble == true) model.newShotFile(".dng") else null
        try {
            if (shotMode == CameraMode.NIGHT) {
                for (i in 1..NIGHT_SHOTS) {
                    burst = i
                    val file = model.newShotFile()
                    try {
                        controller.take(file, null)
                    } catch (e: ImageCaptureException) {
                        file.delete()
                        if (files.size < 2) throw e
                        break // enough photos to work with
                    }
                    files += file
                }
            } else {
                model.newShotFile().let { files += it; controller.take(it, raw) }
            }
        } catch (e: Exception) {
            (files + listOfNotNull(raw)).forEach { it.delete() }
            throw e
        } finally {
            burst = 0
        }
        when (shotMode) {
            CameraMode.NIGHT -> model.nightTaken(files, finish)
            CameraMode.PORTRAIT -> model.portraitTaken(files[0], finish, settings.aperture, settings.bokeh)
            CameraMode.PHOTO, CameraMode.MANUAL -> model.photoTaken(files[0], raw, finish)
            CameraMode.DOCUMENT, CameraMode.CARD -> {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                model.pageTaken(files[0], shotMode == CameraMode.CARD, stay = shotMode == CameraMode.DOCUMENT && settings.autoScan)
            }
        }
    }

    fun shoot() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                take()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "take picture", e)
                model.message.value = Message(R.string.capture_failed)
            } finally {
                busy = false
            }
        }
    }
    val shootNow by rememberUpdatedState(::shoot)
    val manualNow by rememberUpdatedState(manual)
    val settingsNow by rememberUpdatedState(settings)

    LaunchedEffect(Unit) {
        try {
            controller.listLenses()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AppModel.TAG, "list lenses", e) // the default camera still works
        }
    }
    val kind = when {
        mode == CameraMode.NIGHT -> ShotKind.FAST
        mode == CameraMode.MANUAL && settings.raw -> ShotKind.RAW
        else -> ShotKind.BEST
    }
    LaunchedEffect(front, cameraId, kind) {
        val stabilizer = HintStabilizer()
        val trigger = SteadyTrigger()
        val main = ContextCompat.getMainExecutor(context)
        val analyzer = FrameAnalyzer(
            model.engine, motion, { model.mode.value }, { front },
            onAdvice = { sight ->
                val hint = stabilizer.next(sight.advice.hint)
                main.execute { live = live.copy(hint = hint, subject = sight.subject, target = sight.target, tilt = sight.advice.tiltDegrees, suggested = sight.look, page = null) }
            },
            onPage = { page ->
                val steady = trigger.next(page)
                main.execute {
                    live = live.copy(page = page, subject = null, target = null, hint = null, tilt = null, histogram = null, peaks = null)
                    if (steady && settingsNow.autoScan && model.mode.value == CameraMode.DOCUMENT) shootNow()
                }
            },
            assists = { Assists(settingsNow.histogram, settingsNow.peaks && model.mode.value == CameraMode.MANUAL && manualNow.focus != null) },
            onAssist = { frame -> main.execute { live = live.copy(histogram = frame.histogram, peaks = frame.peaks) } },
        )
        try {
            controller.open(owner, front, cameraId, kind, analyzer)
            opened++
            if (!front && mm > 0) Optics.choose(controller.lenses.value.filter { it.cameraId == cameraId }, mm)?.let { controller.zoom(it.zoom) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AppModel.TAG, "open camera", e)
            model.message.value = Message(R.string.camera_failed)
        }
    }
    // Start on the phone's main lens.
    LaunchedEffect(lenses) { if (mm == 0f) lenses.maxByOrNull { it.nativeMm.size }?.let { mm = it.mainMm; cameraId = it.cameraId } }
    LaunchedEffect(manual, mode) { controller.apply(if (mode == CameraMode.MANUAL) manual else Manual()) }
    // A flash needs the phone to work out the exposure itself.
    val canFlash = !(mode == CameraMode.MANUAL && manual.fixesExposure) && mode != CameraMode.NIGHT
    LaunchedEffect(flash, canFlash, opened) { controller.capture?.flashMode = if (flash && canFlash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF }
    LaunchedEffect(live.hint) { if (settings.coach && live.hint == Hint.GOOD && live.subject != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    LaunchedEffect(message) { if (message != null) { delay(3500); model.message.value = null } }
    LaunchedEffect(focusSpot) { if (focusSpot != null) { delay(1500); focusSpot = null } }

    val shownLook = if (mode.isScan) Look.NONE else settings.look
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(shownLook, viewSize) { view.show(shownLook) }

    CameraContent(
        live.copy(
            mode = mode, settings = settings, flash = flash, timer = timer, countdown = countdown, busy = busy, lastShot = lastShot,
            pageCount = pages.size, cardSide = pages.count { it.card } % 2,
            stops = if (front) emptyList() else Optics.stops(lenses), mm = mm, manual = manual, abilities = abilities, reading = reading,
            rawAble = rawAble, burst = burst, burstOf = NIGHT_SHOTS, task = task?.let { stringResource(it.text, *it.args) },
            focusSpot = focusSpot, message = message?.let { stringResource(it.text, *it.args) },
        ),
        CameraActions(
            shoot = {
                if (countdown == 0 && !busy) {
                    if (timer == 0) shoot() else scope.launch {
                        for (s in timer downTo 1) { countdown = s; delay(1000) }
                        countdown = 0
                        shootNow()
                    }
                }
            },
            mode = { model.mode.value = it },
            flip = { front = !front },
            flash = { flash = !flash },
            timer = { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 } },
            settings = model::change,
            pick = onPick,
            openLast = { lastShot?.takeIf { it.progress == null }?.let { model.open(Screen.Edit(it.uri)) } },
            openPages = { model.open(Screen.Scan) },
            focal = { goTo(it.toFloat()) },
            manual = { manual = it },
        ),
    ) {
        AndroidView(
            { view },
            Modifier.fillMaxSize().onSizeChanged { viewSize = it }
                .pointerInput(Unit) { detectTapGestures { focusSpot = Offset(it.x / size.width, it.y / size.height); controller.focusAt(it.x, it.y) } }
                .pointerInput(lenses, cameraId) {
                    detectTransformGestures { _, _, zoom, _ ->
                        // Pinching stays on the open camera, because changing cameras would interrupt the preview.
                        val lens = lenses.find { it.cameraId == cameraId }
                        if (lens != null && zoom != 1f && !front) {
                            mm = (mm * zoom).coerceIn(lens.minMm, lens.maxMm)
                            controller.zoom(mm / lens.mainMm)
                        }
                    }
                },
        )
    }
}

private const val NIGHT_SHOTS = 8

/** Phones before Android 13 can not run the shader; there the look appears only on the saved photo. */
val canPreviewLooks get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

private fun View.show(look: Look) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    if (look == Look.NONE || width == 0) { setRenderEffect(null); return }
    setRenderEffect(RenderEffect.createRuntimeShaderEffect(lookShader(look, width, height), "content"))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun lookShader(look: Look, width: Int, height: Int): RuntimeShader {
    val colors = IntArray(256) { i -> android.graphics.Color.rgb(look.table[i * 3].toInt() and 0xff, look.table[i * 3 + 1].toInt() and 0xff, look.table[i * 3 + 2].toInt() and 0xff) }
    val table = Bitmap.createBitmap(colors, 256, 1, Bitmap.Config.ARGB_8888)
    return RuntimeShader(Look.SHADER).apply {
        setInputShader("table", BitmapShader(table, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        setFloatUniform("size", width.toFloat(), height.toFloat())
        // The shader language stores a matrix column by column.
        setFloatUniform("mixer", FloatArray(9) { look.mix[it % 3 * 3 + it / 3] })
        setFloatUniform("vignette", look.vignette)
    }
}
