/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.gates

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet
import org.protonaosp.columbus.R

abstract class Gate(var context: Context, handler: Handler, handlerType: Int) {
    @Volatile private var active: Boolean = false
    @Volatile private var isBlocked: Boolean = false
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val stateLock = Any()
    private var notifyHandler: Handler =
        if (handlerType == 2) {
            Handler.createAsync(Looper.getMainLooper())
        } else {
            handler
        }

    val duration: Long
        get() {
            return context.resources.getInteger(R.integer.default_gate_duration_ms).toLong()
        }

    interface Listener {
        fun onGateChanged(gate: Gate)
    }

    private fun maybeActivate() {
        val shouldActivate = synchronized(stateLock) {
            if (active || listeners.isEmpty()) {
                false
            } else {
                active = true
                true
            }
        }
        if (shouldActivate) {
            onActivate()
        }
    }

    private fun maybeDeactivate() {
        val shouldDeactivate = synchronized(stateLock) {
            if (!active || listeners.isNotEmpty()) {
                false
            } else {
                active = false
                true
            }
        }
        if (shouldDeactivate) {
            onDeactivate()
        }
    }

    private fun notifyListeners() {
        if (!active) return
        for (it in listeners) {
            notifyHandler.post { it.onGateChanged(this) }
        }
    }

    fun isBlocking(): Boolean {
        return active && isBlocked
    }

    abstract fun onActivate()

    abstract fun onDeactivate()

    fun registerListener(listener: Listener) {
        listeners.add(listener)
        maybeActivate()
    }

    fun setBlocking(isBlocked: Boolean) {
        val changed = synchronized(stateLock) {
            if (this.isBlocked == isBlocked) {
                false
            } else {
                this.isBlocked = isBlocked
                true
            }
        }
        if (changed) {
            notifyListeners()
        }
    }

    fun unregisterListener(listener: Listener) {
        listeners.remove(listener)
        maybeDeactivate()
    }
}
