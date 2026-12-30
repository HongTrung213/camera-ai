package com.trunks.cameraai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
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
import android.os.SystemClock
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
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trunks.cameraai.imaging.AngleFirst
import com.trunks.cameraai.imaging.ColorAdvice
import com.trunks.cameraai.imaging.ColorCube
import com.trunks.cameraai.imaging.ColorGuide
import com.trunks.cameraai.imaging.ColorParams
import com.trunks.cameraai.imaging.CompositionCoach
import com.trunks.cameraai.imaging.ExposureScale
import com.trunks.cameraai.imaging.Glance
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.Idea
import com.trunks.cameraai.imaging.IdeaCoach
import com.trunks.cameraai.imaging.Ideas
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Optics
import com.trunks.cameraai.imaging.Place
import com.trunks.cameraai.imaging.Proposal
import com.trunks.cameraai.imaging.Proposer
import com.trunks.cameraai.imaging.Say
import com.trunks.cameraai.imaging.ShotPlan
import com.trunks.cameraai.imaging.Stage
import com.trunks.cameraai.imaging.SteadyTrigger
import com.trunks.cameraai.imaging.ZoomScale
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.size(88.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) { Icon(painterResource(R.drawable.ic_camera), null, Modifier.size(40.dp), MaterialTheme.colorScheme.primary) }
            Text(stringResource(R.string.permission_title), Modifier.padding(top = 24.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(stringResource(R.string.permission_body), Modifier.padding(top = 12.dp).widthIn(max = 420.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        // Where the thumb is.
        MainButton(onAllow, Modifier.fillMaxWidth()) { Text(stringResource(if (blocked) R.string.permission_settings else R.string.permission_allow)) }
        TextButton(onPick, Modifier.fillMaxWidth().padding(top = 4.dp).height(48.dp)) { Text(stringResource(R.string.open_photo)) }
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
    val screen = LocalWindowInfo.current.containerSize.let { if (it.width > 0) it.height / it.width.toFloat() else Shape.FULL.ratio }
    val message by model.message.collectAsStateWithLifecycle()
    // The last photo, also from before the app was closed.
    LaunchedEffect(Unit) { if (!model.library.state.value.loaded) model.library.refresh() }
    val active by model.skill.collectAsStateWithLifecycle()

    var live by remember { mutableStateOf(CameraUi()) }
    var front by rememberSaveable { mutableStateOf(false) }
    var flash by rememberSaveable { mutableStateOf(false) }
    var timer by rememberSaveable { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    /** Number of the photo being taken in a burst, or 0. */
    var burst by remember { mutableIntStateOf(0) }
    var burstOf by remember { mutableIntStateOf(0) }
    var waiting by remember { mutableStateOf<Job?>(null) }
    var manual by remember { mutableStateOf(Manual()) }
    /** Counts how often the camera was opened, because its settings start afresh each time. */
    var opened by remember { mutableIntStateOf(0) }
    var focusSpot by remember { mutableStateOf<Offset?>(null) }
    /** Brightness set by sliding on the picture, in stops. */
    var quickEv by remember { mutableFloatStateOf(0f) }
    var thumbs by remember { mutableStateOf<Map<Look, Bitmap>>(emptyMap()) }
    /** The colour proposal the user accepted in the AI mode. */
    var taken by remember { mutableStateOf<ColorAdvice?>(null) }
    /** In the AI mode: the pose to copy, and the place if the user said it. */
    var idea by remember { mutableStateOf<IdeaCoach?>(null) }
    val proposer = remember { Proposer(model.engine.poses) }
    val angleFirst = remember { AngleFirst() }
    val pictures by produceState(emptyMap<String, Bitmap>()) { value = withContext(Dispatchers.IO) { model.engine.posePictures } }
    var tab by remember { mutableStateOf(AiTab.POSES) }
    var looking by remember { mutableStateOf<FrameAnalyzer?>(null) }
    /** Whether the app chose the pose by itself. */
    var offered by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf<List<Idea>>(emptyList()) }
    var saidPlace by remember { mutableStateOf<Place?>(null) }
    /** In the action mode: the light is too weak for the shortest time. */
    var slower by remember { mutableStateOf(false) }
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
    val meter by controller.meter.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { worker.shutdown() } }
    LifecycleResumeEffect(Unit) { motion.start(); onPauseOrDispose { motion.stop() } }

    fun goTo(target: Float) {
        val choice = Optics.choose(lenses, target) ?: return
        mm = target
        if (choice.cameraId == cameraId) controller.zoom(choice.zoom) else cameraId = choice.cameraId
    }

    /** While the finger is on the ring the open camera goes as far as it can; another one is opened afterwards. */
    fun zoomTo(target: Float, done: Boolean) {
        val lens = lenses.find { it.cameraId == cameraId }
        if (done || lens == null) goTo(target) else {
            mm = target
            controller.zoom(target / lens.mainMm)
        }
    }

    val grade = when {
        mode.isScan -> Grade()
        mode == CameraMode.AI -> (taken ?: live.color.takeIf { settings.aiAuto })?.let { Grade(it.look, ColorGuide.STRENGTH, it.first.rounded()) } ?: Grade()
        else -> Grade(settings.look, settings.strength)
    }

    /** What the camera should do between photos. */
    val settled = when (mode) {
        CameraMode.MANUAL -> manual
        // A fixed time stops movement and the sensitivity follows the light.
        CameraMode.ACTION -> Manual(shutterNs = ExposureScale.SECOND / if (slower) 125 else 500, ev = evIndex(quickEv, abilities))
        // The lowest sensitivity makes each photo as long as the light allows.
        CameraMode.LONG -> Manual(iso = abilities.isos.firstOrNull(), ev = evIndex(quickEv, abilities))
        else -> Manual(ev = evIndex(quickEv, abilities))
    }
    val dim = mode == CameraMode.ACTION && (meter ?: 0f) < -1
    LaunchedEffect(mode) { slower = false }
    LaunchedEffect(dim) { if (dim) { delay(2500); slower = true } }

    suspend fun take() {
        val shotMode = mode
        // Papers are read from above, where the phone has no clear "up".
        controller.capture?.targetRotation = when (if (shotMode.isScan) 0 else motion.quarterTurns) {
            1 -> Surface.ROTATION_270
            2 -> Surface.ROTATION_180
            3 -> Surface.ROTATION_90
            else -> Surface.ROTATION_0
        }
        val finish = Finish(settings.shape.on(screen), grade.look, settings.design.takeIf { settings.frame }, settings.stamp, mm.takeIf { it > 0 && !front }?.roundToInt(), grade.strength, grade.first)
        val files = ArrayList<File>()
        val assisted = shotMode == CameraMode.AI && (settings.aiAuto || settings.aiFrame)
        val plan = if (assisted && settings.aiAuto) live.plan else ShotPlan.ONE
        val shots = when (plan) { ShotPlan.NIGHT -> 5; ShotPlan.HDR -> HDR_STEPS.size; ShotPlan.ONE -> shotMode.shots }
        val hdr = shotMode == CameraMode.HDR || plan == ShotPlan.HDR
        burstOf = shots
        // Pointing far up or down, the phone can not tell which way is level. The front camera sees the tilt mirrored.
        val tilt = motion.roll?.takeIf { abs(motion.pitch ?: 90f) < 50 }?.let(CompositionCoach::tiltFromLevel)?.let { if (front) -it else it }
        val raw = if (shotMode == CameraMode.MANUAL && settings.raw && rawAble == true) model.newShotFile(".dng") else null
        try {
            if (shots > 1) {
                for (i in 1..shots) {
                    burst = i
                    if (hdr && i > 1) controller.expose(quickEv + HDR_STEPS[i - 1])
                    val file = model.newShotFile()
                    try {
                        controller.take(file, null)
                    } catch (e: ImageCaptureException) {
                        file.delete()
                        if (files.isEmpty()) throw e
                        break // go on with the photos there are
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
            if (hdr) controller.apply(settled)
        }
        when (shotMode) {
            CameraMode.NIGHT, CameraMode.HDR, CameraMode.ACTION, CameraMode.LONG -> model.burstTaken(shotMode, files, finish)
            CameraMode.PORTRAIT -> model.portraitTaken(files[0], finish, settings.aperture, settings.bokeh)
            CameraMode.AI -> if (assisted) model.aiTaken(plan, files, tilt, finish)
            // The assistant proposed these colours, so the untouched photo is kept as well.
            else model.photoTaken(files[0], null, finish, keepOriginal = grade != Grade())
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

    fun press() {
        if (busy) return
        // A second press calls the countdown off.
        if (countdown > 0) { waiting?.cancel(); countdown = 0; return }
        if (timer == 0) shoot() else waiting = scope.launch {
            for (s in timer downTo 1) { countdown = s; delay(1000) }
            countdown = 0
            shootNow()
        }
    }
    val pressNow by rememberUpdatedState(::press)
    LaunchedEffect(Unit) { model.shutterKey.collect { pressNow() } }
    val manualNow by rememberUpdatedState(manual)
    val screenNow by rememberUpdatedState(screen)
    val settingsNow by rememberUpdatedState(settings)
    val stops = remember(lenses, front) { if (front) emptyList() else Optics.stops(lenses) }
    val zoomScale = remember(lenses, front) { if (front) null else ZoomScale.of(lenses) }
    val stopsNow by rememberUpdatedState(stops)
    val mmNow by rememberUpdatedState(mm)
    val lensNow by rememberUpdatedState(lenses.find { it.cameraId == cameraId })
    val ideaNow by rememberUpdatedState(idea)
    val tabNow by rememberUpdatedState(tab)

    /** Puts what the assistant has decided on the screen. */
    fun showProposal() {
        val now = proposer.now
        // A pose that nobody asked for waits until the framing is right.
        val shown = now?.takeIf { proposer.byHand || angleFirst.over }
        if (shown?.idea != idea?.idea) idea = shown?.let { p -> model.engine.poses[p.idea.pose]?.let { IdeaCoach(p.idea, it) } }
        order = now?.order.orEmpty()
        offered = shown != null && !proposer.byHand
    }

    fun propose(sight: Sight) {
        if (model.mode.value != CameraMode.AI || model.skill.value != null || busy) return
        if (!settingsNow.aiPoses || !settingsNow.coach) proposer.forget()
        else proposer.next(Glance(saidPlace ?: sight.place, sight.people, sight.bodies, sight.aspect, front), SystemClock.elapsedRealtime())
        if (proposer.now == null) angleFirst.forget()
        else if (!angleFirst.over && angleFirst.next(sight.direction?.stage, SystemClock.elapsedRealtime())) looking?.lookAgain()
        showProposal()
    }

    /** Zooms gently to the size of the framing the user is being led to. */
    suspend fun reach(times: Float) {
        val lens = lensNow ?: return
        val from = mmNow
        val to = (from * times).coerceIn(lens.minMm, lens.maxMm)
        for (i in 1..REACH_STEPS) {
            mm = from * (to / from).pow(i / REACH_STEPS.toFloat())
            controller.zoom(mm / lens.mainMm)
            delay(30)
        }
    }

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
        mode.isBurst -> ShotKind.FAST
        mode == CameraMode.MANUAL && settings.raw -> ShotKind.RAW
        else -> ShotKind.BEST
    }
    LaunchedEffect(front, cameraId, kind) {
        val trigger = SteadyTrigger()
        val main = ContextCompat.getMainExecutor(context)
        val analyzer = FrameAnalyzer(
            model.engine, motion, { model.mode.value }, { front }, { model.skill.value?.way?.goal }, { settingsNow.shape.on(screenNow) },
            coach = { settingsNow.coach },
            canZoom = { !front && lensNow.let { it != null && mmNow < it.maxMm * .95f } },
            // While a pose is copied, framings are only looked for when their tab is open.
            framing = { settingsNow.aiAngles && (model.mode.value != CameraMode.AI || ideaNow == null || tabNow == AiTab.ANGLES) },
            chosen = { ideaNow?.takeIf { model.mode.value == CameraMode.AI } },
            mm = { mmNow },
            names = { settingsNow.scenes && model.mode.value == CameraMode.PHOTO && model.skill.value == null },
            codes = { settingsNow.codes && (model.mode.value == CameraMode.PHOTO || model.mode.value == CameraMode.AI) },
            onAdvice = { sight ->
                main.execute {
                    controller.follow(sight.luma)
                    live = live.copy(
                        hint = sight.hint, subject = sight.lesson?.subject ?: sight.subject?.box, tilt = sight.tilt, suggested = sight.color.look, page = null,
                        color = sight.color, lesson = sight.lesson, direction = sight.direction, tip = sight.tip,
                        suggestedSkill = sight.skill, suggestedAngle = sight.angle, plan = sight.plan,
                        scene = sight.scene, code = sight.code, place = sight.place, coaching = sight.coaching, frames = sight.frames, people = sight.people, turns = motion.quarterTurns,
                    )
                    propose(sight)
                }
            },
            onPage = { page ->
                val steady = trigger.next(page)
                main.execute {
                    live = live.copy(page = page, subject = null, direction = null, tip = null, hint = null, tilt = null, histogram = null, peaks = null)
                    if (steady && settingsNow.autoScan && model.mode.value == CameraMode.DOCUMENT) shootNow()
                }
            },
            assists = { Assists(if (model.mode.value == CameraMode.MANUAL) settingsNow.proHistogram else settingsNow.histogram, settingsNow.peaks && model.mode.value == CameraMode.MANUAL && manualNow.focus != null) },
            onAssist = { frame -> main.execute { live = live.copy(histogram = frame.histogram, peaks = frame.peaks) } },
            wantsThumbs = { model.skill.value != null || model.mode.value.hasLooks || model.mode.value == CameraMode.MANUAL || model.mode.value == CameraMode.AI },
            onThumbs = { made -> main.execute { thumbs = made } },
        )
        looking = analyzer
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
    LaunchedEffect(settled) { controller.apply(settled) }
    // A flash needs the phone to work out the exposure itself.
    val canFlash = !(mode == CameraMode.MANUAL && manual.fixesExposure) && !mode.isBurst
    // A skill brings its own brightness and focal length.
    LaunchedEffect(active?.id, active?.angle) {
        val way = active?.way ?: return@LaunchedEffect
        quickEv = active?.skill?.ev ?: 0f
        focusSpot = null
        if (!front) way.goal.mm?.let { wanted -> stops.minByOrNull { abs(it - wanted) }?.let { goTo(it.toFloat()) } }
    }
    LaunchedEffect(flash, canFlash, opened) { controller.capture?.flashMode = if (flash && canFlash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF }
    LaunchedEffect(live.hint) { if (settings.coach && live.hint == Hint.GOOD && (live.subject != null || live.direction?.let { it.found > 0 } == true)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    val posed = idea != null && live.coaching?.say == Say.READY
    LaunchedEffect(posed) { if (posed) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    // Fires once each time the framing becomes right and stays so for a moment.
    val ready = mode == CameraMode.AI && settings.aiShutter && if (idea != null) posed else live.hint == Hint.GOOD
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        delay(900)
        // Not of just anything: there must be a subject, or a framing the user was led to.
        if (countdown == 0 && (idea != null || live.subject != null || live.direction?.let { it.found > 0 } == true)) shootNow()
    }
    // The hand brings the target to the middle, and the assistant does the rest.
    val near = live.direction?.let { it.stage == Stage.GUIDING && it.centred && it.zoom !in .92f..1.09f } == true
    LaunchedEffect(near, live.direction?.found) { if (near && mode == CameraMode.AI && !front && !busy) { delay(250); live.direction?.let { if (it.centred) reach(it.zoom) } } }
    LaunchedEffect(message) { if (message != null) { delay(3500); model.message.value = null } }
    LaunchedEffect(focusSpot, quickEv, manual.ev) { if (focusSpot != null) { delay(3000); focusSpot = null } }

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(grade, viewSize) { view.show(grade) }

    CameraContent(
        live.copy(
            mode = mode, settings = settings, flash = flash, timer = timer, countdown = countdown, busy = busy, lastShot = lastShot,
            pageCount = pages.size, cardSide = pages.count { it.card } % 2,
            stops = stops, zoom = zoomScale, mm = mm, manual = manual, abilities = abilities, reading = reading,
            rawAble = rawAble, burst = burst, burstOf = burstOf, skill = active, front = front, pictures = pictures, idea = idea.takeIf { mode == CameraMode.AI }, offered = offered, order = order,
            place = saidPlace ?: live.place, saidPlace = saidPlace, task = task?.let { stringResource(it.text, *it.args) },
            thumbs = thumbs, taken = taken, meter = meter, focusSpot = focusSpot, quickEv = if (mode == CameraMode.MANUAL) manual.ev * abilities.evStep else quickEv, message = message?.let { stringResource(it.text, *it.args) },
        ),
        CameraActions(
            shoot = ::press,
            mode = { if (it != mode) { if (active != null) model.stopSkill(it) else model.mode.value = it; taken = null; proposer.forget(); angleFirst.forget(); showProposal(); quickEv = 0f; focusSpot = null } },
            flip = { front = !front; proposer.forget(); angleFirst.forget(); showProposal() },
            flash = { flash = !flash },
            timer = { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 } },
            settings = model::change,
            pick = onPick,
            openLast = { model.open(Screen.Library(lastShot?.uri)) },
            openPages = { model.open(Screen.Scan) },
            focal = { goTo(it.toFloat()) },
            zoom = ::zoomTo,
            manual = { manual = it },
            takeColor = { taken = it },
            skill = model::useSkill,
            resetEv = { quickEv = 0f },
            idea = { next -> proposer.pick(next?.let { Proposal(it, order.takeIf { o -> it in o } ?: Ideas.suggest(saidPlace ?: live.place, live.people, front)) }); showProposal() },
            nextPose = { proposer.another(); showProposal() },
            flipPose = { idea = idea?.let { IdeaCoach(it.idea, it.shape, !it.flipped) } },
            frame = { next -> looking?.pick(next ?: -1) },
            tab = { tab = it },
            place = { saidPlace = it },
            reach = { live.direction?.let { scope.launch { reach(it.zoom) } } },
            openCode = { if (!context.openAddress(it)) model.message.value = Message(R.string.code_failed) },
            copy = { context.copy(it) },
            endSkill = { model.stopSkill(); quickEv = 0f },
        ),
    ) {
        AndroidView(
            { view },
            Modifier.fillMaxSize().onSizeChanged { viewSize = it }
                .pointerInput(Unit) { detectTapGestures { focusSpot = Offset(it.x / size.width, it.y / size.height); quickEv = active?.skill?.ev ?: 0f; controller.focusAt(it.x, it.y) } }
                .pointerInput(lenses, cameraId) {
                    /** What is left of a slide that was too short for a whole step. */
                    var slide = 0f
                    detectTransformGestures { _, pan, zoom, _ ->
                        // After a tap to focus, sliding up or down makes the picture brighter or darker.
                        val able = controller.abilities.value
                        if (focusSpot != null && zoom == 1f && able.evStep > 0) {
                            val stops = pan.y / -70.dp.toPx()
                            if (model.mode.value == CameraMode.MANUAL) {
                                if (manual.program != Program.MANUAL) { slide += stops / able.evStep; val whole = slide.toInt(); slide -= whole; if (whole != 0) manual = manual.copy(ev = (manual.ev + whole).coerceIn(able.ev)) }
                            } else quickEv = (quickEv + stops).coerceIn(able.ev.first * able.evStep, able.ev.last * able.evStep).coerceIn(-3f, 3f)
                        }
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

private const val REACH_STEPS = 14

/** Photos for one press of the shutter. The assistant decides for itself. */
private val CameraMode.shots
    get() = when (this) { CameraMode.NIGHT -> 8; CameraMode.HDR -> HDR_STEPS.size; CameraMode.ACTION -> 10; CameraMode.LONG -> 16; else -> 1 }

/** Stops of the photos for the HDR mode; the first one is the normal photo. */
private val HDR_STEPS = listOf(0f, -2f, 2f)

private fun evIndex(stops: Float, a: Abilities) = if (a.evStep > 0) (stops / a.evStep).roundToInt().coerceIn(a.ev) else 0

/** Phones before Android 13 can not run the shader; there the look appears only on the saved photo. */
val canPreviewLooks get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** The colours in use: corrections first, then a look at some strength. */
internal data class Grade(val look: Look = Look.NONE, val strength: Float = 1f, val first: ColorParams = ColorParams()) {
    val isPlain get() = first.isNeutral && (look == Look.NONE || strength == 0f)
}

/** Steps too small to see are dropped, so that the preview is not redrawn for nothing. */
internal fun ColorParams.rounded(): ColorParams {
    fun step(v: Float) = (v * 40).roundToInt() / 40f
    return ColorParams(step(exposure), step(contrast), step(highlights), step(shadows), step(saturation), step(warmth))
}

private suspend fun View.show(grade: Grade) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    if (grade.isPlain || width == 0) { setRenderEffect(null); return }
    val shader = withContext(Dispatchers.Default) { lookShader(grade, width, height) }
    setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun lookShader(grade: Grade, width: Int, height: Int): RuntimeShader {
    val n = ColorCube.SIZE
    val cube = grade.look.cube(grade.strength, grade.first).rgb
    // One square of red by green for each step of blue, side by side.
    val colors = IntArray(n * n * n) { i ->
        val blue = i % (n * n) / n
        val at = ((blue * n + i / (n * n)) * n + i % n) * 3
        android.graphics.Color.rgb(cube[at].toInt() and 0xff, cube[at + 1].toInt() and 0xff, cube[at + 2].toInt() and 0xff)
    }
    val table = Bitmap.createBitmap(colors, n * n, n, Bitmap.Config.ARGB_8888)
    return RuntimeShader(Look.SHADER).apply {
        setInputShader("cube", BitmapShader(table, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        setFloatUniform("size", width.toFloat(), height.toFloat())
        setFloatUniform("vignette", grade.look.vignette * grade.strength)
    }
}
