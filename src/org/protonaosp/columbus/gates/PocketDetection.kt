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
import android.hardware.SensorEventCallback
import android.hardware.SensorManager
import android.os.Handler
import android.os.PowerManager
import org.protonaosp.columbus.dlog

class PocketDetection(context: Context, val handler: Handler) : Gate(context, handler, 2) {

    private val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val powerReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                refreshStatus()
            }
        }
    private var receiverRegistered = false
    private var sensorRegistered = false
    private var wasBlocked = false
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val proximitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val proximityMax: Float? = proximitySensor?.maximumRange
    private val sensorListener =
        object : SensorEventCallback() {
            override fun onSensorChanged(event: SensorEvent?) {
                if (proximitySensor == null || proximityMax == null) return

                val value = event?.values?.getOrNull(0)
                if (value == null) {
                    setBlocking(false)
                    return
                }

                val isBlocked = value < proximityMax
                if (isBlocked != wasBlocked) {
                    wasBlocked = isBlocked
                    handler.post { setBlocking(isBlocked) }
                }
            }
        }

    fun refreshStatus() {
        if (pm?.isInteractive == false) {
            startListeningForPocket()
        } else {
            stopListeningForPocket()
        }
    }

    fun startListeningForPocket() {
        if (sensorRegistered) return
        val sensor = proximitySensor ?: return
        val sm = sensorManager ?: return
        if (sm.registerListener(sensorListener, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler)) {
            sensorRegistered = true
        }
    }

    fun stopListeningForPocket() {
        if (sensorRegistered) {
            sensorManager?.unregisterListener(sensorListener)
            sensorRegistered = false
        }
        setBlocking(false)
        wasBlocked = false
    }

    override fun onActivate() {
        if (proximitySensor == null || sensorManager == null) {
            dlog(TAG, "Proximity sensor not available. Pocket detection disabled.")
            return
        }
        if (!receiverRegistered) {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
            context.registerReceiver(powerReceiver, filter)
            receiverRegistered = true
        }
        refreshStatus()
        setBlocking(false)
    }

    override fun onDeactivate() {
        stopListeningForPocket()
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(powerReceiver)
            } catch (_: IllegalArgumentException) {}
            receiverRegistered = false
        }
    }

    companion object {
        private const val TAG: String = "PocketDetection"
    }
}
