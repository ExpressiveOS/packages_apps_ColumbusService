/*
 * SPDX-FileCopyrightText: Kieron Quinn
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.gates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.PowerManager
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.roundToInt
import kotlin.math.sqrt

class TableDetection(context: Context, val handler: Handler) : Gate(context, handler, 2) {

    private val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var sensorRegistered = false
    private var receiverRegistered = false

    private val screenReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refreshListening()
            }
        }

    private val sensorListener =
        object : SensorEventListener {
            private var wasFlat: Boolean = false

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

            override fun onSensorChanged(event: SensorEvent?) {
                val values = event?.values ?: return
                if (values.size < 3) return

                val x = values[0].toDouble()
                val y = values[1].toDouble()
                val z = values[2].toDouble()
                val norm = sqrt(x * x + y * y + z * z)

                val inclination =
                    if (norm > 0.0) {
                        Math.toDegrees(acos((z / norm).coerceIn(-1.0, 1.0))).roundToInt()
                    } else {
                        0
                    }

                val isFlat =
                    norm > 8.0 && inclination < 5 && abs(x / norm) < 0.25 && abs(y / norm) < 0.25

                if (wasFlat != isFlat) {
                    wasFlat = isFlat
                    setBlocking(isFlat)
                }
            }
        }

    private fun startSensor() {
        if (sensorRegistered) return
        val acc = accelerometer ?: return
        val sm = sensorManager ?: return
        if (sm.registerListener(sensorListener, acc, SensorManager.SENSOR_DELAY_NORMAL, handler)) {
            sensorRegistered = true
        }
    }

    private fun stopSensor() {
        if (sensorRegistered) {
            sensorManager?.unregisterListener(sensorListener)
            sensorRegistered = false
        }
        setBlocking(false)
    }

    private fun refreshListening() {
        // Never keep an AP accelerometer awake while the screen is off
        if (pm?.isInteractive == true) {
            startSensor()
        } else {
            stopSensor()
        }
    }

    override fun onActivate() {
        if (accelerometer == null || sensorManager == null) {
            return
        }
        if (!receiverRegistered) {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
            context.registerReceiver(screenReceiver, filter)
            receiverRegistered = true
        }
        setBlocking(false)
        refreshListening()
    }

    override fun onDeactivate() {
        stopSensor()
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(screenReceiver)
            } catch (_: IllegalArgumentException) {}
            receiverRegistered = false
        }
    }
}
