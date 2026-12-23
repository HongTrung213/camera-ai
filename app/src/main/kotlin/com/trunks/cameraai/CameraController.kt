package com.trunks.cameraai

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.trunks.cameraai.imaging.Exposure
import com.trunks.cameraai.imaging.ExposureScale
import com.trunks.cameraai.imaging.Lens
import com.trunks.cameraai.imaging.LightMeter
import com.trunks.cameraai.imaging.Optics
import com.trunks.cameraai.imaging.SensorColors
import com.trunks.cameraai.imaging.WhiteLight
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** [kelvin] is roughly the light each is meant for. */
enum class WhiteBalance(val mode: Int, val kelvin: Int) {
    AUTO(CameraMetadata.CONTROL_AWB_MODE_AUTO, 5500),
    LAMP(CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT, 2800),
    TUBE(CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT, 4000),
    SUN(CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT, 5500),
    CLOUD(CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, 6500),
    SHADE(CameraMetadata.CONTROL_AWB_MODE_SHADE, 7500),
}

/** What the user has fixed by hand. Null means the phone decides. */
data class Manual(
    val iso: Int? = null,
    val shutterNs: Long? = null,
    /** 0 is far away, 1 is as near as the lens can focus. */
    val focus: Float? = null,
    /** Exposure compensation in thirds of a stop or whatever step the phone uses. */
    val ev: Int = 0,
    val balance: WhiteBalance = WhiteBalance.AUTO,
    /** Colour temperature of the light, which takes the place of [balance]. */
    val kelvin: Int? = null,
    /** Keeps the exposure as it is now, whatever comes into view. */
    val locked: Boolean = false,
) {
    val fixesExposure get() = iso != null || shutterNs != null
}

/** What the open camera can do by hand. An empty list means the phone does not let apps set it. */
data class Abilities(
    val isos: List<Int> = emptyList(),
    val shutters: List<Long> = emptyList(),
    val focus: Boolean = false,
    val ev: IntRange = 0..0,
    val evStep: Float = 0f,
    val balances: List<WhiteBalance> = listOf(WhiteBalance.AUTO),
    /** Colour temperatures that can be set. */
    val kelvins: List<Int> = emptyList(),
)

/** Settings of the frame on screen. */
data class Reading(val iso: Int = 0, val shutterNs: Long = 0, val aperture: Float = 0f)

/** BEST takes its time, FAST is for several photos in a row, and RAW also gives the sensor data. */
enum class ShotKind { BEST, FAST, RAW }

/** Owns CameraX. Call it from the main thread. */
@OptIn(ExperimentalCamera2Interop::class)
class CameraController(private val context: Context, private val view: PreviewView, private val worker: Executor) {
    val lenses = MutableStateFlow<List<Lens>>(emptyList())
    val abilities = MutableStateFlow(Abilities())
    val reading = MutableStateFlow(Reading())

    /** Stops above or below the right exposure while the user sets it; null while the phone does. */
    val meter = MutableStateFlow<Float?>(null)

    var capture: ImageCapture? = null
        private set

    /** Whether the open camera gives apps the sensor's raw data; null until it is known. */
    val rawAble = MutableStateFlow<Boolean?>(null)

    private fun build(kind: ShotKind): ImageCapture = ImageCapture.Builder()
        .setCaptureMode(if (kind == ShotKind.FAST) ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY else ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(FOUR_BY_THREE).build())
        .apply { if (kind == ShotKind.RAW) setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG) }
        .build()

    /** Takes one photo into [jpeg], and the raw data into [raw] when it was asked for and the camera can. */
    suspend fun take(jpeg: File, raw: File?) = suspendCancellableCoroutine { wait ->
        val capture = checkNotNull(capture) { "the camera is not open" }
        val withRaw = raw != null && capture.outputFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG
        var left = if (withRaw) 2 else 1
        val done = object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) { if (--left == 0 && wait.isActive) wait.resume(Unit) }
            override fun onError(e: ImageCaptureException) { if (wait.isActive) wait.resumeWithException(e) }
        }
        val main = ContextCompat.getMainExecutor(context)
        val picture = ImageCapture.OutputFileOptions.Builder(jpeg).build()
        if (withRaw) capture.takePicture(ImageCapture.OutputFileOptions.Builder(raw!!).build(), picture, main, done) else capture.takePicture(picture, main, done)
    }

    private var camera: Camera? = null
    private var isoRange = 0..0
    private var shutterRange = 0L..0L
    private var nearest = 0f
    /** Set when the phone works out colours from a temperature by itself. */
    private var kelvinRange: IntRange? = null
    private var sensorColors = emptyList<SensorColors>()
    private var manual = Manual()

    /** The last values the phone chose by itself; the starting point when the user fixes only one of the two. */
    @Volatile private var metered = Exposure(100, ExposureScale.SECOND / 60)

    suspend fun listLenses() {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val manager = context.getSystemService(CameraManager::class.java)
        val found = provider.availableCameraInfos.mapNotNull { info ->
            runCatching { describe(manager, Camera2CameraInfo.from(info).cameraId) }.getOrElse { Log.w(AppModel.TAG, "read lens", it); null }
        }
        lenses.value = found
    }

    private fun describe(manager: CameraManager, id: String): Lens? {
        val c = manager.getCameraCharacteristics(id)
        if (c[CameraCharacteristics.LENS_FACING] != CameraMetadata.LENS_FACING_BACK) return null
        val main = c.equivalentMm() ?: return null
        // Behind a joined camera the phone names each real lens.
        val natives = c.physicalCameraIds.mapNotNull { runCatching { manager.getCameraCharacteristics(it).equivalentMm() }.getOrNull() }
        val zoom = if (Build.VERSION.SDK_INT >= 30) c[CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE] else null
        val max = zoom?.upper ?: c[CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM] ?: 1f
        return Lens(id, main, (natives + main).distinct().sorted(), zoom?.lower ?: 1f, max)
    }

    private fun CameraCharacteristics.equivalentMm(): Float? {
        val size = get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
        val focal = get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return null
        return Optics.equivalentMm(focal, size.width, size.height)
    }

    /** @param cameraId a back camera, or null for the phone's default one */
    suspend fun open(owner: LifecycleOwner, front: Boolean, cameraId: String?, kind: ShotKind, analyzer: ImageAnalysis.Analyzer) {
        val previewBuilder = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(FOUR_BY_THREE).build())
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) = note(result)
        })
        val preview = previewBuilder.build().apply { surfaceProvider = view.surfaceProvider }
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder().setAspectRatioStrategy(FOUR_BY_THREE)
                    .setResolutionStrategy(ResolutionStrategy(Size(960, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build(),
            )
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build().apply { setAnalyzer(worker, analyzer) }

        val provider = ProcessCameraProvider.awaitInstance(context)
        val wanted = when {
            front -> CameraSelector.DEFAULT_FRONT_CAMERA
            cameraId != null -> CameraSelector.Builder().addCameraFilter { all -> all.filter { Camera2CameraInfo.from(it).cameraId == cameraId } }.build()
            else -> CameraSelector.DEFAULT_BACK_CAMERA
        }
        val fallback = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        val selector = if (provider.hasCamera(wanted)) wanted else fallback
        val able = ImageCapture.OUTPUT_FORMAT_RAW_JPEG in ImageCapture.getImageCaptureCapabilities(provider.getCameraInfo(selector)).supportedOutputFormats
        fun bind(kind: ShotKind): Camera {
            provider.unbindAll()
            val next = build(kind)
            return provider.bindToLifecycle(owner, selector, preview, next, analysis).also { capture = next }
        }
        val opened = if (kind == ShotKind.RAW && able) {
            try {
                bind(ShotKind.RAW).also { rawAble.value = true }
            } catch (e: IllegalArgumentException) {
                Log.w(AppModel.TAG, "raw does not work together with the preview", e)
                rawAble.value = false
                bind(ShotKind.BEST)
            }
        } else {
            rawAble.value = able
            bind(if (kind == ShotKind.RAW) ShotKind.BEST else kind)
        }
        camera = opened
        readAbilities(opened)
        apply(manual)
    }

    private fun readAbilities(camera: Camera) {
        val info = Camera2CameraInfo.from(camera.cameraInfo)
        val can = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        val sensor = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in can
        isoRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let { it.lower..it.upper } ?: 0..0
        shutterRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { it.lower..minOf(it.upper, LONGEST) } ?: 0L..0L
        nearest = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        kelvinRange = if (Build.VERSION.SDK_INT >= 36 && info.getCameraCharacteristic(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES)?.contains(CameraMetadata.COLOR_CORRECTION_MODE_CCT) == true) {
            info.getCameraCharacteristic(CameraCharacteristics.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE)?.let { it.lower..it.upper }
        } else null
        sensorColors = if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in can) readColors(info) else emptyList()
        val modes = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: intArrayOf()
        val ev = camera.cameraInfo.exposureState
        abilities.value = Abilities(
            isos = if (sensor) ExposureScale.isos(isoRange) else emptyList(),
            shutters = if (sensor) ExposureScale.shutters(shutterRange) else emptyList(),
            focus = sensor && nearest > 0f,
            ev = if (ev.isExposureCompensationSupported) ev.exposureCompensationRange.let { it.lower..it.upper } else 0..0,
            evStep = ev.exposureCompensationStep.toFloat(),
            balances = WhiteBalance.entries.filter { it == WhiteBalance.AUTO || it.mode in modes },
            kelvins = kelvinRange?.let { range -> WhiteLight.STEPS.filter { it in range } } ?: if (CameraMetadata.CONTROL_AWB_MODE_OFF in modes && sensorColors.isNotEmpty()) WhiteLight.STEPS else emptyList(),
        )
    }

    /** The maker's measurements of the sensor, which phones with raw photos carry along. */
    private fun readColors(info: Camera2CameraInfo): List<SensorColors> {
        fun <T> read(key: CameraCharacteristics.Key<T>) = info.getCameraCharacteristic(key)
        fun one(light: Int?, from: ColorSpaceTransform?, to: ColorSpaceTransform?): SensorColors? {
            if (light == null || from == null || to == null) return null
            fun numbers(m: ColorSpaceTransform) = DoubleArray(9) { m.getElement(it % 3, it / 3).toDouble() }
            val colors = SensorColors(WhiteLight.ofIlluminant(light), numbers(from), numbers(to))
            // Some phones fill these in with zeros.
            return colors.takeIf { c -> (c.fromXyz + c.toXyz).all { it.isFinite() } && (0..2).all { row -> (0..2).sumOf { c.toXyz[row * 3 + it] } > .3 } && WhiteLight.STEPS.all { WhiteLight.isSound(it, c) } }
        }
        return listOfNotNull(
            one(read(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1), read(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1), read(CameraCharacteristics.SENSOR_FORWARD_MATRIX1)),
            one(read(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt(), read(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2), read(CameraCharacteristics.SENSOR_FORWARD_MATRIX2)),
        )
    }

    private fun note(result: CaptureResult) {
        val iso = result[CaptureResult.SENSOR_SENSITIVITY] ?: return
        val time = result[CaptureResult.SENSOR_EXPOSURE_TIME] ?: return
        if (result[CaptureResult.CONTROL_AE_MODE] != CameraMetadata.CONTROL_AE_MODE_OFF) metered = Exposure(iso, time)
        reading.value = Reading(iso, time, result[CaptureResult.LENS_APERTURE] ?: 0f)
    }

    /** How bright the phone's own exposure makes the picture, which is what the metering here aims for. */
    private var goal = 115.0

    /**
     * Takes the brightness of a preview frame. Android turns its automatic exposure off as soon as an app fixes the
     * ISO or the shutter, so the other one is kept right from here.
     */
    fun follow(luma: Double) {
        val m = manual
        val wanted = 2.0.pow(m.ev * abilities.value.evStep / 2.2)
        if (!m.fixesExposure || abilities.value.isos.isEmpty()) {
            meter.value = null
            if (!m.locked) goal += ((luma / wanted).coerceIn(80.0, 140.0) - goal) * .1
            return
        }
        val both = m.iso != null && m.shutterNs != null
        val off = LightMeter.stopsOff(luma, if (both) goal else goal * wanted)
        meter.value = off.toFloat()
        if (both || m.locked) return
        val now = ExposureScale.resolve(m.iso, m.shutterNs, metered, isoRange, shutterRange) ?: return
        // Longer than a quarter of a second nobody can hold still, so the picture gets darker instead.
        val next = LightMeter.follow(now, m.iso != null, off, isoRange, shutterRange.first..minOf(shutterRange.last, ExposureScale.SECOND / 4))
        if (next != now) { metered = next; apply(m) }
    }

    fun apply(next: Manual) {
        manual = next
        val camera = camera ?: return
        val options = CaptureRequestOptions.Builder()
        val exposure = if (abilities.value.isos.isEmpty()) null else ExposureScale.resolve(next.iso, next.shutterNs, metered, isoRange, shutterRange)
        if (exposure != null) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, exposure.iso)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure.shutterNs)
        }
        if (exposure == null && next.locked) options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
        if (next.focus != null && nearest > 0f) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            // Most of the visible change happens close by, so give near distances more of the slider.
            options.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, next.focus * next.focus * nearest)
        }
        if (next.kelvin != null && abilities.value.kelvins.isNotEmpty()) options.light(next.kelvin)
        else if (next.balance != WhiteBalance.AUTO && next.balance in abilities.value.balances) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, next.balance.mode)
        }
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(options.build())
        if (exposure == null && next.ev in abilities.value.ev) camera.cameraControl.setExposureCompensationIndex(next.ev)
    }

    private fun CaptureRequestOptions.Builder.light(kelvin: Int) {
        setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
        if (Build.VERSION.SDK_INT >= 36 && kelvinRange != null) {
            setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_CCT)
            setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_COLOR_TEMPERATURE, kelvin)
            setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_COLOR_TINT, 0)
            return
        }
        val b = WhiteLight.balance(kelvin, sensorColors)
        setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
        setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(b.red, b.green, b.green, b.blue))
        setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_TRANSFORM, ColorSpaceTransform(IntArray(18) { if (it % 2 == 0) (b.toSrgb[it / 2] * 10000).roundToInt() else 10000 }))
    }

    /** Makes the picture [stops] brighter or darker than usual and waits until the camera has done so. */
    suspend fun expose(stops: Float) {
        val camera = camera ?: return
        val able = abilities.value
        if (able.evStep <= 0) return
        val done = camera.cameraControl.setExposureCompensationIndex((stops / able.evStep).roundToInt().coerceIn(able.ev))
        withTimeoutOrNull(1500) {
            suspendCancellableCoroutine { wait -> done.addListener({ if (wait.isActive) wait.resume(Unit) }, ContextCompat.getMainExecutor(context)) }
        }
        delay(200) // a few more frames, so that the exposure settles
    }

    fun zoom(ratio: Float) {
        val camera = camera ?: return
        val range = camera.cameraInfo.zoomState.value ?: return
        camera.cameraControl.setZoomRatio(ratio.coerceIn(range.minZoomRatio, range.maxZoomRatio))
    }

    /** Focuses and measures light at a point of the preview, in pixels of the view. */
    fun focusAt(x: Float, y: Float) {
        val point = view.meteringPointFactory.createPoint(x, y)
        camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    private companion object {
        val FOUR_BY_THREE = AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)
        /** Longer times freeze the preview for so long that the app looks stuck. */
        const val LONGEST = 2 * ExposureScale.SECOND
    }
}
