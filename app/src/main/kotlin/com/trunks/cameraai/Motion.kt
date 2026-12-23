package com.trunks.cameraai

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Tracks how the phone is held. */
class Motion(context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)

    /** Degrees turned clockwise from upright portrait, or null when the phone lies flat. */
    @Volatile var roll: Float? = null
        private set

    /** Clockwise quarter turns from upright portrait, 0..3. Keeps its last value while the phone lies flat. */
    @Volatile var quarterTurns = 0
        private set

    /** Where the back camera points: 0 is level, -90 straight down. Null until it is known. */
    @Volatile var pitch: Float? = null
        private set

    @Volatile var shake = 0f
        private set

    fun start() {
        val tilt = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        listOfNotNull(tilt, sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)).forEach {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() = sensors.unregisterListener(this)

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            shake = shake * 0.7f + sqrt(x * x + y * y + z * z) * 0.3f
            return
        }
        roll = rollOf(x, y, z)
        pitch = pitchOf(x, y, z)
        roll?.let { r ->
            // Switch only well past the halfway point, so the frame does not flip back and forth.
            val away = abs(((r - quarterTurns * 90f + 540f) % 360f) - 180f)
            if (away > 55f) quarterTurns = ((r / 90f).roundToInt() + 4) % 4
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/** @return -180..180, or null when the screen points mostly up or down */
internal fun rollOf(x: Float, y: Float, z: Float): Float? {
    val length = sqrt(x * x + y * y + z * z)
    if (length < 1f || abs(z) / length > 0.87f) return null
    return Math.toDegrees(atan2(-x, y).toDouble()).toFloat()
}

/** The back camera looks down when the screen, and with it the third axis, points up. */
internal fun pitchOf(x: Float, y: Float, z: Float): Float? {
    val length = sqrt(x * x + y * y + z * z)
    return if (length < 1f) null else -Math.toDegrees(asin((z / length).toDouble().coerceIn(-1.0, 1.0))).toFloat()
}
