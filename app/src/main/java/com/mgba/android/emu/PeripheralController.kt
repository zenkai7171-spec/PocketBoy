package com.mgba.android.emu

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Surface
import android.view.WindowManager

/**
 * Maps libmgba cartridge peripherals to Android hardware:
 * - mPERIPH_RUMBLE -> Vibrator (amplitude-scaled VibrationEffect)
 * - mPERIPH_ROTATION -> SensorManager accelerometer (tilt X/Y) & gyroscope (Z)
 */
class PeripheralController(
    context: Context,
    private val onRotationSample: (tiltX: Int, tiltY: Int, gyroZ: Int) -> Unit,
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var sensorsRegistered = false
    private var lastTiltX = 0
    private var lastTiltY = 0
    private var lastGyroZ = 0
    private var lastRumbleActive = false
    private var lastRumblePulseMs = 0L

    fun startRotationSensors() {
        if (sensorsRegistered || sensorManager == null) return
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (accel != null) {
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
        }
        if (gyro != null) {
            sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME)
        }
        sensorsRegistered = accel != null || gyro != null
    }

    fun stopRotationSensors() {
        if (!sensorsRegistered) return
        sensorManager?.unregisterListener(this)
        sensorsRegistered = false
        lastTiltX = 0
        lastTiltY = 0
        lastGyroZ = 0
        onRotationSample(0, 0, 0)
    }

    fun updateRumble(intensity: Float, enabled: Boolean) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        if (!enabled || intensity <= 0.05f) {
            if (lastRumbleActive) {
                runCatching { vib.cancel() }
                lastRumbleActive = false
            }
            return
        }
        val now = System.currentTimeMillis()
        // Re-trigger short continuous pulses so rumble follows cartridge motor duty cycle smoothly.
        if (!lastRumbleActive || now - lastRumblePulseMs >= 32L) {
            val amp = (intensity.coerceIn(0f, 1f) * 255f).toInt().coerceIn(30, 255)
            val effect = if (vib.hasAmplitudeControl()) {
                VibrationEffect.createOneShot(45L, amp)
            } else {
                VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            runCatching { vib.vibrate(effect) }
            lastRumbleActive = true
            lastRumblePulseMs = now
        }
    }

    fun stopRumble() {
        if (lastRumbleActive) {
            runCatching { vibrator?.cancel() }
            lastRumbleActive = false
        }
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                windowManager?.currentWindowMetrics
                appContext.display?.rotation ?: windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            } else {
                windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            }
        }.getOrDefault(Surface.ROTATION_0)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                // Convert m/s^2 to g-units and rotate axes to match current screen orientation.
                val rawX = event.values[0] / SensorManager.GRAVITY_EARTH
                val rawY = event.values[1] / SensorManager.GRAVITY_EARTH
                val (gx, gy) = when (currentDisplayRotation()) {
                    Surface.ROTATION_90 -> -rawY to rawX
                    Surface.ROTATION_180 -> -rawX to -rawY
                    Surface.ROTATION_270 -> rawY to -rawX
                    else -> rawX to rawY
                }
                // Match mGBA's fixed-point tilt scaling (see psp2-context.c).
                lastTiltX = (gx * 0x30000000L.toDouble()).coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()
                lastTiltY = (gy * -0x30000000L.toDouble()).coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()
                onRotationSample(lastTiltX, lastTiltY, lastGyroZ)
            }
            Sensor.TYPE_GYROSCOPE -> {
                // rad/s scaled to mGBA gyro Z fixed-point units (see psp2-context.c).
                val gz = event.values[2]
                lastGyroZ = (gz * -0x8000000L.toDouble()).coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()
                onRotationSample(lastTiltX, lastTiltY, lastGyroZ)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
