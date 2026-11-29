/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread

class APSensor(val context: Context, var sensitivity: Float, val handler: Handler) :
    ColumbusSensor() {
    val samplingIntervalNs: Long
    val sensorManager: SensorManager?
    val accelerometer: Sensor?
    val gyroscope: Sensor?
    val heuristicMode: Boolean
    val tap: TapRT
    val callback: APCallback
    @Volatile private var isListening: Boolean = false
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null

    init {
        sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        tap = TapRT(context, 153_600_000L)
        heuristicMode = isHeuristicMode(context) || tap.tflite?.isModelLoaded != true
        gyroscope = if (heuristicMode) {
            null
        } else {
            sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        }
        samplingIntervalNs = SAMPLING_PERIOD_US * 1000L
        callback = APCallback()
    }

    override fun isListening(): Boolean {
        return isListening
    }

    fun setListening(listening: Boolean) {
        isListening = listening
    }

    private fun ensureSensorHandler(): Handler {
        val existing = sensorHandler
        if (existing != null && sensorThread?.isAlive == true) {
            return existing
        }
        val thread = HandlerThread("ColumbusAPSensor").apply { start() }
        val h = Handler(thread.looper)
        sensorThread = thread
        sensorHandler = h
        return h
    }

    private fun stopSensorThread() {
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
    }

    inner class APCallback : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

        override fun onSensorChanged(event: SensorEvent?) {
            if (event == null || !isListening) {
                return
            }

            val evType: Int = event.sensor?.type ?: return
            val evArr: FloatArray = event.values ?: return
            if (evArr.size < 3) return
            tap.updateData(
                evType,
                evArr[0],
                evArr[1],
                evArr[2],
                event.timestamp,
                samplingIntervalNs,
                heuristicMode,
            )
            val timing: Int = tap.checkDoubleTapTiming(event.timestamp)
            when (timing) {
                1 -> handler.post { reportGestureDetected(2) }
                2 -> handler.post { reportGestureDetected(1) }
            }
        }

        fun setListening(listening: Boolean, samplingPeriodUs: Int) {
            val missingRequiredSensor =
                accelerometer == null || (!heuristicMode && gyroscope == null)
            if (!listening || missingRequiredSensor) {
                sensorManager?.unregisterListener(callback)
                this@APSensor.setListening(false)
                stopSensorThread()
            } else {
                val targetHandler = ensureSensorHandler()
                val accBatchUs =
                    if ((accelerometer?.fifoMaxEventCount ?: 0) > 0) MAX_REPORT_LATENCY_US else 0
                sensorManager?.registerListener(
                    callback,
                    accelerometer,
                    samplingPeriodUs,
                    accBatchUs,
                    targetHandler,
                )
                if (!heuristicMode && gyroscope != null) {
                    val gyroBatchUs =
                        if (gyroscope.fifoMaxEventCount > 0) MAX_REPORT_LATENCY_US else 0
                    sensorManager?.registerListener(
                        callback,
                        gyroscope,
                        samplingPeriodUs,
                        gyroBatchUs,
                        targetHandler,
                    )
                }
                this@APSensor.setListening(true)
            }
        }

        fun updateSensitivity() {
            val action = Runnable {
                tap.apply {
                    positivePeakDetector.minNoiseTolerate = sensitivity
                    reset(heuristicMode)
                }
            }
            sensorHandler?.post(action) ?: action.run()
        }
    }

    override fun startListening() {
        if (isListening) return
        val windowSamples = (153_600_000L / samplingIntervalNs).toInt().coerceAtLeast(16)
        tap.apply {
            lowpassAcc.para = 1f
            lowpassGyro.para = 1f
            highpassAcc.para = 0.05f
            highpassGyro.para = 0.05f
            positivePeakDetector.minNoiseTolerate = sensitivity
            positivePeakDetector.windowSize = windowSamples
            negativePeakDetector.minNoiseTolerate = 0.015f
            negativePeakDetector.windowSize = windowSamples
            reset(heuristicMode)
        }
        callback.setListening(true, SAMPLING_PERIOD_US)
    }

    override fun stopListening() {
        callback.setListening(false, SAMPLING_PERIOD_US)
    }

    override fun updateSensitivity(sensitivity: Float) {
        this.sensitivity = sensitivity
        callback.updateSensitivity()
    }

    override fun close() {
        stopListening()
        tap.close()
    }

    companion object {
        // 200 Hz (5 ms) with 50 ms hardware FIFO batching (~20 wakeups/sec instead of 400-500 Hz)
        private const val SAMPLING_PERIOD_US = 5000
        private const val MAX_REPORT_LATENCY_US = 50_000
    }
}
