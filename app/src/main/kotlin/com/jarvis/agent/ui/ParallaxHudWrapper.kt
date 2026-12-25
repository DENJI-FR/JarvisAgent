package com.jarvis.agent.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.sin

@Immutable
data class ParallaxState(
    val normalizedX: Float = 0f,
    val normalizedY: Float = 0f
)

/**
 * Provides smooth, low-pass damped 3D tilt values (-1f..1f) from SensorManager
 * (TYPE_ROTATION_VECTOR preferred, falling back to TYPE_GYROSCOPE).
 * Automatically unregisters in ON_PAUSE and DisposableEffect dispose so zero battery
 * is used when the app is backgrounded.
 */
@Composable
fun rememberHudParallaxState(): State<ParallaxState> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state = remember { mutableStateOf(ParallaxState()) }

    DisposableEffect(context, lifecycleOwner) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val gyroSensor = if (rotationSensor == null) {
            sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        } else null
        val activeSensor = rotationSensor ?: gyroSensor

        if (sensorManager == null || activeSensor == null) {
            return@DisposableEffect onDispose { }
        }

        val rotMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var baselinePitch = 0f
        var baselineRoll = 0f
        var calibrated = false
        var smoothX = 0f
        var smoothY = 0f
        var gyroAccumX = 0f
        var gyroAccumY = 0f
        var lastGyroNs = 0L
        var registered = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val targetX: Float
                val targetY: Float

                if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                    SensorManager.getOrientation(rotMatrix, orientation)
                    val pitch = orientation[1]
                    val roll = orientation[2]
                    if (!calibrated) {
                        baselinePitch = pitch
                        baselineRoll = roll
                        calibrated = true
                    }
                    // Gentle auto-recenter so holding the phone comfortably keeps the HUD centered.
                    baselinePitch += (pitch - baselinePitch) * 0.008f
                    baselineRoll += (roll - baselineRoll) * 0.008f
                    targetX = (sin((roll - baselineRoll).toDouble()) * 2.4).toFloat().coerceIn(-1f, 1f)
                    targetY = (sin((pitch - baselinePitch).toDouble()) * 2.4).toFloat().coerceIn(-1f, 1f)
                } else {
                    val dt = if (lastGyroNs != 0L) (event.timestamp - lastGyroNs) / 1_000_000_000f else 0f
                    lastGyroNs = event.timestamp
                    gyroAccumX = (gyroAccumX * 0.94f + event.values[1] * dt * 1.4f).coerceIn(-1f, 1f)
                    gyroAccumY = (gyroAccumY * 0.94f + event.values[0] * dt * 1.4f).coerceIn(-1f, 1f)
                    targetX = gyroAccumX
                    targetY = gyroAccumY
                }

                // Smooth low-pass damping for calm holographic inertia.
                smoothX += (targetX - smoothX) * 0.12f
                smoothY += (targetY - smoothY) * 0.12f
                state.value = ParallaxState(normalizedX = smoothX, normalizedY = smoothY)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun startSensor() {
            if (!registered) {
                calibrated = false
                lastGyroNs = 0L
                sensorManager.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_GAME)
                registered = true
            }
        }

        fun stopSensor() {
            if (registered) {
                sensorManager.unregisterListener(listener)
                registered = false
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> startSensor()
                Lifecycle.Event.ON_PAUSE -> stopSensor()
                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            startSensor()
        }

        onDispose {
            stopSensor()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return state
}
