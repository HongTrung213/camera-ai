package com.trunks.cameraai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.HintStabilizer
import com.trunks.cameraai.imaging.Quad
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Everything the camera screen draws on top of the preview. */
data class CameraUi(
    val mode: CameraMode = CameraMode.PHOTO,
    val hint: Hint? = null,
    val subject: com.trunks.cameraai.imaging.Box? = null,
    val tilt: Float? = null,
    val page: Quad? = null,
    val autoSharpen: Boolean = true,
    val flash: Boolean = false,
    val busy: Boolean = false,
    val lastShot: LastShot? = null,
    val pageCount: Int = 0,
    val message: String? = null,
)

class CameraActions(
    val shoot: () -> Unit = {}, val mode: (CameraMode) -> Unit = {}, val flip: () -> Unit = {}, val flash: () -> Unit = {},
    val autoSharpen: () -> Unit = {}, val pick: () -> Unit = {}, val openLast: () -> Unit = {}, val openPages: () -> Unit = {},
)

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
            if (blocked) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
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
    val mode by model.mode.collectAsStateWithLifecycle()
    val autoSharpen by model.autoSharpen.collectAsStateWithLifecycle()
    val lastShot by model.lastShot.collectAsStateWithLifecycle()
    val pages by model.pages.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()

    var live by remember { mutableStateOf(CameraUi()) }
    var front by rememberSaveable { mutableStateOf(false) }
    var flash by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val motion = remember { Motion(context) }
    val preview = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val worker = remember { Executors.newSingleThreadExecutor() }
    val fourByThree = remember { AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO) }
    val capture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(fourByThree).build())
            .build()
    }
    DisposableEffect(Unit) { onDispose { worker.shutdown() } }
    LifecycleResumeEffect(Unit) { motion.start(); onPauseOrDispose { motion.stop() } }

    LaunchedEffect(front) {
        val stabilizer = HintStabilizer()
        val view = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(fourByThree).build()).build()
            .apply { surfaceProvider = preview.surfaceProvider }
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder().setAspectRatioStrategy(fourByThree)
                    .setResolutionStrategy(ResolutionStrategy(android.util.Size(960, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build(),
            )
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        val main = ContextCompat.getMainExecutor(context)
        analysis.setAnalyzer(
            worker,
            FrameAnalyzer(
                model.engine, motion, { model.mode.value }, { front },
                onAdvice = { advice, box ->
                    val hint = stabilizer.next(advice.hint)
                    main.execute { live = live.copy(hint = hint, subject = box, tilt = advice.tiltDegrees, page = null) }
                },
                onPage = { page -> main.execute { live = live.copy(page = page, subject = null, hint = null, tilt = null) } },
            ),
        )
        try {
            val cameras = ProcessCameraProvider.awaitInstance(context)
            cameras.unbindAll()
            val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            cameras.bindToLifecycle(owner, if (cameras.hasCamera(wanted)) wanted else other, view, capture, analysis)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AppModel.TAG, "open camera", e)
            model.message.value = Message(R.string.camera_failed)
        }
    }
    LaunchedEffect(flash) { capture.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF }
    LaunchedEffect(live.hint) { if (live.hint == Hint.GOOD && live.subject != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    LaunchedEffect(message) { if (message != null) { delay(3500); model.message.value = null } }

    CameraContent(
        live.copy(
            mode = mode, autoSharpen = autoSharpen, flash = flash, busy = busy, lastShot = lastShot, pageCount = pages.size,
            message = message?.let { stringResource(it.text, *it.args) },
        ),
        CameraActions(
            shoot = {
                busy = true
                // Documents are read from above, where the phone has no clear "up".
                val turns = if (mode == CameraMode.DOCUMENT) 0 else motion.quarterTurns
                capture.targetRotation = when (turns) {
                    1 -> Surface.ROTATION_270
                    2 -> Surface.ROTATION_180
                    3 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                val file = model.newShotFile()
                val shotMode = mode
                capture.takePicture(
                    ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                            busy = false
                            if (shotMode == CameraMode.DOCUMENT) model.pageTaken(file) else model.photoTaken(file)
                        }

                        override fun onError(e: ImageCaptureException) {
                            Log.e(AppModel.TAG, "take picture", e)
                            busy = false
                            file.delete()
                            model.message.value = Message(R.string.capture_failed)
                        }
                    },
                )
            },
            mode = { model.mode.value = it },
            flip = { front = !front },
            flash = { flash = !flash },
            autoSharpen = model::toggleAutoSharpen,
            pick = onPick,
            openLast = { lastShot?.takeIf { it.progress == null }?.let { model.open(Screen.Edit(it.uri)) } },
            openPages = { model.open(Screen.Scan) },
        ),
    ) { AndroidView({ preview }, Modifier.fillMaxSize()) }
}

@Composable
fun CameraContent(ui: CameraUi, actions: CameraActions, preview: @Composable BoxScope.() -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton(actions.flash) {
                Icon(painterResource(if (ui.flash) R.drawable.ic_flash else R.drawable.ic_flash_off), stringResource(if (ui.flash) R.string.flash_on else R.string.flash_off))
            }
            if (ui.mode == CameraMode.PHOTO) {
                TextButton(actions.autoSharpen) {
                    Text(
                        stringResource(if (ui.autoSharpen) R.string.auto_sharpen_on else R.string.auto_sharpen_off),
                        color = if (ui.autoSharpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(actions.pick) { Icon(painterResource(R.drawable.ic_photos), stringResource(R.string.open_photo)) }
        }
        // The controls get their room first; on a short screen the preview shrinks instead of the shutter button.
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) { Box(Modifier.aspectRatio(3 / 4f).clip(RoundedCornerShape(20.dp)).background(Color.Black)) {
            preview()
            Guides(ui)
            HintChip(ui, Modifier.align(Alignment.BottomCenter).padding(16.dp))
            ui.message?.let {
                Text(
                    it, Modifier.align(Alignment.TopCenter).padding(16.dp).background(Color(0xE610120E), RoundedCornerShape(14.dp)).padding(16.dp, 10.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                )
            }
        } }
        Row(Modifier.align(Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) {
            ModeButton(R.string.mode_photo, ui.mode == CameraMode.PHOTO) { actions.mode(CameraMode.PHOTO) }
            ModeButton(R.string.mode_document, ui.mode == CameraMode.DOCUMENT) { actions.mode(CameraMode.DOCUMENT) }
        }
        Row(Modifier.fillMaxWidth().padding(28.dp, 12.dp, 28.dp, 20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (ui.mode == CameraMode.DOCUMENT) {
                Box(Modifier.size(72.dp, 56.dp), Alignment.CenterStart) {
                    if (ui.pageCount > 0) TextButton(actions.openPages) { Text(stringResource(R.string.pages_so_far, ui.pageCount)) }
                }
            } else {
                Box(Modifier.size(72.dp, 56.dp)) { LastShotButton(ui.lastShot, actions.openLast) }
            }
            ShutterButton(ui.busy, actions.shoot)
            Box(Modifier.size(72.dp, 56.dp), Alignment.CenterEnd) {
                IconButton(actions.flip, Modifier.size(56.dp)) { Icon(painterResource(R.drawable.ic_flip), stringResource(R.string.switch_camera), Modifier.size(28.dp)) }
            }
        }
    }
}

@Composable
private fun ModeButton(@StringRes label: Int, selected: Boolean, onClick: () -> Unit) = TextButton(onClick) {
    Text(
        stringResource(label), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ShutterButton(busy: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.take_photo)
    Box(
        Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
            .background(if (busy) Color.Gray else Color.White)
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    )
}

@Composable
private fun LastShotButton(shot: LastShot?, onClick: () -> Unit) {
    val label = stringResource(R.string.last_photo)
    Box(Modifier.size(56.dp), Alignment.Center) {
        val picture = shot?.thumbnail ?: return@Box
        Image(
            picture.asImageBitmap(), label,
            Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick), contentScale = ContentScale.Crop,
        )
        shot.progress?.let { CircularProgressIndicator({ it }, Modifier.size(40.dp), trackColor = Color(0x66000000)) }
    }
}

@Composable
private fun HintChip(ui: CameraUi, modifier: Modifier) {
    val sharpening = ui.lastShot?.progress
    val good = if (ui.mode == CameraMode.DOCUMENT) ui.page != null else ui.hint == Hint.GOOD
    val text = when {
        ui.mode == CameraMode.DOCUMENT -> stringResource(if (ui.page != null) R.string.hint_page_found else R.string.hint_find_page)
        ui.hint == null -> return
        else -> stringResource(ui.hint.label)
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (sharpening != null) {
            Text(stringResource(R.string.sharpening, (sharpening * 100).toInt()), Modifier.padding(bottom = 6.dp).background(Color(0xCC10120E), CircleShape).padding(12.dp, 4.dp), style = MaterialTheme.typography.labelMedium)
        }
        AnimatedContent(text to good, label = "hint") { (words, ok) ->
            Text(
                words,
                Modifier.background(if (ok) MaterialTheme.colorScheme.primary else Color(0xE610120E), CircleShape).padding(18.dp, 10.dp),
                color = if (ok) MaterialTheme.colorScheme.onPrimary else Color.White, fontWeight = FontWeight.Medium,
            )
        }
    }
}

private val Hint.label: Int
    @StringRes get() = when (this) {
        Hint.HOLD_STILL -> R.string.hint_hold_still
        Hint.TOO_DARK -> R.string.hint_too_dark
        Hint.TOO_BRIGHT -> R.string.hint_too_bright
        Hint.ROTATE_CLOCKWISE -> R.string.hint_rotate_cw
        Hint.ROTATE_COUNTERCLOCKWISE -> R.string.hint_rotate_ccw
        Hint.MOVE_BACK -> R.string.hint_move_back
        Hint.MOVE_CLOSER -> R.string.hint_move_closer
        Hint.TILT_UP -> R.string.hint_tilt_up
        Hint.TILT_DOWN -> R.string.hint_tilt_down
        Hint.PAN_LEFT -> R.string.hint_pan_left
        Hint.PAN_RIGHT -> R.string.hint_pan_right
        Hint.GOOD -> R.string.hint_good
    }

@Composable
private fun Guides(ui: CameraUi) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        if (ui.mode == CameraMode.DOCUMENT) {
            val points = ui.page?.corners?.map { Offset(it.x * size.width, it.y * size.height) } ?: return@Canvas
            val outline = Path().apply { moveTo(points[0].x, points[0].y); points.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            drawPath(outline, accent.copy(alpha = 0.18f))
            drawPath(outline, accent, style = Stroke(3.dp.toPx()))
            return@Canvas
        }
        val thin = 1.dp.toPx()
        for (i in 1..2) {
            drawLine(Color(0x59FFFFFF), Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), thin)
            drawLine(Color(0x59FFFFFF), Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), thin)
        }
        // Horizon: turns against the phone, so it stays level with the world.
        ui.tilt?.let { tilt ->
            val level = abs(tilt) < 1.5f
            val angle = Math.toRadians(if (level) 0.0 else -tilt.toDouble())
            val reach = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * 44.dp.toPx()
            drawLine(if (level) accent else Color.White, center - reach, center + reach, 2.5.dp.toPx(), StrokeCap.Round)
        }
        ui.subject?.let { box ->
            val color = if (ui.hint == Hint.GOOD) accent else Color.White
            val l = box.left * size.width; val r = box.right * size.width
            val t = box.top * size.height; val b = box.bottom * size.height
            val arm = minOf(22.dp.toPx(), (r - l) / 3, (b - t) / 3)
            for ((x, dx) in listOf(l to arm, r to -arm)) for ((y, dy) in listOf(t to arm, b to -arm)) {
                drawLine(color, Offset(x, y), Offset(x + dx, y), 3.dp.toPx(), StrokeCap.Round)
                drawLine(color, Offset(x, y), Offset(x, y + dy), 3.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
