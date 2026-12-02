/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.gates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.PowerManager

class PowerSaveState(context: Context, handler: Handler) : Gate(context, handler, 2) {
    private var batterySaverEnabled: Boolean = false
    private var isDeviceInteractive: Boolean = false
    private var receiverRegistered: Boolean = false
    private val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val powerReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null) return
                refreshStatus()
            }
        }

    fun refreshStatus() {
        val powerManager = pm ?: return
        val state = powerManager.getPowerSaveState(PowerManager.ServiceType.OPTIONAL_SENSORS)
        batterySaverEnabled = state?.batterySaverEnabled ?: false
        isDeviceInteractive = powerManager.isInteractive
        setBlocking(batterySaverEnabled && !isDeviceInteractive)
    }

    override fun onActivate() {
        if (!receiverRegistered) {
            val intentFilter =
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
            context.registerReceiver(powerReceiver, intentFilter)
            receiverRegistered = true
        }
        refreshStatus()
    }

    override fun onDeactivate() {
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(powerReceiver)
            } catch (_: IllegalArgumentException) {}
            receiverRegistered = false
        }
        setBlocking(false)
    }
}
